package vn.nhom2.lokap.data.remote

import com.google.firebase.auth.FirebaseAuth
import dagger.Lazy
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import vn.nhom2.lokap.BuildConfig

/** Trả lời của relay: mã HTTP + thân JSON (rỗng nếu relay không trả JSON). */
data class RelayResponse(val code: Int, val body: JsonObject) {
    val error: String? get() = (body["error"] as? kotlinx.serialization.json.JsonPrimitive)?.content
}

/**
 * Gọi relay trên Vercel (cùng chỗ với push) bằng ID token của người đang đăng nhập. Relay giữ khoá bí mật
 * (service account, Cloudinary API secret) nên làm được việc app không tự làm: ký upload, xoá tài khoản
 * kèm ảnh. Chưa cấu hình relay hoặc đang chạy Firebase Emulator (token emulator relay không nhận) → [isEnabled] = false.
 */
@Singleton
class RelayClient @Inject constructor(private val authLazy: Lazy<FirebaseAuth>) {

    val isEnabled: Boolean
        get() = baseUrl != null

    private val baseUrl: String?
        get() = BuildConfig.PUSH_RELAY_URL.trim()
            .takeIf { it.isNotEmpty() && BuildConfig.FIREBASE_EMULATOR_HOST.isBlank() }
            ?.removeSuffix("/")?.removeSuffix("/api/push")

    /** POST [path] (vd "/api/sign-upload"). Ném IOException khi mất mạng: người gọi tự quyết thử lại hay dừng. */
    suspend fun post(path: String, json: String = "{}", refreshToken: Boolean = false): RelayResponse {
        val base = baseUrl ?: error("Relay chưa cấu hình")
        val user = authLazy.get().currentUser ?: error("Chưa đăng nhập")
        val token = user.getIdToken(refreshToken).await().token ?: error("Không lấy được phiên đăng nhập")
        val request = Request.Builder()
            .url(base + path)
            .header("Authorization", "Bearer $token")
            .post(json.toRequestBody(JSON))
            .build()
        return withContext(Dispatchers.IO) {
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                val parsed = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrDefault(JsonObject(emptyMap()))
                RelayResponse(response.code, parsed)
            }
        }
    }

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()
        // Xoá tài khoản có thể lâu (nhiều bài, ảnh): đọc tối đa 60 giây (Vercel Hobby cắt ở 60 giây)
        val client: OkHttpClient by lazy {
            OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(65, TimeUnit.SECONDS).build()
        }
    }
}
