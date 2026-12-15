package vn.nhom2.lokap.data.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import vn.nhom2.lokap.R
import android.net.Uri
import android.provider.DocumentsContract
import coil3.ImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.size.Scale
import coil3.size.Size
import coil3.toBitmap
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import vn.nhom2.lokap.domain.studio.*

internal fun photoData(path: String): Any = if (path.startsWith("/")) File(path) else path

internal fun Context.pageArt(book: Book, page: Page): PageArt? {
    if (page.design(book) == null) return null
    val (bottom, top, title) = when (book.template) {
        Template.LOVE -> Triple(R.drawable.book_love_nen, R.drawable.book_love_tren, R.font.book_mali)
        Template.YOUTH -> Triple(R.drawable.book_youth_nen, R.drawable.book_youth_tren, R.font.book_patrick)
        Template.PASSPORT -> Triple(if (page.stamp) R.drawable.book_passport_nen else R.drawable.book_passport_plain, R.drawable.book_passport_tren, R.font.book_space)
        Template.DAYS -> Triple(R.drawable.book_days_nen, R.drawable.book_days_tren, R.font.book_grandstander)
        Template.DISTANCE -> Triple(R.drawable.book_distance_nen, R.drawable.book_distance_tren, R.font.book_itim)
        Template.PARALLEL -> Triple(R.drawable.book_parallel_nen, R.drawable.book_parallel_tren, R.font.book_bricolage)
    }
    return PageArt(checkNotNull(getDrawable(bottom)).mutate(), checkNotNull(getDrawable(top)).mutate(),
        resources.getFont(R.font.book_be), resources.getFont(title),
        if (book.template == Template.PASSPORT) resources.getFont(R.font.book_space_bold) else null)
}

@Singleton
class AndroidPress @Inject constructor(@param:ApplicationContext private val context: Context) : Press {
    // Bộ tải riêng: bộ tải chung của app có thể đang hạ chất lượng ảnh theo chế độ tiết kiệm dữ liệu.
    private val loader by lazy {
        ImageLoader.Builder(context).diskCachePolicy(CachePolicy.DISABLED).memoryCachePolicy(CachePolicy.DISABLED).build()
    }

    private suspend fun load(path: String, size: Size): Bitmap? {
        val request = ImageRequest.Builder(context).data(photoData(path)).size(size).scale(Scale.FILL)
            .precision(Precision.INEXACT).allowHardware(false).build()
        return (loader.execute(request) as? SuccessResult)?.image?.toBitmap()
    }

    override suspend fun size(path: String): Pixels? = withContext(Dispatchers.IO) {
        if (path.startsWith("/")) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            if (bounds.outWidth > 0) Pixels(bounds.outWidth, bounds.outHeight) else null
        } else load(path, Size.ORIGINAL)?.let { Pixels(it.width, it.height) }
    }

    override fun overflows(book: Book, page: Page, line: Int, material: Material) =
        BookPainter.overflows(book, page, line, material.words, context.pageArt(book, page))

    override suspend fun print(book: Book, material: Material, out: File) = withContext(Dispatchers.Default) {
        val width = pixelsFor(book.paper.width)
        val height = pixelsFor(book.paper.height)
        PdfWriter(out.outputStream().buffered()).use { pdf ->
            book.pages.forEachIndexed { index, page ->
                ensureActive()
                val frames = page.frames(book)
                val images = page.photos.filterKeys { it in frames.indices }.mapNotNull { (slot, placed) ->
                    val path = material.photos[placed.photo] ?: return@mapNotNull null
                    val need = BookPainter.need(frames[slot], book.paper, width, placed.crop.zoom)
                    // Thiếu ảnh mà vẫn ra tệp thì người in không biết trang bị hỏng.
                    slot to (load(path, Size(need.width, need.height)) ?: throw IOException("Không tải được ảnh trang ${index + 1}"))
                }.toMap()
                val sheet = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                try {
                    BookPainter.draw(Canvas(sheet), width.toFloat(), book, page, index + 1, material, editing = false, art = context.pageArt(book, page)) { images[it] }
                    val jpeg = ByteArrayOutputStream().also { sheet.compress(Bitmap.CompressFormat.JPEG, 95, it) }.toByteArray()
                    pdf.page(jpeg, Pixels(width, height), book.paper.width, book.paper.height)
                } finally {
                    sheet.recycle()
                }
            }
        }
    }

    override suspend fun copy(file: File, uri: String) = withContext(Dispatchers.IO) {
        val target = context.contentResolver.openOutputStream(Uri.parse(uri), "w") ?: throw IOException("Không ghi được tệp")
        target.use { to -> file.inputStream().use { it.copyTo(to) } }
        Unit
    }

    override suspend fun discard(uri: String) = withContext(Dispatchers.IO) {
        runCatching { DocumentsContract.deleteDocument(context.contentResolver, Uri.parse(uri)) }
        Unit
    }
}
