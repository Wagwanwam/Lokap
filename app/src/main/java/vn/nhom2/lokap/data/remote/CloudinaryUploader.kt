package vn.nhom2.lokap.data.remote

import com.cloudinary.Cloudinary
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import vn.nhom2.lokap.BuildConfig

/** Ảnh đã nằm trên Cloudinary. [url] là https, dùng thẳng cho Coil. */
data class UploadedImage(val url: String, val publicId: String)

/** Chữ ký upload do relay cấp (relay giữ API secret). Gửi đúng các giá trị này, không thêm tham số khác. */
internal data class UploadSignature(
    val cloudName: String,
    val apiKey: String,
    val timestamp: Long,
    val signature: String,
    val folder: String,
    val publicId: String,
    val uploadPreset: String?
)

/**
 * Upload ảnh lên Cloudinary. Ưu tiên **upload có chữ ký**: relay (Vercel) kiểm ID token rồi ký đúng thư mục
 * của người gọi (`lokap/posts/<uid>`, `lokap/avatars/<uid>`) với overwrite=false; app vẫn không có API secret.
 * Khi đã chuyển preset sang Signed, không ai tải ảnh vào thư mục người khác hay ghi đè ảnh có sẵn được nữa.
 * Relay chưa có khoá Cloudinary (503 not_configured) hoặc chưa có đường ký (404) → upload Unsigned như cũ.
 * Upload lại cùng public_id không ghi đè mà trả về ảnh cũ → worker thử lại nhiều lần vẫn an toàn.
 */
@Singleton
class CloudinaryUploader @Inject constructor(private val relay: RelayClient) {

    private val cloudinary: Cloudinary by lazy {
        Cloudinary(mapOf("cloud_name" to BuildConfig.CLOUDINARY_CLOUD_NAME, "secure" to true))
    }

    val isConfigured: Boolean
        get() = BuildConfig.CLOUDINARY_CLOUD_NAME.isNotBlank() && BuildConfig.CLOUDINARY_UPLOAD_PRESET.isNotBlank()

    /** Ảnh nhóm luôn cần chữ ký và biên nhận ràng buộc UID. Không dùng preset Unsigned. */
    suspend fun uploadTripImage(
        file: File, uid: String, tripId: String, joinId: String, intakeId: String,
        stageId: String, mediaId: String, sessionMatches: () -> Boolean
    ): UploadedImage {
        check(relay.isEnabled && sessionMatches()) { "Chưa thể xác minh quyền tải ảnh" }
        val body = buildJsonObject {
            put("uid", uid)
            put("tripId", tripId)
            put("joinId", joinId)
            put("intakeId", intakeId)
            put("stageId", stageId)
            put("mediaId", mediaId)
        }.toString()
        val path = "/api/sign-trip-upload"
        val first = relay.post(path, body)
        val reply = if (first.code == 401 && sessionMatches()) relay.post(path, body, refreshToken = true) else first
        if (reply.code in listOf(408,420,429) || reply.code >= 500) {
            throw IOException("Chưa thể ký ảnh chuyến đi")
        }
        check(reply.code == 200) { if (reply.code == 403) "Bạn không còn quyền góp ảnh" else "Chưa thể ký ảnh chuyến đi" }
        val sig = checkNotNull(reply.body.toSignature())
        check(sig.folder == "lokap/trips/$tripId" && sig.publicId == mediaId &&
            sig.cloudName == BuildConfig.CLOUDINARY_CLOUD_NAME && sessionMatches())
        val result = signedUpload(file, sig, "image", JPEG)
        check(sessionMatches() && result.publicId == "${sig.folder}/$mediaId" &&
            result.url.startsWith("https://res.cloudinary.com/${sig.cloudName}/image/upload/") &&
            result.url.endsWith("/${result.publicId}.jpg"))
        return result
    }

    suspend fun uploadPostImage(file: File, authorId: String, postId: String): UploadedImage =
        upload(file, kind = "post", folder = "lokap/posts/$authorId", publicId = postId)

    /** False khi không có relay hỗ trợ. Lỗi tạm thời giữ yêu cầu xóa để worker thử lại. */
    suspend fun deletePostImage(postId: String): Boolean {
        if (!relay.isEnabled) return BuildConfig.FIREBASE_EMULATOR_HOST.isNotBlank()
        val payload = buildJsonObject { put("postId", postId) }.toString()
        val result = relay.post("/api/delete-post-image", payload, refreshToken = true)
        return when {
            result.code == 200 && result.body["ok"] == JsonPrimitive(true) -> true
            result.code == 429 || (result.code >= 500 && result.error != "not_configured") ->
                throw CloudinaryException("Máy chủ chưa xóa được ảnh, sẽ thử lại", retryable = true)
            else -> false
        }
    }

    /**
     * Voice kèm ảnh: cùng thư mục + public_id với ảnh của bài nhưng loại "video" (Cloudinary xếp audio vào video),
     * nên dùng chung chữ ký kind=post. Rules bắt audioUrl = video/upload/<imagePublicId>.
     */
    suspend fun uploadPostAudio(file: File, authorId: String, postId: String): UploadedImage =
        upload(file, kind = "post", folder = "lokap/posts/$authorId", publicId = postId, resourceType = "video", mediaType = M4A)

    /** Bản sao tư liệu địa danh (Đợt 4a): public_id = id tư liệu, thư mục riêng của người góp. */
    suspend fun uploadHistoryImage(file: File, uid: String, historyId: String): UploadedImage =
        upload(file, kind = "history", folder = "lokap/history/$uid", publicId = historyId)

    /** Đợt 4c: ảnh trả lời lời nhờ chụp tiếp, chỉ hai người xem (public_id = id lời nhờ). */
    suspend fun uploadReshootImage(file: File, uid: String, requestId: String): UploadedImage =
        upload(file, kind = "reshoot", folder = "lokap/reshoot/$uid", publicId = requestId)

    /** Đợt 5 · TwinShot: public_id = requestId (32 hex, D25) sinh một lần khi xếp hàng, thư mục riêng của người chụp. */
    suspend fun uploadTwinShotImage(file: File, uid: String, imageId: String): UploadedImage =
        upload(file, kind = "twinshot", folder = "lokap/twinshot/$uid", publicId = imageId)

    suspend fun uploadAvatar(file: File, userId: String): UploadedImage =
        upload(file, kind = "avatar", folder = "lokap/avatars/$userId", publicId = "avatar_${System.currentTimeMillis()}")

    private suspend fun upload(
        file: File,
        kind: String,
        folder: String,
        publicId: String,
        resourceType: String = "image",
        mediaType: MediaType = JPEG
    ): UploadedImage {
        if (!isConfigured) {
            throw CloudinaryException("Chưa cấu hình Cloudinary (CLOUDINARY_CLOUD_NAME, CLOUDINARY_UPLOAD_PRESET trong .env)", retryable = false)
        }
        val signature = if (relay.isEnabled) requestSignature(kind, publicId) else null
        return if (signature != null) signedUpload(file, signature, resourceType, mediaType)
        else unsignedUpload(file, folder, publicId, resourceType)
    }

    /** null = relay chưa ký được vì chưa cấu hình Cloudinary hoặc là bản cũ → dùng preset Unsigned. */
    private suspend fun requestSignature(kind: String, publicId: String): UploadSignature? {
        val request = buildJsonObject {
            put("kind", kind)
            put("publicId", publicId)
        }.toString()
        val response = try {
            relay.post("/api/sign-upload", request).let { first ->
                // Token vừa hết hạn: lấy token mới thử lại một lần
                if (first.code == 401) relay.post("/api/sign-upload", request, refreshToken = true) else first
            }
        } catch (e: IOException) {
            throw CloudinaryException("Mất kết nối khi tải ảnh lên", retryable = true, cause = e)
        }
        return when {
            response.code == 200 -> response.body.toSignature()
                ?: throw CloudinaryException("Máy chủ trả chữ ký tải ảnh không hợp lệ", retryable = true)
            response.code == 404 || (response.code == 503 && response.error == "not_configured") -> null
            response.code == 403 -> throw CloudinaryException("Cần xác nhận email trước khi tải ảnh lên", retryable = false)
            response.code == 400 -> throw CloudinaryException("Không tải được ảnh lên (yêu cầu không hợp lệ)", retryable = false)
            else -> throw CloudinaryException("Máy chủ đang bận, thử tải ảnh lại sau", retryable = true) // 401, 429, 5xx
        }
    }

    private suspend fun signedUpload(
        file: File,
        sig: UploadSignature,
        resourceType: String,
        mediaType: MediaType
    ): UploadedImage = withContext(Dispatchers.IO) {
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", file.name, file.asRequestBody(mediaType))
            .addFormDataPart("api_key", sig.apiKey)
            .addFormDataPart("timestamp", sig.timestamp.toString())
            .addFormDataPart("signature", sig.signature)
            .addFormDataPart("folder", sig.folder)
            .addFormDataPart("public_id", sig.publicId)
            .addFormDataPart("overwrite", "false")
            .apply { sig.uploadPreset?.let { addFormDataPart("upload_preset", it) } }
            .build()
        val request = Request.Builder()
            .url("https://api.cloudinary.com/v1_1/${sig.cloudName}/$resourceType/upload")
            .post(form)
            .build()
        val (code, json) = try {
            http.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                response.code to runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
            }
        } catch (e: IOException) {
            throw CloudinaryException("Mất kết nối khi tải ảnh lên", retryable = true, cause = e)
        }
        if (code !in 200..299) {
            val message = ((json?.get("error") as? JsonObject)?.get("message") as? JsonPrimitive)?.content
            // 420/429: Cloudinary giới hạn tần suất; 5xx: lỗi tạm thời → thử lại. Còn lại do cấu hình/ảnh → dừng
            throw CloudinaryException(
                "Không tải được ảnh lên: ${message ?: "lỗi Cloudinary $code"}",
                retryable = code == 420 || code == 429 || code >= 500
            )
        }
        val url = json?.string("secure_url")
            ?: throw CloudinaryException("Cloudinary không trả về đường dẫn ảnh", retryable = true)
        UploadedImage(url = url, publicId = json.string("public_id") ?: "${sig.folder}/${sig.publicId}")
    }

    private suspend fun unsignedUpload(file: File, folder: String, publicId: String, resourceType: String): UploadedImage =
        withContext(Dispatchers.IO) {
            val result = try {
                cloudinary.uploader().unsignedUpload(
                    file,
                    BuildConfig.CLOUDINARY_UPLOAD_PRESET,
                    mapOf("folder" to folder, "public_id" to publicId, "resource_type" to resourceType)
                )
            } catch (e: IOException) {
                throw CloudinaryException("Mất kết nối khi tải ảnh lên", retryable = true, cause = e)
            } catch (e: Exception) {
                // Lỗi do cấu hình (sai preset, preset không phải Unsigned, ảnh hỏng…) → không thử lại
                val serverBusy = e.message.orEmpty().let { it.contains("timeout", true) || it.contains(" 5") || it.contains("429") }
                throw CloudinaryException("Không tải được ảnh lên: ${e.message ?: "lỗi Cloudinary"}", retryable = serverBusy, cause = e)
            }
            val url = result["secure_url"] as? String
                ?: throw CloudinaryException("Cloudinary không trả về đường dẫn ảnh", retryable = true)
            UploadedImage(url = url, publicId = result["public_id"] as? String ?: "$folder/$publicId")
        }

    private companion object {
        val JPEG = "image/jpeg".toMediaType()
        val M4A = "audio/mp4".toMediaType()
        val http: OkHttpClient by lazy {
            OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS).build()
        }
    }
}

private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

internal fun JsonObject.toSignature(): UploadSignature? {
    val timestamp = (this["timestamp"] as? JsonPrimitive)?.longOrNull ?: return null
    return UploadSignature(
        cloudName = string("cloudName") ?: return null,
        apiKey = string("apiKey") ?: return null,
        timestamp = timestamp,
        signature = string("signature") ?: return null,
        folder = string("folder") ?: return null,
        publicId = string("publicId") ?: return null,
        uploadPreset = string("uploadPreset")
    )
}
