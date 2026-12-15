package vn.nhom2.lokap.data.local

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Bài mình đã báo cáo (theo từng tài khoản). Chưa đủ 3 phiếu thì bài vẫn active trên server, nên mỗi lần
 * tải lại feed phải bỏ những bài này ra, kể cả sau khi tắt app hay đăng xuất rồi đăng nhập lại.
 */
@Singleton
class ReportedPostStore @Inject constructor(@ApplicationContext context: Context) {

    private val prefs = context.getSharedPreferences("lokap_reported_posts", Context.MODE_PRIVATE)

    fun ids(uid: String): Set<String> = prefs.getStringSet(uid, null).orEmpty()

    private val landmarkPrefs = context.getSharedPreferences("lokap_reported_landmarks", Context.MODE_PRIVATE)

    fun landmarkIds(uid: String): Set<String> = landmarkPrefs.getStringSet(uid, null).orEmpty()

    @Synchronized
    fun addLandmark(uid: String, id: String) {
        landmarkPrefs.edit { putStringSet(uid, landmarkIds(uid) + id) }
    }

    @Synchronized
    fun add(uid: String, postId: String) {
        val next = (ids(uid) + postId).toList().takeLast(MAX_IDS).toSet()
        prefs.edit { putStringSet(uid, next) }
    }

    /** Xoá tài khoản: không giữ lại dấu vết trên máy. */
    @Synchronized
    fun clear(uid: String) {
        prefs.edit { remove(uid) }
        landmarkPrefs.edit { remove(uid) }
    }

    private companion object {
        const val MAX_IDS = 500
    }
}
