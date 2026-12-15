package vn.nhom2.lokap.feature.passport

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import vn.nhom2.lokap.core.designsystem.component.ErrorState
import vn.nhom2.lokap.core.designsystem.component.LokapPulseLoader
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme

private val DayFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")

internal fun Instant.toVnDay(): String = DayFormat.format(atZone(ZoneId.of("Asia/Ho_Chi_Minh")))

/** Thanh trên chung của Dấu chân / Dấu mộc: ←, tiêu đề, chip số đếm. */
@Composable
internal fun PassportTopBar(title: String, countLabel: String?, onBack: () -> Unit) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.sm, vertical = spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.xs)
    ) {
        IconButton(onClick = onBack) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Quay lại",
                tint = colors.textPrimary
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (countLabel != null) {
            Box(
                modifier = Modifier
                    .padding(end = spacing.sm)
                    .clip(LokapTheme.shapes.pill)
                    .background(colors.primarySoft)
                    .padding(horizontal = spacing.sm, vertical = spacing.xs)
            ) {
                Text(
                    text = countLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = colors.onPrimarySoft
                )
            }
        }
    }
}

/** Đang tải / lỗi dùng chung; trả true khi đã vẽ một trong hai. */
@Composable
internal fun PassportLoadOrError(state: PassportUiState, onRetry: () -> Unit): Boolean {
    when {
        state.isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            LokapPulseLoader()
        }
        state.errorMessage != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            ErrorState(
                message = state.errorMessage,
                onRetry = onRetry,
                modifier = Modifier.padding(LokapTheme.spacing.lg)
            )
        }
        else -> return false
    }
    return true
}
