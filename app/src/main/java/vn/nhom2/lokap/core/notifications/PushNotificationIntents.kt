package vn.nhom2.lokap.core.notifications

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import vn.nhom2.lokap.MainActivity

/**
 * Intent mở app từ thông báo (chỉ intent tường minh, không phải deep link).
 * MainActivity exported (launcher + lokap://add) nên app khác gửi được intent cùng action tới nó:
 * mỗi intent của thông báo kèm một khoá bí mật ngẫu nhiên của máy, [read] chỉ nhận intent có khoá khớp.
 * Khoá nằm trong prefs riêng, không sao lưu (backup_rules / data_extraction_rules chỉ cho phép prefs thiết bị).
 */
object PushNotificationIntents {
    private const val ACTION_OPEN = "vn.nhom2.lokap.action.OPEN_PUSH_NOTIFICATION"
    private const val EXTRA_PREFIX = "vn.nhom2.lokap.push."
    private const val EXTRA_KEY = EXTRA_PREFIX + "key"
    private const val KEY_PREFS = "lokap_push_intent_key"
    private const val KEY_NAME = "key"
    private val keys = listOf("recipientId", "notificationId", "type", "title", "body", "conversationId", "postId")

    @Volatile private var cachedKey: String? = null

    fun create(context: Context, payload: PushNotificationPayload): Intent =
        Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN
            // PendingIntent identity includes the URI, avoiding hash/request-code collisions.
            data = Uri.Builder().scheme("lokap-push").authority("notification")
                .appendPath(payload.recipientId).appendPath(payload.notificationId).build()
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            payload.toData().forEach { (key, value) -> putExtra(EXTRA_PREFIX + key, value) }
            putExtra(EXTRA_KEY, intentKey(context))
        }

    /** Chỉ nhận intent do chính app tạo cho thông báo (khoá khớp); intent giả từ app khác trả null. */
    fun read(context: Context, intent: Intent?): PushNotificationPayload? {
        if (intent?.action != ACTION_OPEN) return null
        // Máy chưa từng hiện thông báo thì chưa có khoá: không intent nào hợp lệ
        val expected = savedKey(context) ?: return null
        return runCatching {
            // Đọc extra trong runCatching: intent lạ có thể chứa Parcelable không giải mã được
            if (!keyMatches(expected, intent.getStringExtra(EXTRA_KEY))) return null
            PushNotificationPayload.fromData(buildMap {
                keys.forEach { key -> intent.getStringExtra(EXTRA_PREFIX + key)?.let { put(key, it) } }
            })
        }.getOrNull()
    }

    fun clear(intent: Intent?) {
        if (intent?.action != ACTION_OPEN) return
        keys.forEach { intent.removeExtra(EXTRA_PREFIX + it) }
        intent.removeExtra(EXTRA_KEY)
        intent.action = null
        intent.data = null
    }

    /** So sánh hằng thời gian: thời gian chạy không lộ khoá đúng được bao nhiêu ký tự. */
    internal fun keyMatches(expected: String, given: String?): Boolean =
        given != null && expected.isNotEmpty() &&
            MessageDigest.isEqual(expected.toByteArray(Charsets.UTF_8), given.toByteArray(Charsets.UTF_8))

    /** 32 byte ngẫu nhiên (SecureRandom), mã hoá Base64 an toàn cho URL. */
    internal fun newKey(): String {
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private fun savedKey(context: Context): String? = cachedKey
        ?: prefs(context).getString(KEY_NAME, null)?.also { cachedKey = it }

    /** Sinh khoá một lần cho máy (lúc hiện thông báo đầu tiên), sau đó dùng lại. */
    private fun intentKey(context: Context): String = cachedKey ?: synchronized(this) {
        cachedKey ?: (prefs(context).getString(KEY_NAME, null)
            ?: newKey().also { prefs(context).edit().putString(KEY_NAME, it).commit() })
            .also { cachedKey = it }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(KEY_PREFS, Context.MODE_PRIVATE)
}
