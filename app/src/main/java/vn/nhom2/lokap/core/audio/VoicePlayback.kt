package vn.nhom2.lokap.core.audio

import android.media.AudioAttributes
import android.media.MediaPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Phát voice kèm ảnh: cả app dùng chung một MediaPlayer, nên phát bài khác thì bài đang phát dừng.
 * [source] là đường dẫn file trên máy (bài đang gửi, nghe thử) hoặc URL https của Cloudinary.
 * Chỉ gọi từ main thread (Compose).
 */
object VoicePlayback {
    data class State(
        val source: String? = null,
        val loading: Boolean = false,
        val playing: Boolean = false,
        val positionMs: Long = 0L,
        /** Nguồn vừa lỗi (mất mạng, file đã xoá) để thẻ ảnh báo lại; xoá khi phát nguồn khác. */
        val failedSource: String? = null
    )

    private val scope = MainScope()
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var player: MediaPlayer? = null
    private var ticker: Job? = null
    private var loadingTimer: Job? = null
    private const val LOAD_TIMEOUT_MS = 8_000L

    /** Chạm nút: đang phát nguồn này thì dừng, chưa thì phát (dừng nguồn khác). */
    fun toggle(source: String) {
        val current = _state.value
        if (current.source == source && (current.playing || current.loading)) {
            stop()
        } else {
            play(source)
        }
    }

    private fun play(source: String) {
        release()
        _state.value = State(source = source, loading = true)
        try {
            val media = MediaPlayer()
            player = media
            media.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            media.setDataSource(source)
            media.setOnPreparedListener {
                if (player !== it) return@setOnPreparedListener
                loadingTimer?.cancel()
                loadingTimer = null
                try {
                    it.start()
                } catch (_: IllegalStateException) {
                    fail(source)
                    return@setOnPreparedListener
                }
                _state.value = State(source = source, playing = true)
                startTicker(it, source)
            }
            media.setOnCompletionListener {
                if (player === it) stop()
            }
            media.setOnErrorListener { mp, _, _ ->
                if (player === mp) fail(source)
                true
            }
            // MediaPlayer có thể chờ kết nối rất lâu khi không tới được máy chủ.
            loadingTimer = scope.launch {
                delay(LOAD_TIMEOUT_MS)
                if (player === media && _state.value.loading) fail(source)
            }
            media.prepareAsync()
        } catch (e: Exception) {
            fail(source)
        }
    }

    private fun startTicker(media: MediaPlayer, source: String) {
        ticker?.cancel()
        ticker = scope.launch {
            while (isActive && player === media) {
                val position = runCatching { media.currentPosition.toLong() }.getOrDefault(0L)
                _state.value = _state.value.copy(positionMs = position)
                delay(100)
            }
        }
    }

    /** Dừng; [source] khác null thì chỉ dừng khi đang phát đúng nguồn đó (thẻ ảnh rời màn hình). */
    fun stop(source: String? = null) {
        if (source != null && _state.value.source != source) return
        release()
        _state.value = State()
    }

    private fun fail(source: String) {
        release()
        _state.value = State(failedSource = source)
    }

    private fun release() {
        ticker?.cancel()
        ticker = null
        loadingTimer?.cancel()
        loadingTimer = null
        player?.let { media ->
            player = null
            // Không gọi stop() trong khi đang chuẩn bị. Tách kết nối cũ trước khi mở nguồn mới.
            if (_state.value.loading) {
                scope.launch(Dispatchers.IO) { runCatching { media.release() } }
            } else {
                runCatching { media.stop() }
                media.release()
            }
        }
    }
}
