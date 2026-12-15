package vn.nhom2.lokap.feature.studio

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.imageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Scale
import coil3.toBitmap
import kotlinx.coroutines.launch
import vn.nhom2.lokap.core.designsystem.adaptive.*
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.data.studio.BookPainter
import vn.nhom2.lokap.data.studio.photoData
import vn.nhom2.lokap.domain.studio.*

/** Trang sách vẽ bằng đúng bộ vẽ của PDF. [onSlot] báo ô ảnh được chạm. */
@Composable
internal fun PageView(
    book: Book, page: Page, number: Int, material: Material, editing: Boolean, modifier: Modifier = Modifier,
    onSlot: ((Int) -> Unit)? = null
) {
    val context = LocalContext.current
    val label = "Trang $number, ${page.layout.label}"
    BoxWithConstraints(modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))) {
        val width = constraints.maxWidth
        val paths = page.photos.mapNotNull { (slot, placed) -> material.photos[placed.photo]?.let { slot to it } }.toMap()
        val images = remember(paths) { mutableStateMapOf<Int, Bitmap>() }
        LaunchedEffect(paths, width, book.paper) {
            val frames = page.frames()
            for ((slot, path) in paths) launch {
                val need = BookPainter.need(frames.getOrNull(slot) ?: return@launch, book.paper, width, 1.5f)
                val request = ImageRequest.Builder(context).data(photoData(path)).size(need.width, need.height).scale(Scale.FILL)
                    .allowHardware(false).diskCachePolicy(CachePolicy.DISABLED).build()
                (context.imageLoader.execute(request) as? SuccessResult)?.let { images[slot] = it.image.toBitmap() }
            }
        }
        Canvas(Modifier.fillMaxWidth().aspectRatio(book.paper.width / book.paper.height)
            .semantics { contentDescription = label }
            .then(if (onSlot == null) Modifier else Modifier.pointerInput(page.layout, page.month) {
                detectTapGestures { at ->
                    val x = at.x / size.width
                    val y = at.y / size.height
                    page.frames().indexOfFirst { x in it.x..it.x + it.w && y in it.y..it.y + it.h }.takeIf { it >= 0 }?.let(onSlot)
                }
            })) {
            // Đọc trạng thái ngoài lệnh vẽ gốc để Compose biết phải vẽ lại khi ảnh về.
            val ready = images.toMap()
            drawIntoCanvas {
                BookPainter.draw(it.nativeCanvas, size.width, book, page, number, material, editing) { slot -> ready[slot] }
            }
        }
    }
}

/** Khung chung của các màn Studio. */
@Composable
internal fun StudioFrame(
    title: String, back: () -> Unit, busy: Boolean, notice: String?, actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    Column(Modifier.fillMaxSize().background(LokapTheme.colors.background).windowInsetsPadding(WindowInsets.safeDrawing)
        .imePadding().padding(bottom = LocalTabBarSpace.current).centeredMaxWidth(ListMaxWidth)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Quay lại", Modifier.size(28.dp)) }
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            actions()
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        notice?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = LokapTheme.colors.primaryText) }
        content()
    }
}
