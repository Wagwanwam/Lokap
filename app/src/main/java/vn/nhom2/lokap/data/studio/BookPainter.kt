package vn.nhom2.lokap.data.studio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout as TextLayout
import android.text.StaticLayout
import android.text.TextPaint
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlin.math.ceil
import kotlin.math.max
import vn.nhom2.lokap.domain.studio.*

/**
 * Vẽ một trang sách, dùng chung cho xem trước và PDF nên hai bên luôn giống nhau.
 * Mọi phép đo làm trên đơn vị 0,1 mm rồi mới phóng, nên chữ xuống dòng không phụ thuộc cỡ màn hình.
 */
object BookPainter {
    /** Màu giấy, luôn sáng kể cả khi app ở chế độ tối. */
    val tints = listOf(0xFFFFFDF7.toInt(), 0xFFFDF2F8.toInt(), 0xFFEFF6FF.toInt(), 0xFFF0FDF4.toInt())
    private const val INK = 0xFF18181B.toInt()
    private const val MUTED = 0xFF6B7280.toInt()
    private const val EMPTY = 0xFFE5E7EB.toInt()
    private const val STAMP = 0xFFBE185D.toInt()
    private const val UNITS = 10f
    private const val UNITS_PER_POINT = 25.4f / 72 * UNITS

    private fun Box.on(paper: Paper) = RectF(x * paper.width * UNITS, y * paper.height * UNITS,
        (x + w) * paper.width * UNITS, (y + h) * paper.height * UNITS)

    private fun brush(page: Page, size: Float, paper: Paper, bold: Boolean, ink: Int) =
        TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
            // Cỡ chữ khai cho khổ rộng 20 cm, khổ nhỏ hơn thì thu theo.
            textSize = size * UNITS_PER_POINT * paper.width / Paper.SQUARE.width
            color = ink
            typeface = Typeface.create(if (page.serif) Typeface.SERIF else Typeface.SANS_SERIF,
                if (bold) Typeface.BOLD else Typeface.NORMAL)
        }

    private fun layout(text: String, page: Page, box: TextBox, paper: Paper, ink: Int): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, brush(page, box.size, paper, box.bold, ink), box.box.on(paper).width().toInt())
            .setAlignment(if (box.center) TextLayout.Alignment.ALIGN_CENTER else TextLayout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false).build()

    private fun text(page: Page, line: Int, words: Map<String, String>): String =
        page.lines[line]?.let { if (it.word.isEmpty()) it.text else words[it.word].orEmpty() }.orEmpty()

    fun overflows(paper: Paper, page: Page, line: Int, words: Map<String, String>): Boolean {
        val box = page.texts().getOrNull(line) ?: return false
        val text = text(page, line, words)
        return text.isNotBlank() && layout(text, page, box, paper, INK).height > box.box.on(paper).height()
    }

    /** Cạnh ảnh cần có để in nét ở khung [box], theo số điểm ảnh của trang rộng [pageWidth]. */
    fun need(box: Box, paper: Paper, pageWidth: Int, zoom: Float): Pixels {
        val scale = pageWidth / paper.width * zoom
        return Pixels(ceil(box.w * paper.width * scale).toInt().coerceAtLeast(1), ceil(box.h * paper.height * scale).toInt().coerceAtLeast(1))
    }

    /**
     * [width] là bề rộng trang trên [canvas]. [editing] thì hiện khung trống và câu gợi ý; bản in để trắng.
     * [number] là số trang, 0 thì không ghi.
     */
    fun draw(
        canvas: Canvas, width: Float, book: Book, page: Page, number: Int, material: Material, editing: Boolean,
        bitmap: (Int) -> Bitmap?
    ) {
        val paper = book.paper
        val scale = width / (paper.width * UNITS)
        canvas.save()
        canvas.scale(scale, scale)
        canvas.drawRect(0f, 0f, paper.width * UNITS, paper.height * UNITS,
            Paint().apply { color = tints[page.tint.coerceIn(tints.indices)] })
        page.frames().forEachIndexed { slot, box ->
            val frame = box.on(paper)
            val image = bitmap(slot)
            if (image != null) photo(canvas, image, frame, page.photos[slot]?.crop ?: Crop())
            else if (editing || page.layout == Layout.MONTH) canvas.drawRect(frame, Paint().apply { color = EMPTY })
            if (page.layout == Layout.MONTH) day(canvas, page, paper, frame, slot + 1)
        }
        page.texts().forEachIndexed { i, box -> words(canvas, page, i, box, paper, material.words, editing) }
        if (page.layout == Layout.END && book.qr && material.qr.isNotEmpty()) qr(canvas, material.qr, QR_BOX.on(paper))
        if (number > 0 && page.layout != Layout.COVER) {
            val brush = brush(page, 8f, paper, false, MUTED).apply { textAlign = Paint.Align.CENTER }
            canvas.drawText("$number", paper.width * UNITS / 2, paper.height * UNITS * 0.965f, brush)
        }
        canvas.restore()
    }

    private fun photo(canvas: Canvas, image: Bitmap, frame: RectF, crop: Crop) {
        val scale = max(frame.width() / image.width, frame.height() / image.height) * crop.zoom.coerceAtLeast(1f)
        val w = frame.width() / scale
        val h = frame.height() / scale
        val x = (crop.x * image.width - w / 2).coerceIn(0f, (image.width - w).coerceAtLeast(0f))
        val y = (crop.y * image.height - h / 2).coerceIn(0f, (image.height - h).coerceAtLeast(0f))
        canvas.drawBitmap(image, Rect(x.toInt(), y.toInt(), ceil(x + w).toInt(), ceil(y + h).toInt()), frame,
            Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    }

    private fun day(canvas: Canvas, page: Page, paper: Paper, frame: RectF, number: Int) {
        val brush = brush(page, 8f, paper, true, INK)
        val label = "$number"
        val pad = frame.width() * 0.06f
        val back = RectF(frame.left, frame.top, frame.left + brush.measureText(label) + pad * 2, frame.top + brush.textSize + pad * 2)
        canvas.drawRect(back, Paint().apply { color = tints[page.tint.coerceIn(tints.indices)] })
        canvas.drawText(label, frame.left + pad, frame.top + pad + brush.textSize * 0.85f, brush)
    }

    private fun words(canvas: Canvas, page: Page, line: Int, box: TextBox, paper: Paper, words: Map<String, String>, editing: Boolean) {
        val text = text(page, line, words)
        if (text.isBlank() && !editing) return
        val area = box.box.on(paper)
        val stamped = box.stamp && page.stamp
        val layout = layout(text.ifBlank { box.hint }, page, box, paper,
            if (text.isBlank()) MUTED else if (stamped) STAMP else INK)
        canvas.save()
        if (stamped) {
            canvas.rotate(-6f, area.centerX(), area.centerY())
            canvas.drawRoundRect(area, 20f, 20f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = STAMP; style = Paint.Style.STROKE; strokeWidth = 6f
            })
        }
        canvas.translate(area.left, if (stamped) area.centerY() - layout.height / 2f else area.top)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun qr(canvas: Canvas, text: String, area: RectF) {
        val code = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 1, 1, mapOf(EncodeHintType.MARGIN to 0))
        val side = minOf(area.width(), area.height())
        val cell = side / code.width
        val left = area.centerX() - side / 2
        val ink = Paint().apply { color = INK }
        for (y in 0 until code.height) for (x in 0 until code.width) if (code[x, y]) {
            canvas.drawRect(left + x * cell, area.top + y * cell, left + (x + 1) * cell, area.top + (y + 1) * cell, ink)
        }
    }
}
