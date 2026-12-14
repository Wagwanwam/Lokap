package vn.nhom2.lokap.core.notifications

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.google.firebase.auth.FirebaseAuth
import dagger.Lazy
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import vn.nhom2.lokap.BuildConfig

/** Gọi relay push bằng ID token của người vừa ghi thông báo. Mất mạng hoặc relay trả 503 thì thử lại. */
@HiltWorker
class PushTriggerWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted parameters: WorkerParameters,
    private val authLazy: Lazy<FirebaseAuth>
) : CoroutineWorker(context, parameters) {

    override suspend fun doWork(): Result {
        val actorId = inputData.getString(KEY_ACTOR) ?: return Result.failure()
        val body = inputData.getString(KEY_BODY) ?: return Result.failure()
        // Đã đăng xuất hoặc đổi tài khoản: relay cũng sẽ từ chối thông báo của tài khoản khác.
        val user = authLazy.get().currentUser?.takeIf { it.uid == actorId } ?: return Result.failure()
        return try {
            val idToken = user.getIdToken(false).await().token ?: return retryOrStop()
            val request = Request.Builder()
                .url(BuildConfig.PUSH_RELAY_URL)
                .header("Authorization", "Bearer $idToken")
                .post(body.toRequestBody(JSON))
                .build()
            val code = withContext(Dispatchers.IO) { client.newCall(request).execute().use { it.code } }
            when (code) {
                in 200..299 -> Result.success()
                429 -> retryOrStop() // relay giới hạn tần suất theo tài khoản: chờ rồi thử lại
                in 400..499 -> Result.failure() // sai URL, token hoặc dữ liệu: thử lại cũng vậy
                else -> retryOrStop()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // Không ghi token hay ID thông báo vào log.
            Log.w(TAG, "Push relay call will retry", error)
            retryOrStop()
        }
    }

    // Thông báo trong app vẫn còn; push chỉ cần tới kịp lúc, không thử mãi.
    private fun retryOrStop() = if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()

    companion object {
        const val KEY_ACTOR = "actorId"
        const val KEY_BODY = "body"
        private const val TAG = "PushTrigger"
        private const val MAX_ATTEMPTS = 5
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val client by lazy {
            OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS).build()
        }
    }
}
