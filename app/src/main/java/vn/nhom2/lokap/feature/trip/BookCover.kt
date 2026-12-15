package vn.nhom2.lokap.feature.trip

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import vn.nhom2.lokap.core.designsystem.adaptive.isLargeFont
import vn.nhom2.lokap.core.designsystem.component.LokapLogo
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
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
                CoverImage(photo?.let(::tripThumbnail), Modifier.matchParentSize(), thumbnail = true)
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

/** Giữ logo trên nền trung tính khi album trống, đang tải hoặc ảnh bìa không còn đọc được. */
@Composable
internal fun CoverImage(url: String?, modifier: Modifier, thumbnail: Boolean = false) {
    var loaded by remember(url) { mutableStateOf(false) }
    Box(modifier.background(LokapTheme.colors.surfaceHigh), contentAlignment = Alignment.Center) {
        if (!loaded) {
            LokapLogo(
                modifier = if (thumbnail) Modifier.padding(top = 24.dp) else Modifier,
                size = if (thumbnail) 64.dp else 88.dp
            )
        }
        if (!url.isNullOrBlank()) {
            PrivateImage(url, Modifier.fillMaxSize(), onLoaded = { loaded = true })
        }
    }
}
