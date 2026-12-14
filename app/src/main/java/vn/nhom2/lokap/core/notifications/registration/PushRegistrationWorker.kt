package vn.nhom2.lokap.core.notifications.registration

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/** Network-bound retries survive process death; a login/permission change replaces stale work. */
@HiltWorker
class PushRegistrationWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted parameters: WorkerParameters,
    private val registrations: PushRegistrationManager
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val uid = inputData.getString(PushRegistrationManager.KEY_USER_ID) ?: return Result.failure()
        val generation = inputData.getString(PushRegistrationManager.KEY_GENERATION) ?: return Result.failure()
        return try {
            val completed = withTimeoutOrNull(30_000) {
                registrations.syncRegistration(uid, generation)
                true
            } ?: false
            if (completed) Result.success() else Result.retry()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // No token or user payload is logged. The next foreground refresh also retries.
            Log.w("PushRegistration", "Push registration will retry", error)
            Result.retry()
        }
    }
}
