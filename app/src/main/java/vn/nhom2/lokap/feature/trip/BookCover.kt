package vn.nhom2.lokap.feature.trip

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import vn.nhom2.lokap.core.designsystem.adaptive.isLargeFont
import vn.nhom2.lokap.domain.collab.TripDateRules
import vn.nhom2.lokap.domain.collab.TripInfo
import vn.nhom2.lokap.domain.collab.tripThumbnail

internal val AlbumPaper = Color(0xFFFFFDF7)
internal val AlbumInk = Color(0xFF18181B)
internal val AlbumStamp = Color(0xFFBE185D)
private val spines = listOf(Color(0xFF9D174D), Color(0xFF166534), Color(0xFF7C2D12), Color(0xFF312E81))

@Composable
internal fun BookCover(info: TripInfo, photo: String?, open: () -> Unit) {
    val shape = RoundedCornerShape(4.dp, 14.dp, 14.dp, 4.dp)
    val spine = spines[coverIndex(info.id)]
    val large = isLargeFont()
    val sizing = if (large) Modifier.height(IntrinsicSize.Min) else Modifier.aspectRatio(3f / 4f)
    Row(Modifier.fillMaxWidth().shadow(4.dp, shape).clip(shape).background(AlbumPaper)
        .clickable(onClick = open).then(sizing)) {
        Box(Modifier.width(12.dp).fillMaxHeight().background(Brush.horizontalGradient(
            listOf(spine, lerp(spine, Color.White, .22f), spine))))
        Column(Modifier.weight(1f)) {
            Box(if (large) Modifier.fillMaxWidth().aspectRatio(1.4f) else Modifier.fillMaxWidth().weight(1f)) {
                Landscape(info.id, Modifier.matchParentSize())
                if (photo != null) PrivateImage(tripThumbnail(photo), Modifier.matchParentSize())
                val status = remember(info) { runCatching { TripDateRules.status(info, info.today()) }.getOrNull() }
                if (status != null && !info.closed) StatusPill(status, Modifier.align(Alignment.TopStart).padding(8.dp))
                if (info.closed) Icon(Icons.Rounded.Lock, "Đã đóng", tint = AlbumPaper,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                        .background(spine, RoundedCornerShape(12.dp)).padding(4.dp).size(24.dp))
            }
            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                Text(info.title, color = AlbumInk, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis)
                Text(tripDates(info.start, info.end), color = AlbumInk.copy(alpha = .78f),
                    style = MaterialTheme.typography.bodySmall, maxLines = if (large) 4 else 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun Landscape(id: String, modifier: Modifier) {
    val index = coverIndex(id)
    val ink = spines[index]
    val sky = listOf(0xFFFFDBDA, 0xFFCCEBD9, 0xFFFFDFB9, 0xFFDAD9FF)[index]
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val u = size.minDimension
        drawRect(Color(sky))
        drawCircle(if (index == 3) AlbumPaper else Color(0xFFFFF1B5), u * .157f,
            Offset(w * (if (index % 2 == 0) .71f else .28f), h * .30f))
        fun ridge(y: Float, slope: Float, fill: Color) {
            drawPath(Path().apply {
                moveTo(0f, h*y)
                cubicTo(w*.34f, h*(y-slope), w*.7f, h*(y+slope), w, h*(y-.09f))
                lineTo(w, h); lineTo(0f, h); close()
            }, fill)
        }
        ridge(.57f, .44f, lerp(ink, Color(sky), .66f))
        ridge(.68f, -.34f, lerp(ink, Color(sky), .32f))
        when (index) {
            0 -> { // Cầu vòm
                drawLine(ink, Offset(0f,h*.62f), Offset(w,h*.62f), u*.035f)
                repeat(4) { i ->
                    drawArc(ink, 180f, 180f, false, Offset(w*i/4, h*.52f), Size(w/4,h*.2f),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(u*.02f))
                    drawRect(ink,Offset(w*i/4,h*.62f),Size(u*.02f,h*.22f))
                }
            }
            1 -> for (i in 0..5) {
                val x = w*(.38f+i*.11f)
                val y = h*(.30f+(i%3)*.09f)
                drawPath(Path().apply { moveTo(x,y); lineTo(x-u*.12f,h*.84f); lineTo(x+u*.12f,h*.84f); close() }, ink)
            }
            2 -> for (i in 0..4) {
                val x=w*i/5
                val y=h*(.54f+(i%2)*.09f)
                drawRect(ink, Offset(x,y), Size(.2f*w,h*.34f))
                drawPath(Path().apply { moveTo(x,y); lineTo(x+w*.1f,y-h*.16f); lineTo(x+w*.2f,y); close() }, ink)
                drawRect(AlbumPaper, Offset(x+.08f*w,y+h*.05f), Size(w*.04f,h*.07f))
            }
            else -> {
                drawPath(Path().apply { moveTo(w*.63f,h*.35f); lineTo(w*.63f,h*.72f); lineTo(w*.83f,h*.72f); close() }, AlbumPaper)
                drawPath(Path().apply { moveTo(w*.60f,h*.44f); lineTo(w*.60f,h*.72f); lineTo(w*.46f,h*.72f); close() }, ink)
                drawLine(ink,Offset(w*.44f,h*.76f),Offset(w*.86f,h*.76f),u*.05f,StrokeCap.Round)
            }
        }
        ridge(.87f,.16f,ink)
    }
}

