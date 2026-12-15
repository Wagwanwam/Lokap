package vn.nhom2.lokap.core.image

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import vn.nhom2.lokap.domain.model.PhotoWatermarkStamp
import vn.nhom2.lokap.domain.model.PostFilterTemplate

/** Vẽ trên mặt phẳng 1080 đơn vị. Không sửa bitmap nguồn vì các trang xem trước dùng chung ảnh. */
class StampRenderer @Inject constructor() {
    fun render(
        source: Bitmap,
        template: PostFilterTemplate,
        stamp: PhotoWatermarkStamp,
        takenAt: Instant,
        placeLabel: String
    ): Bitmap {
        if (stamp == PhotoWatermarkStamp.NONE && template == PostFilterTemplate.NONE) return source
        val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        canvas.scale(source.width / 1080f, source.height / 1080f)
        val at = takenAt.atZone(ZoneId.systemDefault())
        val date = at.format(DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT))
        val place = placeLabel.replace('\n', ' ').ifBlank { "Việt Nam" }
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val paper = 0xfffdfbf7.toInt()
        val ink = 0xff0f172a.toInt()
        val amber = 0xffffab19.toInt()
        val glass = 0xb0000000.toInt()

        fun panel(x: Float, y: Float, w: Float, h: Float, color: Int, r: Float = 14f) {
            paint.color = color
            canvas.drawRoundRect(x, y, x + w, y + h, r, r, paint)
        }
        fun text(value: String, x: Float, y: Float, width: Float, size: Float, color: Int, mono: Boolean = false) {
            paint.color = color
            paint.typeface = if (mono) Typeface.MONOSPACE else Typeface.DEFAULT_BOLD
            paint.textSize = size
            paint.textAlign = Paint.Align.CENTER
            val line = TextUtils.ellipsize(value, paint, width, TextUtils.TruncateAt.END)
            canvas.drawText(line.toString(), x, y - (paint.ascent() + paint.descent()) / 2, paint)
        }

        // Dấu có khung riêng được ưu tiên khi bản nháp cũng có khung.
        val frame = when (stamp) {
            PhotoWatermarkStamp.ART_POLAROID -> PostFilterTemplate.POLAROID
            PhotoWatermarkStamp.KODAK_FILM_35MM -> PostFilterTemplate.FILM_FRAME
            else -> template
        }
        val area = when (frame) {
            PostFilterTemplate.POLAROID -> {
                canvas.drawColor(paper)
                text("Khoảnh khắc tại $place · $date", 540f, 1014f, 990f, 37f, 0xff475569.toInt())
                RectF(30f, 30f, 1050f, 948f)
            }
            PostFilterTemplate.FILM_FRAME -> {
                canvas.drawColor(ink)
                repeat(16) { i ->
                    for (y in listOf(14f, 1044f)) panel(30f + i * 65f, y, 43f, 22f, 0xff475569.toInt(), 5f)
                }
                text("KODAK GOLD 400  ·  ▶ 24A", 540f, 1011f, 900f, 26f, amber, true)
                RectF(24f, 50f, 1056f, 986f)
            }
            else -> RectF(0f, 0f, 1080f, 1080f)
        }
        // Cắt ở giữa theo đúng tỉ lệ khung, tránh kéo giãn khuôn mặt.
        canvas.save()
        canvas.clipRect(area)
        val side = maxOf(area.width(), area.height())
        val x = area.centerX() - side / 2
        val y = area.centerY() - side / 2
        canvas.drawBitmap(source, null, RectF(x, y, x + side, y + side), paint)
        if (frame == PostFilterTemplate.VINTAGE) canvas.drawColor(0x40d88330)
        canvas.translate(area.left, area.top)
        canvas.scale(area.width() / 1080f, area.height() / 1080f)
        if (template == PostFilterTemplate.DATE_STAMP) {
            panel(32f, 888f, 278f, 68f, glass)
            text(date, 171f, 922f, 256f, 38f, paper, true)
        }
        when (stamp) {
            PhotoWatermarkStamp.NONE, PhotoWatermarkStamp.ART_POLAROID,
            PhotoWatermarkStamp.KODAK_FILM_35MM -> Unit
            PhotoWatermarkStamp.LOKAP_MINIMAL -> {
                panel(36f, 36f, 762f, 82f, glass, 41f)
                text("Lokap · $place · $date", 417f, 77f, 704f, 36f, paper)
            }
            PhotoWatermarkStamp.RETRO_LED_DATE -> {
                panel(636f, 40f, 408f, 86f, glass)
                text("'" + at.format(DateTimeFormatter.ofPattern("yy  MM  dd", Locale.ROOT)),
                    840f, 83f, 380f, 52f, amber, true)
            }
            PhotoWatermarkStamp.TRAVEL_PASSPORT -> {
                val red = 0xffbe123c.toInt()
                canvas.rotate(-8f, 893f, 188f)
                paint.color = red
                canvas.drawCircle(893f, 188f, 151f, paint)
                paint.color = paper
                canvas.drawCircle(893f, 188f, 144f, paint)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 3f
                paint.color = red
                canvas.drawCircle(893f, 188f, 133f, paint)
                paint.style = Paint.Style.FILL
                text("★ LOKAP ★", 893f, 115f, 182f, 26f, red)
                text("ĐÃ KHÁM PHÁ", 893f, 162f, 240f, 29f, red)
                text(place.uppercase(Locale.ROOT), 893f, 205f, 244f, 27f, red)
                text(date, 893f, 254f, 196f, 26f, red, true)
            }
            PhotoWatermarkStamp.VHS_CAMCORDER -> {
                panel(32f, 34f, 434f, 76f, glass)
                text("● REC", 137f, 72f, 188f, 46f, 0xffff5252.toInt(), true)
                text("SP [|||]", 343f, 72f, 212f, 38f, paper, true)
                panel(748f, 34f, 300f, 124f, glass)
                text(at.format(DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT)), 898f, 68f, 266f, 46f, paper, true)
                text(date, 898f, 122f, 266f, 38f, paper, true)
            }
            PhotoWatermarkStamp.MEMORY_RECEIPT -> {
                panel(576f, 36f, 468f, 228f, paper)
                text("LOKAP MOMENT", 810f, 80f, 412f, 38f, ink)
                text(place, 810f, 126f, 420f, 30f, ink)
                text(date, 810f, 167f, 410f, 29f, ink, true)
                repeat(40) { i -> panel(611f + i * 10f, 202f, 2f + i * 7 % 6, 38f, ink, 0f) }
            }
            PhotoWatermarkStamp.VIETNAM_PRIDE -> {
                panel(143f, 36f, 794f, 90f, 0xf0b91c1c.toInt(), 18f)
                text("★  Tự hào Việt Nam · $place", 540f, 81f, 742f, 41f, 0xffffe38c.toInt())
            }
        }
        canvas.restore()
        return result
    }
}
