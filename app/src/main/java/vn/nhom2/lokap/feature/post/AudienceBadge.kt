package vn.nhom2.lokap.feature.post

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Public
import androidx.compose.ui.graphics.vector.ImageVector
import vn.nhom2.lokap.domain.model.Audience

internal val Audience.badgeLabel: String
    get() = when (this) {
        Audience.DIRECT -> "Riêng tư"
        Audience.FRIENDS -> "Bạn bè"
        Audience.PUBLIC -> "Công khai"
    }

internal val Audience.badgeIcon: ImageVector
    get() = when (this) {
        Audience.DIRECT -> Icons.Filled.Lock
        Audience.FRIENDS -> Icons.Filled.People
        Audience.PUBLIC -> Icons.Filled.Public
    }
