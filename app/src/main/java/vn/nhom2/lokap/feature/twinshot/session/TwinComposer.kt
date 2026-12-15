package vn.nhom2.lokap.feature.twinshot.session

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import coil3.ImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.size.Scale
import coil3.size.Size
import coil3.toBitmap
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import vn.nhom2.lokap.data.local.newImageDraft
import vn.nhom2.lokap.domain.repository.AppException

/** Một nửa của ảnh ghép: ảnh (URL hoặc đường dẫn trên máy) + dòng chữ dưới ảnh. */
data class TwinSide(val image: String, val time: String, val city: String?)

data class TwinCompositeSpec(
    val mine: TwinSide,
    val theirs: TwinSide,
    val layout: CompositeLayout,
    /** Chỉ true khi §4.3 xác nhận được (không đoán). */
    val simultaneous: Boolean
)

/** Vẽ ảnh ghép dọc/ngang ra file JPEG tạm trong cache (bị dọn khi rời phòng và khi đăng xuất). */
interface TwinComposer {
    suspend fun compose(spec: TwinCompositeSpec): Result<String>
    fun discard(path: String)
}

@Singleton
class CanvasTwinComposer @Inject constructor(@param:ApplicationContext private val context: Context) : TwinComposer {
    /** Bộ tải riêng, KHÔNG cache đĩa lẫn bộ nhớ: ảnh của bạn kia không ở lại máy sau khi rút ảnh / ngừng liên kết. */
    private val loader by lazy {
        ImageLoader.Builder(context).diskCachePolicy(CachePolicy.DISABLED).memoryCachePolicy(CachePolicy.DISABLED).build()
    }

    private suspend fun load(path: String, w: Int, h: Int): Bitmap? {
        val data: Any = if (path.startsWith("/")) File(path) else path
        val request = ImageRequest.Builder(context).data(data).size(Size(w, h)).scale(Scale.FILL)
            .precision(Precision.INEXACT).allowHardware(false).build()
        return (loader.execute(request) as? SuccessResult)?.image?.toBitmap()
    }

    override suspend fun compose(spec: TwinCompositeSpec): Result<String> = withContext(Dispatchers.IO) {
        try {
            val vertical = spec.layout == CompositeLayout.VERTICAL
            val out = Bitmap.createBitmap(if (vertical) PANEL_W else PANEL_W * 2, if (vertical) PANEL_H * 2 else PANEL_H, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(Color.BLACK)
            listOf(spec.mine, spec.theirs).forEachIndexed { i, side ->
                val left = if (vertical) 0 else i * PANEL_W
                val top = if (vertical) i * PANEL_H else 0
                val panel = Rect(left, top, left + PANEL_W, top + PANEL_H)
                val bmp = load(side.image, PANEL_W, PANEL_H) ?: throw AppException("Chưa tải được ảnh, thử lại sau")
                canvas.drawBitmap(bmp, centerCrop(bmp.width, bmp.height), panel, Paint(Paint.FILTER_BITMAP_FLAG))
                bmp.recycle()
                caption(canvas, panel, listOfNotNull(side.time, side.city?.takeIf { it.isNotBlank() }).joinToString(" · "))
            }
            if (spec.simultaneous) badge(canvas, out.width, out.height, vertical)
            val file = newImageDraft(context.cacheDir)
            file.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            out.recycle()
            Result.success(file.absolutePath)
        } catch (e: CancellationException) {
            throw e
        } catch (e: AppException) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(AppException("Chưa ghép được ảnh, thử lại sau", cause = e))
        }
    }

    override fun discard(path: String) {
        runCatching { File(path).delete() }
    }

    private fun centerCrop(w: Int, h: Int): Rect {
        val target = PANEL_W.toFloat() / PANEL_H
        return if (w.toFloat() / h > target) {
            val cw = (h * target).toInt()
            Rect((w - cw) / 2, 0, (w - cw) / 2 + cw, h)
        } else {
            val ch = (w / target).toInt()
            Rect(0, (h - ch) / 2, w, (h - ch) / 2 + ch)
        }
    }

    /** Chữ giữa, nền mờ tối phía sau (quy chuẩn giao diện). */
    private fun caption(canvas: Canvas, panel: Rect, text: String) {
        if (text.isBlank()) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 40f; typeface = Typeface.DEFAULT_BOLD }
        val bar = RectF(panel.left.toFloat(), panel.bottom - 96f, panel.right.toFloat(), panel.bottom.toFloat())
        canvas.drawRect(bar, Paint().apply { color = Color.argb(140, 0, 0, 0) })
        val w = paint.measureText(text)
        canvas.drawText(text, panel.exactCenterX() - w / 2, bar.centerY() + 14f, paint)
    }

    private fun badge(canvas: Canvas, width: Int, height: Int, vertical: Boolean) {
        val text = "Đồng thời"
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 44f; typeface = Typeface.DEFAULT_BOLD }
        val w = paint.measureText(text)
        val cx = width / 2f
        val cy = if (vertical) height / 2f else 72f
        val pill = RectF(cx - w / 2 - 28f, cy - 40f, cx + w / 2 + 28f, cy + 40f)
        canvas.drawRoundRect(pill, 40f, 40f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(180, 0, 0, 0) })
        canvas.drawText(text, cx - w / 2, cy + 15f, paint)
    }

    private companion object {
        const val PANEL_W = 900
        const val PANEL_H = 1200
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class TwinSessionModule {
    @Binds
    abstract fun composer(impl: CanvasTwinComposer): TwinComposer
}
