package vn.nhom2.lokap.feature.trip

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.collab.TripStatus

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
