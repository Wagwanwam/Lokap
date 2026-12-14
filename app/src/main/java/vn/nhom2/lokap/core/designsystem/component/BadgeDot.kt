package vn.nhom2.lokap.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
@Composable
fun BadgeDot(
    count: Int,
    modifier: Modifier = Modifier
) {
    if (count <= 0) return

    val colors = LokapTheme.colors
    val shape = LokapTheme.shapes.pill
    val displayText = if (count > 99) "99+" else count.toString()

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 20.dp, minHeight = 20.dp)
            .clip(shape)
            .background(colors.primary)
            .border(1.5.dp, colors.background, shape)
            .padding(horizontal = 5.dp, vertical = 1.dp),
        contentAlignment = Alignment.Center
    ) {
        // Huy hiệu nằm đè góc icon: chữ hệ thống > 1.3 thì giữ ở mức 1.3 để không che hết icon
        val base = MaterialTheme.typography.labelSmall
        val cap = minOf(1f, 1.3f / LocalDensity.current.fontScale)
        Text(
            text = displayText,
            style = base.copy(fontSize = base.fontSize * cap, lineHeight = base.lineHeight * cap),
            color = colors.onPrimary
        )
    }
}
