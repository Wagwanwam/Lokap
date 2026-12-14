package vn.nhom2.lokap.core.designsystem.adaptive

import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview

/** Bộ preview cỡ màn khó: 320dp, chữ lớn, ngang, tablet. */
@Preview(name = "320dp", widthDp = 320, heightDp = 568, showBackground = true, backgroundColor = 0xFF121214)
@Preview(
    name = "320dp chữ 1.5",
    widthDp = 320,
    heightDp = 568,
    fontScale = 1.5f,
    showBackground = true,
    backgroundColor = 0xFF121214
)
@Preview(name = "Chữ 2.0", widthDp = 411, heightDp = 891, fontScale = 2f, showBackground = true, backgroundColor = 0xFF121214)
@Preview(name = "Ngang", widthDp = 891, heightDp = 411, showBackground = true, backgroundColor = 0xFF121214)
@Preview(name = "Tablet", device = Devices.TABLET, showBackground = true, backgroundColor = 0xFF121214)
annotation class LokapAdaptivePreviews
