package vn.nhom2.lokap.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme

/** "@username" để phân biệt hai người trùng (hoặc gần trùng) tên; null khi chưa biết username. */
fun usernameHandle(username: String?): String? =
    username?.trim()?.removePrefix("@")?.trim()?.takeIf { it.isNotEmpty() }?.let { "@$it" }

/** Dòng chính của nhãn người nhận riêng (cùng chữ với "Ai sẽ thấy ảnh" ở màn soạn). */
fun directRecipientTitle(name: String, username: String?): String =
    "Riêng: ${name.trim().ifBlank { usernameHandle(username).orEmpty() }}"

/**
 * Người nhận ảnh gửi riêng: ổ khoá + "Riêng: <tên đầy đủ>" và "@username" ở dòng dưới.
 * Tên không bị cắt (xuống dòng khi chữ lớn), username giúp phân biệt hai người có phần đầu tên giống nhau.
 * Gộp ngữ nghĩa: trình đọc màn hình đọc liền tên và username.
 */
@Composable
fun DirectRecipientLabel(
    name: String,
    username: String?,
    modifier: Modifier = Modifier,
    textStyle: TextStyle = MaterialTheme.typography.titleMedium
) {
    val colors = LokapTheme.colors
    val handle = usernameHandle(username)
    val showHandle = handle != null && name.isNotBlank()
    Row(
        modifier = modifier.semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(LokapTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.Lock,
            contentDescription = null,
            tint = colors.primary,
            modifier = Modifier.size(24.dp)
        )
        Column(modifier = Modifier.weight(1f, fill = false)) {
            Text(
                text = directRecipientTitle(name, username),
                style = textStyle,
                color = colors.textPrimary
            )
            if (showHandle) {
                Text(
                    text = handle.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary
                )
            }
        }
    }
}
