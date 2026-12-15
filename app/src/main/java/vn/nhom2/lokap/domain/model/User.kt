package vn.nhom2.lokap.domain.model

import androidx.compose.runtime.Immutable

@Immutable
data class ProfileNote(
    val text: String = "",
    val trackTitle: String? = null,
    val trackArtist: String? = null,
    val musicApp: String? = null,
    val updatedAtMillis: Long = 0L
) {
    val hasMusic: Boolean get() = !trackTitle.isNullOrBlank()

    fun isActive(nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (text.isBlank() && trackTitle.isNullOrBlank()) return false
        if (updatedAtMillis <= 0L) return true
        return (nowMillis - updatedAtMillis) <= NOTE_TTL_MS
    }

    companion object {
        const val MAX_TEXT_LENGTH = 60
        const val MAX_TRACK_LENGTH = 80
        const val NOTE_TTL_MS = 24L * 60L * 60L * 1000L
    }
}

@Immutable
data class User(
    val id: String,
    val username: String,
    val displayName: String,
    val avatarUrl: String?,
    val bio: String = "",
    val coverUrl: String? = null,
    val note: ProfileNote? = null
)

enum class FriendStatus {
    NONE,
    REQUEST_SENT,
    REQUEST_RECEIVED,
    FRIENDS,
    BLOCKED
}
