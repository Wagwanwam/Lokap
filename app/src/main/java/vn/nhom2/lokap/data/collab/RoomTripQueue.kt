package vn.nhom2.lokap.data.collab

import android.content.Context
import android.net.Uri
import androidx.work.*
import coil3.SingletonImageLoader
import com.google.firebase.auth.FirebaseAuth
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import vn.nhom2.lokap.core.image.ImageProcessor
import vn.nhom2.lokap.data.local.newImageDraft
import vn.nhom2.lokap.domain.collab.*

internal fun draftDir(context: Context, uid: String): File {
    require(uid.isNotEmpty())
    val user = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(uid.toByteArray())
    return File(context.noBackupFilesDir,"trip_pending/$user")
}

internal fun draftFile(context: Context, uid: String, key: String): File {
    require(UUID.fromString(key).toString() == key)
    return File(draftDir(context,uid),"$key.jpg")
}

/** Ảnh ghi ra đĩa xong mà app tắt trước khi có dòng trong Room. */
internal fun forgottenFiles(dir: File, keys: Set<String>): List<File> =
    dir.listFiles { file -> file.isFile && file.extension == "jpg" && file.nameWithoutExtension !in keys }
        .orEmpty().toList()

@Singleton
class RoomTripQueue @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val dao: TripDao, private val auth: FirebaseAuth,
    private val processor: ImageProcessor, private val manager: Provider<WorkManager>,
    private val remote: Provider<TripTransfer>
) : TripQueue {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var owner: String? = null
    // Không dọn tệp trong lúc prepare đã ghi ảnh nhưng chưa thêm dòng.
    private val files = Mutex()

    private fun valid(uid: String) = auth.currentUser?.uid == uid
    private fun requireOwner(uid: String) = check(valid(uid)) { "Phiên đăng nhập đã thay đổi" }

    /** Đăng ký sau initFirebase. Phục hồi cả khi tiến trình dừng giữa ghi Room và enqueue. */
    fun start() {
        auth.addAuthStateListener { firebase ->
            val next = firebase.currentUser?.uid
            val previous = owner
            if (previous != null && previous != next) {
                manager.get().cancelAllWorkByTag("trip:$previous")
                SingletonImageLoader.get(context).memoryCache?.clear()
            }
            owner = next
            if (next != null) scope.launch {
                try {
                    files.withLock {
                        val keys = dao.watch(next).first().mapTo(mutableSetOf()) { it.draft.key }
                        if (valid(next)) forgottenFiles(draftDir(context,next),keys).forEach { it.delete() }
                    }
                    dao.watch(next).first().forEach {
                        val row = it.draft
                        if (!valid(next)) return@launch
                        if (row.scheduled) schedule(row)
                        if (row.status == DraftStatus.SENT) cleanup(row)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Không xoá nháp nếu chưa đọc được Room. Màn hàng đợi cho phép thử lại.
                }
            }
        }
    }

    override suspend fun count(): Int {
        val uid = checkNotNull(auth.currentUser?.uid)
        return dao.count(uid).also { requireOwner(uid) }
    }

    override fun drafts(uid: String) = dao.watch(uid).map { rows ->
        if (valid(uid)) rows.map { it.draft } else emptyList()
    }

    override fun targets(uid: String) = dao.targets(uid).map { rows ->
        if (valid(uid)) rows.map {
            TripTarget(it.trip,it.joinId,it.intake,it.stages.split(',').filter(String::isNotBlank),it.zone)
        } else emptyList()
    }

    override suspend fun remember(uid: String, target: TripTarget?, trip: String) {
        requireOwner(uid)
        if (target == null) dao.forget(uid,trip)
        else dao.remember(TargetRow(uid,trip,target.joinId,target.intake,target.stages.joinToString(","),target.zone))
    }

    override fun cover(uid: String, trip: String) = dao.cover(uid,trip).map { row -> row?.draft?.takeIf { valid(uid) } }

    override suspend fun holdCover(uid: String, trip: String, draft: CoverDraft?) {
        requireOwner(uid)
        if (draft == null) dao.dropCover(uid,trip) else {
            require(draft.trip == trip)
            dao.hold(CoverRow(uid,draft))
        }
    }

    override suspend fun prepare(uid: String, key: String, path: String, target: TripTarget?) =
        withContext(Dispatchers.IO) {
            requireOwner(uid)
            dao.find(uid,key)?.let {
                requireOwner(uid)
                return@withContext it.draft
            }
            val dest = draftFile(context,uid,key)
            val imported = path.startsWith("content://")
            val source = if (imported) newImageDraft(context.cacheDir) else File(path).canonicalFile
            try {
                if (imported) {
                    requireOwner(uid)
                    checkNotNull(context.contentResolver.openInputStream(Uri.parse(path))).use { input ->
                        source.outputStream().use { input.copyTo(it) }
                    }
                } else {
                    val cache = context.cacheDir.canonicalFile
                    require((source.parentFile == cache && source.name.startsWith("lokap_")) ||
                        source.parentFile == File(cache,"gallery"))
                }
                requireOwner(uid)
                val shot = processor.capturedAt(source)
                files.withLock {
                    var saved = false
                    try {
                        processor.prepareForUpload(source,dest)
                        requireOwner(uid)
                        val draft = TripDraft(uid,key,target?.trip.orEmpty(),target?.joinId.orEmpty(),
                            target?.intake.orEmpty(),"",dest.absolutePath,shot)
                        dao.insert(DraftRow(draft))
                        saved = true
                        draft
                    } finally {
                        if (!saved) dest.delete()
                    }
                }
            } finally {
                if (imported) source.delete()
            }
        }

    override suspend fun enqueue(uid: String, key: String, target: TripTarget, stage: String, taken: Long?,
        batch: String, position: Int) {
        requireOwner(uid)
        val old = checkNotNull(dao.find(uid,key)).draft
        val row = old.resend(target,stage,taken,batch,position)
        requireOwner(uid)
        check(dao.replace(old,row))
        schedule(row)
    }

    private fun schedule(row: TripDraft) {
        if (!valid(row.uid)) return
        val task = OneTimeWorkRequestBuilder<TripSyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInputData(workDataOf("uid" to row.uid,"key" to row.key,"generation" to row.generation))
            .addTag("trip:${row.uid}").build()
        manager.get().enqueueUniqueWork(workName(row),ExistingWorkPolicy.KEEP,task)
    }

    private fun workName(row: TripDraft) = "trip:${row.uid}:${row.key}:${row.generation}"

    override suspend fun stop(uid: String, key: String, discard: Boolean): Boolean {
        requireOwner(uid)
        var old = dao.find(uid,key)?.draft ?: return true
        check(old.status != DraftStatus.CONFIRMING && old.status != DraftStatus.SENT) { "Đang gửi, hãy đợi xác nhận" }
        old = TripDelivery(remote.get()).settle(old) { next ->
            requireOwner(uid)
            check(dao.replace(old,next)) { "Ảnh vừa thay đổi, hãy thử lại" }
        }
        if (old.status == DraftStatus.SENT) {
            manager.get().cancelUniqueWork(workName(old))
            cleanup(old)
            return false
        }
        val next = if (discard) null else old.copy(status=DraftStatus.LOCAL,generation=tripId())
        check(dao.replace(old,next)) { "Ảnh vừa thay đổi, hãy thử lại" }
        manager.get().cancelUniqueWork(workName(old))
        if (discard) withContext(Dispatchers.IO) { draftFile(context,uid,key).delete() }
        return true
    }

    suspend fun cleanup(row: TripDraft) = withContext(Dispatchers.IO) {
        if (valid(row.uid) && row.status == DraftStatus.SENT) {
            val file = draftFile(context,row.uid,row.key)
            if (!file.exists() || file.delete()) dao.replace(row,null)
        }
    }
}
