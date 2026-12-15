package vn.nhom2.lokap.data.twinshot

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.firebase.auth.FirebaseAuth
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException

/** Định kỳ 15 phút (D4): đọc lịch từ server rồi đồng bộ nhắc cục bộ, kể cả khi app không được mở. */
@HiltWorker
class TwinSyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val auth: FirebaseAuth,
    private val sync: TwinReminderSync
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val uid = inputData.getString(TwinWork.KEY_UID) ?: return Result.success()
        if (auth.currentUser?.uid != uid) {
            // Tài khoản khác trên máy: việc của người trước tự dừng
            WorkManager.getInstance(applicationContext).cancelUniqueWork(TwinWork.sync(uid))
            return Result.success()
        }
        return try {
            sync.sync(uid)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.success()   // việc định kỳ: lần sau thử lại
        }
    }
}
