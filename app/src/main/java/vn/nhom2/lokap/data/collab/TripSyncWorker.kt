package vn.nhom2.lokap.data.collab

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.google.firebase.auth.FirebaseAuth
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import vn.nhom2.lokap.domain.collab.*

@HiltWorker
class TripSyncWorker @AssistedInject constructor(
    @Assisted context: Context, @Assisted params: WorkerParameters,
    private val auth: FirebaseAuth, private val dao: TripDao,
    private val queue: RoomTripQueue, private val remote: FirestoreTripRepository
) : CoroutineWorker(context,params) {
    override suspend fun doWork(): Result {
        val uid = inputData.getString("uid") ?: return Result.failure()
        val key = inputData.getString("key") ?: return Result.failure()
        val session = currentCoroutineContext()
        fun valid() = session.isActive && !isStopped && auth.currentUser?.uid == uid
        if (!valid()) return Result.success()
        try {
            var row = dao.find(uid,key)?.draft ?: return Result.success()
            if (row.generation != inputData.getString("generation")) return Result.success()
            TripDelivery(remote).run(row,::valid) { next ->
                if (!valid() || !dao.replace(row,next)) throw CancellationException()
                row = next
            }
            if (row.status == DraftStatus.SENT) queue.cleanup(row)
            return if (row.scheduled && valid()) Result.retry() else Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return if (runAttemptCount < 4) Result.retry() else Result.failure()
        }
    }
}
