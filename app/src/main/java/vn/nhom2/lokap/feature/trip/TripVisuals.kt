package vn.nhom2.lokap.feature.trip

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.core.image.CloudinaryImagePolicy
import vn.nhom2.lokap.domain.collab.TripStatus

/**
 * 15/12: ô lưới và ảnh bìa tải bản nhẹ (w_640, cùng biến thể Tiết kiệm dữ liệu) và nhớ trong RAM để cuộn/quay lại
 * không tải lại. Vẫn không ghi ảnh nhóm xuống bộ nhớ máy.
 */
@Composable
internal fun PrivateImage(path: String, modifier: Modifier, thumbnail: Boolean = false) {
    val model = when {
        path.startsWith("/") -> java.io.File(path)
        thumbnail -> CloudinaryImagePolicy.dataSaverUrl(path,enabled=true)
        else -> path
    }
    AsyncImage(model=ImageRequest.Builder(LocalContext.current).data(model).crossfade(true)
        .diskCachePolicy(CachePolicy.DISABLED).memoryCachePolicy(CachePolicy.ENABLED).build(),
        contentDescription="Ảnh chuyến đi",contentScale=ContentScale.Crop,modifier=modifier)
}

/** Ảnh bìa: ảnh mới nhất của album; chưa có ảnh (hoặc chưa tải xong) thì nền chuyển màu hồng–tím kèm icon. */
@Composable
internal fun CoverImage(url: String?, modifier: Modifier, thumbnail: Boolean) {
    val colors = LokapTheme.colors
    Box(modifier.background(Brush.linearGradient(listOf(colors.primarySoft,colors.accentLilac))),
        contentAlignment=Alignment.Center) {
        Icon(Icons.Rounded.PhotoLibrary,null,Modifier.size(40.dp),tint=colors.onPrimarySoft.copy(alpha=0.6f))
        if (url != null) PrivateImage(url,Modifier.fillMaxSize(),thumbnail)
    }
}

internal fun statusLabel(status: TripStatus) = when (status) {
    TripStatus.UPCOMING -> "Sắp tới"
    TripStatus.ONGOING -> "Đang đi"
    TripStatus.DONE -> "Đã xong"
}

/** Nhãn trạng thái đặt trên ảnh: nền tối mờ, chữ trắng, chấm màu theo trạng thái. */
@Composable
internal fun StatusPill(status: TripStatus, modifier: Modifier = Modifier) {
    val colors = LokapTheme.colors
    val dot = when (status) {
        TripStatus.UPCOMING -> colors.accentCyan
        TripStatus.ONGOING -> colors.accentLime
        TripStatus.DONE -> Color.White.copy(alpha=0.6f)
    }
    Row(modifier.clip(CircleShape).background(Color.Black.copy(alpha=0.55f)).padding(horizontal=12.dp,vertical=6.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
        Text(statusLabel(status),style=MaterialTheme.typography.labelMedium.copy(fontWeight=FontWeight.SemiBold),
            color=Color.White)
    }
}

/** Icon trong vòng tròn hồng nhạt, như các lối vào ở màn Hồ sơ. */
@Composable
internal fun IconBadge(icon: ImageVector, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val colors = LokapTheme.colors
    Box(modifier.size(size).clip(CircleShape).background(colors.primarySoft),contentAlignment=Alignment.Center) {
        Icon(icon,null,Modifier.size(if (size > 48.dp) size * 0.5f else 24.dp),tint=colors.onPrimarySoft)
    }
}

/** Ô thao tác icon trên, chữ dưới (cùng kiểu ô lối vào ở Hồ sơ). [primary] tô hồng cho thao tác chính. */
@Composable
internal fun ActionTile(
    icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    primary: Boolean = false, enabled: Boolean = true
) {
    val colors = LokapTheme.colors
    Surface(onClick=onClick,enabled=enabled,shape=RoundedCornerShape(14.dp),
        color=if (primary) colors.primary else colors.surface,
        contentColor=if (primary) colors.buttonText else colors.textPrimary,
        border=if (primary) null else BorderStroke(0.7.dp,colors.outline.copy(alpha=0.6f)),
        modifier=modifier.fillMaxHeight().heightIn(min=72.dp).alpha(if (enabled) 1f else 0.4f)) {
        Column(Modifier.padding(vertical=12.dp,horizontal=6.dp),horizontalAlignment=Alignment.CenterHorizontally,
            verticalArrangement=Arrangement.spacedBy(6.dp,Alignment.CenterVertically)) {
            Icon(icon,null,Modifier.size(28.dp),tint=if (primary) colors.buttonText else colors.primary)
            Text(label,style=MaterialTheme.typography.labelLarge.copy(fontWeight=FontWeight.SemiBold),
                textAlign=TextAlign.Center,maxLines=2,overflow=TextOverflow.Ellipsis)
        }
    }
}

internal fun roleIcon(role: String): ImageVector = when (role) {
    "owner" -> Icons.Rounded.Star
    "editor" -> Icons.Rounded.EditNote
    else -> Icons.Rounded.AddAPhoto
}

@Composable
internal fun RoleChip(role: String, modifier: Modifier = Modifier) {
    val colors = LokapTheme.colors
    Row(modifier.clip(CircleShape).background(colors.primarySoft).padding(start=8.dp,end=12.dp,top=4.dp,bottom=4.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        Icon(roleIcon(role),null,Modifier.size(24.dp),tint=colors.onPrimarySoft)
        Text(roleLabel(role),style=MaterialTheme.typography.labelLarge.copy(fontWeight=FontWeight.SemiBold),
            color=colors.onPrimarySoft)
    }
}

@Composable
internal fun InitialAvatar(name: String, modifier: Modifier = Modifier) {
    val colors = LokapTheme.colors
    Box(modifier.size(44.dp).clip(CircleShape).background(colors.primarySoft),contentAlignment=Alignment.Center) {
        Text(name.trim().firstOrNull()?.uppercase() ?: "?",style=MaterialTheme.typography.titleMedium.copy(
            fontWeight=FontWeight.Bold),color=colors.onPrimarySoft)
    }
}

/** Một dòng icon + chữ (ngày, địa điểm, giờ gửi…). */
@Composable
internal fun IconText(
    icon: ImageVector, text: String, modifier: Modifier = Modifier, color: Color = LokapTheme.colors.textSecondary,
    maxLines: Int = 1
) {
    Row(modifier,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        Icon(icon,null,Modifier.size(24.dp),tint=color)
        Text(text,style=MaterialTheme.typography.bodyMedium,color=color,maxLines=maxLines,overflow=TextOverflow.Ellipsis)
    }
}

/** Khối trống của Album chung: icon hợp ngữ cảnh thay vì icon chung của EmptyState. */
@Composable
internal fun TripEmpty(icon: ImageVector, title: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(vertical=32.dp),horizontalAlignment=Alignment.CenterHorizontally,
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        IconBadge(icon,size=72.dp)
        Text(title,style=MaterialTheme.typography.titleMedium,color=LokapTheme.colors.textSecondary)
    }
}
