package vn.nhom2.lokap.data.twinshot

import android.content.Context
import android.util.Log
import androidx.work.WorkManager
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import vn.nhom2.lokap.di.ApplicationScope
import vn.nhom2.lokap.domain.twinshot.TwinPairCloser
import vn.nhom2.lokap.domain.twinshot.twinPairId

/**
 * Đóng liên kết TwinShot khi huỷ bạn / chặn / xoá tài khoản (CONTRACT §5.3). Chỉ phụ thuộc Firestore, Auth,
 * WorkManager, twinshot.db và context ứng dụng (dọn tệp + thông báo), KHÔNG phụ thuộc repository nào
 * (FirebaseAuthRepository và FirestoreSocialRepository gọi vào đây). Không bao giờ ném lỗi.
 */
@Singleton
class FirestoreTwinPairCloser @Inject constructor(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth,
    private val workManager: Provider<WorkManager>,
    private val database: TwinShotDatabase,
    @ApplicationContext private val context: Context,
    @ApplicationScope private val scope: CoroutineScope
) : TwinPairCloser {

    override fun closeLater(otherUid: String) {
        scope.launch { end(otherUid) }
    }

    override suspend fun end(otherUid: String) {
        val me = auth.currentUser?.uid ?: return
        if (otherUid.isBlank() || otherUid == me) return
        val pairId = twinPairId(me, otherUid)
        quietly("Chưa đóng được liên kết TwinShot") { TwinPairOps.closeOnUnfriend(db, auth, me, pairId) }
        // Dù máy này hay máy bên kia đóng trước: dọn nhắc và việc gửi ảnh của cặp trên máy
        quietly("Chưa dọn nhắc TwinShot") {
            TwinDeviceCleanup.closePair(context, workManager.get(), database, me, pairId, System.currentTimeMillis())
        }
    }

    override suspend fun purgeOwnData(uid: String) {
        if (auth.currentUser?.uid != uid) return
        // Cặp còn mở nhưng quan hệ bạn đã mất (bạn kia chưa kịp đóng): đóng trước, không thì healLock giữ khoá (review F8)
        val lock = quietly("Chưa đọc được khoá TwinShot") { db.twinLock(uid).get(Source.SERVER).await().toTwinLock() }
        if (lock != null) {
            val closed = quietly("Chưa đóng được liên kết TwinShot") { TwinPairOps.closeOnUnfriend(db, auth, uid, lock.pairId) }
            if (closed == true) quietly("Chưa dọn nhắc TwinShot") {
                TwinDeviceCleanup.closePair(context, workManager.get(), database, uid, lock.pairId, System.currentTimeMillis())
            }
        }
        // D7′: ảnh của mình ở các cặp đã đóng (rules chỉ cho khi cặp không còn mở)
        val sent = quietly("Chưa đọc được ảnh TwinShot đã gửi") { database.sentDao().all(uid) }.orEmpty()
        sent.forEach { row ->
            quietly("Chưa xoá được ảnh TwinShot") { db.twinShot(row.pairId, row.sessionId, uid).delete().await() }
        }
        quietly("Chưa dọn khoá TwinShot") { TwinPairOps.healLock(db, auth, uid) }
        quietly("Chưa xoá twinClock") { db.twinClock(uid).delete().await() }
    }

    override suspend fun forget(uid: String) {
        quietly("Chưa huỷ việc TwinShot") {
            workManager.get().cancelAllWorkByTag(TwinWork.userTag(uid))
            workManager.get().cancelUniqueWork(TwinWork.sync(uid))
        }
        quietly("Chưa gỡ nhắc TwinShot") {
            database.reminderDao().all(uid).forEach { TwinDeviceCleanup.cancelShown(context, it.sessionId) }
        }
        quietly("Chưa xoá dữ liệu TwinShot trên máy") {
            database.pendingDao().wipe(uid)
            database.sentDao().wipe(uid)
            database.prefDao().wipe(uid)
            database.reminderDao().wipe(uid)
        }
        quietly("Chưa xoá ảnh TwinShot trên máy") {
            withContext(Dispatchers.IO) { File(context.filesDir, "twinshot/$uid").deleteRecursively() }
        }
    }

    private suspend fun <T> quietly(what: String, block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, what, e)
        null
    }

    private companion object {
        const val TAG = "TwinPairCloser"
    }
}
