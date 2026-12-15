package vn.nhom2.lokap.data.studio

import java.io.Closeable
import java.io.OutputStream
import java.util.Locale
import vn.nhom2.lokap.domain.studio.Pixels

/**
 * PDF tối giản, mỗi trang là một ảnh JPEG. Ghi thẳng ra đĩa nên mỗi lúc chỉ giữ một trang trong bộ nhớ;
 * PdfDocument của Android giữ mọi ảnh tới lúc ghi.
 */
class PdfWriter(private val out: OutputStream) : Closeable {
    private var at = 0
    /** Vị trí của đối tượng thứ i+1. 1 là catalog, 2 là danh sách trang, ghi sau cùng. */
    private val offsets = mutableListOf(0, 0)
    private val pages = mutableListOf<Int>()

    init { write("%PDF-1.4\n") }

    private fun write(bytes: ByteArray) {
        out.write(bytes)
        at += bytes.size
    }
    private fun write(text: String) = write(text.toByteArray(Charsets.ISO_8859_1))

    private fun begin(id: Int) {
        offsets[id - 1] = at
        write("$id 0 obj\n")
    }
    private fun next(): Int {
        offsets += 0
        return offsets.size.also(::begin)
    }
    private fun stream(dictionary: String, body: ByteArray): Int {
        val id = next()
        write("<< $dictionary/Length ${body.size} >>\nstream\n")
        write(body)
        write("\nendstream\nendobj\n")
        return id
    }

    /** [width] và [height] là cỡ giấy thật, tính bằng milimét. */
    fun page(jpeg: ByteArray, size: Pixels, width: Float, height: Float) {
        fun points(mm: Float) = String.format(Locale.ROOT, "%.2f", mm / 25.4f * 72)
        val (w, h) = points(width) to points(height)
        val image = stream("/Type /XObject /Subtype /Image /Width ${size.width} /Height ${size.height} " +
            "/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode ", jpeg)
        val content = stream("", "q $w 0 0 $h 0 0 cm /P Do Q".toByteArray())
        pages += next()
        write("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $w $h] /Contents $content 0 R " +
            "/Resources << /XObject << /P $image 0 R >> >> >>\nendobj\n")
    }

    override fun close() = out.use {
        begin(1)
        write("<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
        begin(2)
        write("<< /Type /Pages /Count ${pages.size} /Kids [${pages.joinToString(" ") { id -> "$id 0 R" }}] >>\nendobj\n")
        val table = at
        write("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n")
        for (offset in offsets) write(String.format(Locale.ROOT, "%010d 00000 n \n", offset))
        write("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$table\n%%EOF\n")
    }
}
