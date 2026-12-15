package vn.nhom2.lokap.core.audio

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import java.io.File
import java.util.UUID
import vn.nhom2.lokap.domain.model.POST_VOICE_MAX_MS

/** Bản ghi xong: file .m4a trong cache và độ dài đo theo đồng hồ máy. */
data class VoiceClip(val file: File, val durationMs: Long)

/**
 * Ghi voice kèm ảnh: AAC trong MP4 (.m4a), mono 44,1 kHz, 48 kbps (~6 KB/giây), dừng cứng ở 30 giây.
 * File nằm ở cache/voice; khi gửi, repository chép sang thư mục chờ gửi nên máy dọn cache cũng không mất bài.
 */
class VoiceRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var output: File? = null
    private var startedAt = 0L

    val isRecording: Boolean get() = recorder != null

    /** [onMaxReached]: chạm mốc 30 giây, máy tự dừng ghi; gọi [stop] để lấy file. false = không mở được micro. */
    fun start(onMaxReached: () -> Unit): Boolean {
        cancel()
        val dir = File(context.cacheDir, "voice").apply { mkdirs() }
        // Bản ghi cũ hơn 1 ngày không còn bài nào cần (bài đã gửi giữ bản chép riêng)
        val dayAgo = System.currentTimeMillis() - DAY_MS
        dir.listFiles().orEmpty().filter { it.lastModified() < dayAgo }.forEach {
            discardClip(context.cacheDir, it.absolutePath)
        }
        val file = File(dir, "${UUID.randomUUID()}.m4a")
        val media = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
        return try {
            media.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioChannels(1)
                setAudioSamplingRate(44_100)
                setAudioEncodingBitRate(48_000)
                setMaxDuration(POST_VOICE_MAX_MS.toInt())
                setOutputFile(file.absolutePath)
                setOnInfoListener { source, what, _ ->
                    if (source === recorder && what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) onMaxReached()
                }
                prepare()
                start()
            }
            recorder = media
            output = file
            startedAt = SystemClock.elapsedRealtime()
            true
        } catch (e: Exception) {
            // Micro đang bị app khác giữ, hoặc máy không có micro
            media.release()
            file.delete()
            false
        }
    }

    /** Thời gian đã ghi (ms), 0 khi không ghi. */
    fun elapsedMs(): Long = if (recorder != null) SystemClock.elapsedRealtime() - startedAt else 0L

    /** Dừng và trả file; null khi bản ghi hỏng (dừng quá sớm, MediaRecorder báo lỗi). */
    fun stop(): VoiceClip? {
        val media = recorder ?: return null
        val file = output
        val duration = elapsedMs().coerceAtMost(POST_VOICE_MAX_MS)
        recorder = null
        output = null
        val ok = try {
            media.stop()
            true
        } catch (e: RuntimeException) {
            // stop() ném lỗi khi chưa có dữ liệu nào (chạm rồi thả ngay)
            false
        } finally {
            media.release()
        }
        if (!ok || file == null || !file.isFile || file.length() == 0L) {
            file?.delete()
            return null
        }
        return VoiceClip(file, duration)
    }

    fun cancel() {
        val media = recorder ?: return
        recorder = null
        runCatching { media.stop() }
        media.release()
        output?.delete()
        output = null
    }

    companion object {
        private const val DAY_MS = 24 * 60 * 60 * 1000L
        private val clipName = Regex("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}[.]m4a")

        /** Chỉ dọn file do bộ ghi tạo, không đi theo đường dẫn từ ảnh, thư viện hay hàng đợi. */
        internal fun discardClip(cacheDir: File, path: String) {
            val file = File(path)
            if (file.parentFile == File(cacheDir, "voice") && clipName.matches(file.name) && file.isFile) {
                file.delete()
            }
        }
    }
}
