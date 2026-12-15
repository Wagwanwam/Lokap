package vn.nhom2.lokap.feature.twinshot

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import vn.nhom2.lokap.core.designsystem.component.LokapCircleIconButton
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.twinshot.TwinActivity

/** Thanh trên cùng của TwinShot (chép từ CityTopBar, không gọi chéo sang feature/city). */
@Composable
internal fun TwinTopBar(
    title: String,
    onBack: () -> Unit,
    actions: @Composable () -> Unit = {}
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = spacing.md, vertical = spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.sm)
    ) {
        LokapCircleIconButton(icon = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại", onClick = onBack)
        Text(
            title, style = MaterialTheme.typography.titleLarge, color = colors.textPrimary,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
        )
        actions()
    }
}

/** Biểu tượng của mỗi thẻ hoạt động (không kèm ảnh mẫu). */
internal val TwinActivity.icon: ImageVector
    get() = when (this) {
        TwinActivity.DINNER -> Icons.Rounded.Restaurant
        TwinActivity.STUDY -> Icons.AutoMirrored.Rounded.MenuBook
        TwinActivity.SKY -> Icons.Rounded.WbTwilight
        TwinActivity.COFFEE -> Icons.Rounded.LocalCafe
        TwinActivity.DRAW -> Icons.Rounded.Brush
    }

@Composable
internal fun TwinSectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text, style = MaterialTheme.typography.titleMedium, color = LokapTheme.colors.textPrimary,
        modifier = modifier.padding(top = LokapTheme.spacing.sm)
    )
}

/** Thẻ nền tối có viền, dùng cho lời mời, đề xuất, lần hẹn. */
@Composable
internal fun TwinCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val colors = LokapTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(LokapTheme.shapes.card)
            .background(colors.surface)
            .border(1.dp, colors.outline, LokapTheme.shapes.card)
            .padding(LokapTheme.spacing.lg),
        verticalArrangement = Arrangement.spacedBy(LokapTheme.spacing.sm),
        content = content
    )
}

/** Dòng có biểu tượng 24dp + chữ (danh sách "Thông tin sẽ dùng chung"). */
@Composable
internal fun TwinIconLine(icon: ImageVector, text: String, modifier: Modifier = Modifier) {
    val colors = LokapTheme.colors
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LokapTheme.spacing.md)
    ) {
        Icon(icon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(24.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary)
    }
}

@Composable
internal fun TwinConfirmDialog(
    title: String,
    text: String?,
    confirm: String,
    busy: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(title) },
        text = if (text != null) { { Text(text) } } else null,
        confirmButton = { TextButton(onClick = onConfirm, enabled = !busy) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Không") } }
    )
}
