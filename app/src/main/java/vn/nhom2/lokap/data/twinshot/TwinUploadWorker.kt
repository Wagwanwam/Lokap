package vn.nhom2.lokap.data.twinshot

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import vn.nhom2.lokap.data.remote.CloudinaryUploader
import vn.nhom2.lokap.data.remote.isRetryable
import vn.nhom2.lokap.domain.city.WallClock
import vn.nhom2.lokap.domain.twinshot.TwinGuards
import vn.nhom2.lokap.domain.twinshot.TwinIds
import vn.nhom2.lokap.domain.twinshot.TwinPendingState
import vn.nhom2.lokap.domain.twinshot.TwinSession
import vn.nhom2.lokap.domain.twinshot.TwinSessionStatus

/**
 * Gửi một ảnh TwinShot đang chờ (CONTRACT §5.5): `twin_up_<requestId>`, KEEP, cần mạng, backoff 10 s.
 * Dòng đầu: chỉ chạy cho đúng tài khoản đang đăng nhập, khác thì thôi (không báo gì).
 */
@HiltWorker
class TwinUploadWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val auth: FirebaseAuth,
    private val sender: TwinShotSender
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val uid = inputData.getString(TwinWork.KEY_UID) ?: return Result.success()
        if (auth.currentUser?.uid != uid) return Result.success()
        val requestId = inputData.getString(TwinWork.KEY_REQUEST) ?: return Result.success()
        return when (sender.send(uid, requestId, runAttemptCount)) {
            TwinShotSender.Step.RETRY -> Result.retry()
            TwinShotSender.Step.DONE -> Result.success()
        }
    }

    companion object {
        fun enqueue(workManager: WorkManager, uid: String, pairId: String, requestId: String) {
            val request = OneTimeWorkRequestBuilder<TwinUploadWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
                .addTag(TwinWork.uploadPairTag(pairId))
                .addTag(TwinWork.userTag(uid))
                .setInputData(workDataOf(TwinWork.KEY_UID to uid, TwinWork.KEY_REQUEST to requestId))
                .build()
            workManager.enqueueUniqueWork(TwinWork.upload(requestId), ExistingWorkPolicy.KEEP, request)
        }
    }
}

internal fun submitSessionUpdate(uid: String, second: Boolean): Map<String, Any> = buildMap {
    put("${Tw.SUBMITTED}.$uid", true)
    // Phiếu bỏ trước khi gửi không thể dùng để mở ảnh Bí mật vừa gửi.
    put("${Tw.SWITCH_VOTES}.$uid", FieldValue.delete())
    if (second) put(Tw.STATUS, TwinSessionStatus.DONE.wire)
}

/**
 * Phần việc của [TwinUploadWorker]: kiểm trước (canSendAs), tải ảnh một lần (URL lưu lại cho lần thử sau),
 * rồi giao dịch nộp lượt §2.5 (lượt đầu / lượt hai + done + nhật ký). Kết quả §2.5:
 * gửi xong hoặc đã có lượt → `twin_sent_shots` + xoá hàng chờ (file giữ ở localPath);
 * PERMISSION_DENIED → đọc lại: quá hạn → EXPIRED, buổi rút / cặp đóng / khác generation → BLOCKED, còn lại thử lại (tối đa 5).
 * Mọi trạng thái cuối đều GIỮ file ảnh trên máy (C09).
 */
@Singleton
class TwinShotSender @Inject constructor(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth,
    private val database: TwinShotDatabase,
    private val cloud: CloudinaryUploader,
    private val wall: WallClock
) {
    enum class Step { DONE, RETRY }

    private class Sent(val imageUrl: String)

    suspend fun send(uid: String, requestId: String, attempt: Int): Step {
        val dao = database.pendingDao()
        val row = dao.get(requestId, uid) ?: return Step.DONE           // đã huỷ ảnh này
        val state = TwinPendingState.of(row.state) ?: return Step.DONE
        return try {
            sendRow(uid, row, state, attempt)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Chưa gửi được ảnh TwinShot", e)
            finish(row, TwinRoomPlan.afterError(e.isRetryable(), attempt))
        }
    }

    private suspend fun sendRow(uid: String, row: PendingShotEntity, state: TwinPendingState, attempt: Int): Step {
        val other = TwinIds.members(row.pairId)?.firstOrNull { it != uid } ?: return finish(row, TwinPendingState.BLOCKED)
        val serverNow = TwinRoomPlan.serverNow(wall.now(), row.clockOffsetMs)

        // 1. Kiểm trước trên server: đúng chủ, cặp active, cùng generation, còn là bạn như lúc mời
        val pair = db.twinPair(row.pairId).get(Source.SERVER).await().toTwinPair()
        val friend = db.friendship(row.pairId).get(Source.SERVER).await().toFriendLink()
        val session = if (TwinGuards.pairOpen(pair, friend)) readSession(row.pairId, row.sessionId) else null
        when (TwinRoomPlan.preflight(auth.currentUser?.uid, row.ownerUid, row.generation, state, pair, friend, session, serverNow)) {
            TwinRoomPlan.PreStep.SKIP -> return Step.DONE
            TwinRoomPlan.PreStep.BLOCKED -> return finish(row, TwinPendingState.BLOCKED)
            TwinRoomPlan.PreStep.EXPIRED -> return finish(row, TwinPendingState.EXPIRED)
            TwinRoomPlan.PreStep.GO -> Unit
        }
        suspend fun stillPending(url: String?) =
            database.pendingDao().uploading(row.requestId, uid, attempt, url, wall.now().toEpochMilli()) == 1
        if (!stillPending(row.imageUrl)) return Step.DONE

        // 2. Tải ảnh đúng một lần với public id đã lưu (requestId, D25); URL lưu lại cho lần thử sau
        val publicId = TwinIds.imagePublicId(uid, row.requestId)
        val imageUrl = row.imageUrl ?: run {
            val file = File(row.filePath)
            if (!file.exists()) return finish(row, TwinPendingState.FAILED)
            val uploaded = cloud.uploadTwinShotImage(file, uid, row.requestId)
            if (!TwinRoomPlan.uploadMatches(uid, row.requestId, uploaded.publicId, uploaded.url)) {
                return finish(row, TwinPendingState.FAILED)
            }
            if (!stillPending(uploaded.url)) return Step.DONE
            uploaded.url
        }

        // 3. Giao dịch nộp lượt
        val outcome = try {
            submit(uid, other, row, imageUrl, publicId)
        } catch (e: Exception) {
            if (!TwinPairOps.denied(e)) throw e
            // Hai máy nộp cùng lúc: máy thua nhận PERMISSION_DENIED (rules, không phải SDK thử lại). Đọc lại: bạn kia vừa
            // nộp xong → nộp lại ngay, lần này là lượt thứ hai (done + nhật ký). Không thì theo §2.5.
            val s = readSession(row.pairId, row.sessionId)
            if (s == null || !TwinRoomPlan.raceLost(s, uid, other)) return finish(row, afterDenied(row, attempt))
            try {
                submit(uid, other, row, imageUrl, publicId)
            } catch (e2: Exception) {
                if (!TwinPairOps.denied(e2)) throw e2
                return finish(row, afterDenied(row, attempt))
            }
        }
        return when (outcome) {
            is Sent -> { recordSent(uid, row, outcome.imageUrl); Step.DONE }
            else -> finish(row, TwinPendingState.BLOCKED)        // buổi không còn nhận lượt (đã rút / không còn)
        }
    }

    private suspend fun submit(uid: String, other: String, row: PendingShotEntity, imageUrl: String, publicId: String): Any? {
        val members = TwinIds.members(row.pairId) ?: return null
        return TwinPairOps.tx(db, auth, uid) { t ->
            val sessionRef = db.twinSession(row.pairId, row.sessionId)
            val shotRef = db.twinShot(row.pairId, row.sessionId, uid)
            val session = t.get(sessionRef).toTwinSession(row.pairId)
            val mine = t.get(shotRef)
            when (val step = TwinRoomPlan.submitStep(session, mine.exists(), other)) {
                TwinRoomPlan.SubmitStep.AlreadySent -> Sent(mine.getString(Tw.IMAGE_URL) ?: imageUrl)   // C07: không ghi lại
                is TwinRoomPlan.SubmitStep.Closed -> step
                TwinRoomPlan.SubmitStep.First, TwinRoomPlan.SubmitStep.Second -> {
                    val s = session!!
                    t.set(shotRef, shotData(imageUrl, publicId, row.capturedAtDeviceMs, row.clockOffsetMs, row.utcOffsetMin,
                        row.message, row.cityLabel))
                    val second = step == TwinRoomPlan.SubmitStep.Second
                    t.update(sessionRef, submitSessionUpdate(uid, second))
                    if (second) {
                        t.set(db.twinJournal(row.pairId, row.sessionId), journalData(s, members))
                    }
                    Sent(imageUrl)
                }
            }
        }
    }

    /** PERMISSION_DENIED khi nộp: đọc lại session + pair rồi quyết (§2.5, D6). */
    private suspend fun afterDenied(row: PendingShotEntity, attempt: Int): TwinPendingState? {
        val serverNow = TwinRoomPlan.serverNow(wall.now(), row.clockOffsetMs)
        val pair = db.twinPair(row.pairId).get(Source.SERVER).await().toTwinPair()
        val friend = db.friendship(row.pairId).get(Source.SERVER).await().toFriendLink()
        val session = if (TwinGuards.pairOpen(pair, friend)) readSession(row.pairId, row.sessionId) else null
        return TwinGuards.afterDenied(serverNow, session, pair, friend, row.generation, attempt)
    }

    /** null khi rules không cho đọc (cặp đã đóng / khác generation). */
    private suspend fun readSession(pairId: String, sessionId: String): TwinSession? = try {
        db.twinSession(pairId, sessionId).get(Source.SERVER).await().toTwinSession(pairId)
    } catch (e: FirebaseFirestoreException) {
        if (TwinPairOps.denied(e)) null else throw e
    }

    private suspend fun recordSent(uid: String, row: PendingShotEntity, imageUrl: String) = withContext(NonCancellable) {
        database.sentDao().upsert(SentShotEntity(
            ownerUid = uid, sessionId = row.sessionId, pairId = row.pairId, generation = row.generation,
            requestId = row.requestId, imageUrl = imageUrl, localPath = row.filePath.takeIf { File(it).exists() },
            capturedAtMs = row.capturedAtDeviceMs, sentAt = wall.now().toEpochMilli(), withdrawn = false
        ))
        database.pendingDao().delete(row.requestId, uid)
    }

    /** null = thử lại (hàng về QUEUED); khác null = trạng thái cuối, file ảnh giữ nguyên. */
    private suspend fun finish(row: PendingShotEntity, state: TwinPendingState?): Step = withContext(NonCancellable) {
        val next = state ?: TwinPendingState.QUEUED
        val changed = database.pendingDao().setState(row.requestId, row.ownerUid, next.name, wall.now().toEpochMilli())
        if (changed == 1 && state == null) Step.RETRY else Step.DONE
    }

    private companion object {
        const val TAG = "TwinUploadWorker"
    }
}
