package vn.nhom2.lokap.core.media

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat

data class NowPlayingTrack(
    val title: String,
    val artist: String?,
    val appName: String
)

object NowPlayingReader {

    private val KNOWN_MUSIC_APPS = mapOf(
        "com.spotify.music" to "Spotify",
        "com.google.android.apps.youtube.music" to "YouTube Music",
        "com.apple.android.music" to "Apple Music",
        "com.zing.mp3" to "Zing MP3",
        "ht.nct" to "NhacCuaTui",
        "com.soundcloud.android" to "SoundCloud"
    )

    fun hasPermission(context: Context): Boolean {
        return NotificationManagerCompat.getEnabledListenerPackages(context)
            .contains(context.packageName)
    }

    fun openPermissionSettings(context: Context) {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun getCurrentTrack(context: Context): NowPlayingTrack? {
        if (!hasPermission(context)) return null
        val manager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
            ?: return null
        val component = ComponentName(context, LokapMediaListenerService::class.java)
        val controllers = runCatching { manager.getActiveSessions(component) }.getOrNull().orEmpty()
        if (controllers.isEmpty()) return null

        val prioritized = controllers.sortedWith(
            compareByDescending<android.media.session.MediaController> {
                it.playbackState?.state == PlaybackState.STATE_PLAYING
            }.thenByDescending {
                KNOWN_MUSIC_APPS.containsKey(it.packageName)
            }
        )

        for (controller in prioritized) {
            val meta = controller.metadata ?: continue
            val title = meta.getString(MediaMetadata.METADATA_KEY_TITLE)?.trim().orEmpty()
            if (title.isEmpty()) continue
            val artist = (
                meta.getString(MediaMetadata.METADATA_KEY_ARTIST)
                    ?: meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            )?.trim()?.takeIf { it.isNotEmpty() }
            val appName = KNOWN_MUSIC_APPS[controller.packageName] ?: "Nhạc trên máy"
            return NowPlayingTrack(
                title = title,
                artist = artist,
                appName = appName
            )
        }
        return null
    }

    fun openTrack(
        context: Context,
        title: String,
        artist: String? = null,
        appName: String? = null
    ) {
        val query = listOf(title.trim(), artist?.trim().orEmpty())
            .filter { it.isNotEmpty() }
            .joinToString(" ")
        if (query.isEmpty()) return
        val encoded = Uri.encode(query)

        val candidates: List<String> = when (appName?.trim()) {
            "Spotify" -> listOf(
                "spotify:search:$encoded",
                "https://open.spotify.com/search/$encoded"
            )
            "YouTube Music" -> listOf(
                "https://music.youtube.com/search?q=$encoded"
            )
            "Apple Music" -> listOf(
                "https://music.apple.com/search?term=$encoded"
            )
            "Zing MP3" -> listOf(
                "https://zingmp3.vn/tim-kiem/tat-ca?q=$encoded"
            )
            "NhacCuaTui" -> listOf(
                "https://www.nhaccuatui.com/tim-kiem?q=$encoded"
            )
            "SoundCloud" -> listOf(
                "https://soundcloud.com/search?q=$encoded"
            )
            else -> listOf(
                "https://music.youtube.com/search?q=$encoded",
                "https://open.spotify.com/search/$encoded"
            )
        }

        for (uriString in candidates) {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uriString)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(intent) }.isSuccess) return
        }
    }
}
