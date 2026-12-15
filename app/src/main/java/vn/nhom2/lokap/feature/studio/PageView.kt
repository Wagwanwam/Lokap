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
import androidx.compose.ui.graphics.drawscope.rotate
import vn.nhom2.lokap.data.studio.pageArt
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
    selectedSlot: Int? = null, onSlot: ((Int) -> Unit)? = null
) {
    val context = LocalContext.current
    val art = remember(context, book.template, book.templateVersion, book.paper, page.layout, page.stamp) { context.pageArt(book, page) }
    val label = "Trang $number, ${page.layout.label}"
    BoxWithConstraints(modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))) {
        val width = constraints.maxWidth
        val paths = page.photos.mapNotNull { (slot, placed) -> material.photos[placed.photo]?.let { slot to it } }.toMap()
        val images = remember(paths) { mutableStateMapOf<Int, Bitmap>() }
        LaunchedEffect(paths, width, book.paper, art) {
            val frames = page.frames(book)
            for ((slot, path) in paths) launch {
                val need = BookPainter.need(frames.getOrNull(slot) ?: return@launch, book.paper, width, 1.5f)
                val request = ImageRequest.Builder(context).data(photoData(path)).size(need.width, need.height).scale(Scale.FILL)
                    .allowHardware(false).diskCachePolicy(CachePolicy.DISABLED).build()
                (context.imageLoader.execute(request) as? SuccessResult)?.let { images[slot] = it.image.toBitmap() }
            }
        }
        val accent = LokapTheme.colors.primary
        val currentTap by rememberUpdatedState(onSlot)
        Canvas(Modifier.fillMaxWidth().aspectRatio(book.paper.width / book.paper.height)
            .semantics { contentDescription = label }
            .then(if (onSlot == null) Modifier else Modifier.pointerInput(page.layout, page.month, art) {
                detectTapGestures { at ->
                    val x = at.x / size.width
                    val y = at.y / size.height
                    page.hit(book, x, y)?.let { currentTap?.invoke(it) }
                }
            })) {
            // Đọc trạng thái ngoài lệnh vẽ gốc để Compose biết phải vẽ lại khi ảnh về.
            val ready = images.toMap()
            drawIntoCanvas {
                BookPainter.draw(it.nativeCanvas, size.width, book, page, number, material, editing, art) { slot -> ready[slot] }
            }
            selectedSlot?.let { page.frames(book).getOrNull(it) }?.let { box ->
                rotate(box.rotation, androidx.compose.ui.geometry.Offset((box.x + box.w/2) * size.width, (box.y + box.h/2) * size.height)) {
                    drawRect(accent, androidx.compose.ui.geometry.Offset(box.x * size.width, box.y * size.height),
                    androidx.compose.ui.geometry.Size(box.w * size.width, box.h * size.height),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()))
                }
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
    val snack = remember { SnackbarHostState() }
    var lastNotice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(notice, title) {
        val fresh = lastNotice != notice
        lastNotice = notice
        if (fresh && notice != null) snack.showSnackbar(notice)
    }
    Box(Modifier.fillMaxSize().background(LokapTheme.colors.background).windowInsetsPadding(WindowInsets.safeDrawing)
        .imePadding().padding(bottom = LocalTabBarSpace.current).centeredMaxWidth(ListMaxWidth)) {
      Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Quay lại", Modifier.size(28.dp)) }
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            actions()
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        content()
      }
      SnackbarHost(snack, Modifier.align(Alignment.BottomCenter))
    }
}
