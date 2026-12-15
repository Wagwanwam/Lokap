package vn.nhom2.lokap.core.designsystem.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.*
import vn.nhom2.lokap.core.designsystem.adaptive.isLargeFont
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
enum class MainTab(val title: String) {
    FEED("Khám phá"),
    MAP("Bản đồ"),
    CAMERA("Chụp"),
    INBOX("Hộp thư"),
    PROFILE("Hồ sơ")
}

/** Chiều cao hàng tab (chưa tính thanh điều hướng hệ thống); màn nằm dưới thanh này dùng để chừa chỗ. */
val LokapBottomNavBarHeight = 62.dp

@Composable
fun LokapBottomNavBar(
    currentTab: MainTab,
    onTabSelected: (MainTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    // Chữ lớn hoặc máy hẹp: chỉ còn icon 32dp, thanh vẫn cao 68dp
    val showLabel = !isLargeFont() && !LokapTheme.windowClass.isNarrow

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        color = colors.surface,
        border = BorderStroke(
            width = 0.8.dp,
            color = colors.outline.copy(alpha = 0.25f)
        ),
        shadowElevation = 8.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = LokapBottomNavBarHeight)
                    .padding(horizontal = spacing.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {

                BottomNavItem(
                    icon = if (currentTab == MainTab.FEED) Icons.Filled.Explore else Icons.Outlined.Explore,
                    label = MainTab.FEED.title,
                    isSelected = currentTab == MainTab.FEED,
                    showLabel = showLabel,
                    onClick = { onTabSelected(MainTab.FEED) },
                    modifier = Modifier.weight(1f)
                )

                BottomNavItem(
                    icon = if (currentTab == MainTab.MAP) Icons.Filled.Map else Icons.Outlined.Map,
                    label = MainTab.MAP.title,
                    isSelected = currentTab == MainTab.MAP,
                    showLabel = showLabel,
                    onClick = { onTabSelected(MainTab.MAP) },
                    modifier = Modifier.weight(1f)
                )

                CameraCenterButton(
                    isSelected = currentTab == MainTab.CAMERA,
                    onClick = { onTabSelected(MainTab.CAMERA) }
                )

                BottomNavItem(
                    icon = if (currentTab == MainTab.INBOX) Icons.Filled.ChatBubble else Icons.Outlined.ChatBubbleOutline,
                    label = MainTab.INBOX.title,
                    isSelected = currentTab == MainTab.INBOX,
                    showLabel = showLabel,
                    onClick = { onTabSelected(MainTab.INBOX) },
                    modifier = Modifier.weight(1f)
                )

                BottomNavItem(
                    icon = if (currentTab == MainTab.PROFILE) Icons.Filled.Person else Icons.Outlined.PersonOutline,
                    label = MainTab.PROFILE.title,
                    isSelected = currentTab == MainTab.PROFILE,
                    showLabel = showLabel,
                    onClick = { onTabSelected(MainTab.PROFILE) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun CameraCenterButton(
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val colors = LokapTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = when {
            isPressed -> 0.88f
            isSelected -> 1.05f
            else -> 1.0f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        )
    )

    Box(
        modifier = Modifier
            .size(48.dp)
            .scale(scale)
            .clip(CircleShape)
            .background(
                if (isSelected) colors.primary.copy(alpha = 0.22f)
                else colors.primary.copy(alpha = 0.12f)
            )
            .border(
                width = 1.5.dp,
                color = if (isSelected) colors.primary else colors.primary.copy(alpha = 0.4f),
                shape = CircleShape
            )
            .semantics { selected = isSelected }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(colors.primary),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.PhotoCamera,
                contentDescription = "Chụp ảnh",
                tint = colors.onPrimary,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun BottomNavItem(
    icon: ImageVector,
    label: String,
    isSelected: Boolean,
    showLabel: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LokapTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.92f else 1.0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        )
    )

    val itemColor by animateColorAsState(
        targetValue = if (isSelected) colors.primaryText else colors.textSecondary,
        animationSpec = spring(stiffness = Spring.StiffnessLow)
    )

    Column(
        modifier = modifier
            // heightIn thay fillMaxHeight: Row chỉ đặt cao tối thiểu, fillMaxHeight sẽ kéo thanh cao kín màn
            .heightIn(min = LokapBottomNavBarHeight)
            .clip(RoundedCornerShape(12.dp))
            .semantics { selected = isSelected }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = onClick
            )
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = itemColor,
            modifier = Modifier
                .size(22.dp)
                .scale(scale)
        )
        if (showLabel) {
            Text(
                text = label,
                color = itemColor,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Rail điều hướng bên trái (Medium/Expanded, điện thoại ngang): chỉ icon, nút Chụp ở giữa cột. */
@Composable
fun LokapNavRail(
    currentTab: MainTab,
    onTabSelected: (MainTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LokapTheme.colors
    val borderColor = colors.outline.copy(alpha = 0.25f)

    NavigationRail(
        modifier = modifier.drawWithContent {
            drawContent()
            // Viền phải mảnh như viền trên của thanh dưới
            val stroke = 0.8.dp.toPx()
            val x = size.width - stroke / 2
            drawLine(borderColor, Offset(x, 0f), Offset(x, size.height), stroke)
        },
        containerColor = colors.surface,
        // Không dùng safeDrawing: nó gồm cả bàn phím, rail sẽ bị đẩy lên khi gõ
        windowInsets = WindowInsets.systemBars
            .union(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Start + WindowInsetsSides.Vertical)
    ) {
        // Màn thấp (ngang ~320dp): mục 48dp, bỏ khoảng cách để đủ 5 mục không phải cuộn
        val short = LokapTheme.windowClass.isShort
        // Cột giữa rail; vẫn cuộn được nếu chữ/inset làm thiếu chỗ
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(if (short) 0.dp else 4.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            RailItem(MainTab.FEED, currentTab, onTabSelected, compact = short)
            RailItem(MainTab.MAP, currentTab, onTabSelected, compact = short)
            Box(modifier = Modifier.padding(vertical = if (short) 2.dp else 8.dp)) {
                CameraCenterButton(
                    isSelected = currentTab == MainTab.CAMERA,
                    onClick = { onTabSelected(MainTab.CAMERA) }
                )
            }
            RailItem(MainTab.INBOX, currentTab, onTabSelected, compact = short)
            RailItem(MainTab.PROFILE, currentTab, onTabSelected, compact = short)
        }
    }
}

@Composable
private fun RailItem(
    tab: MainTab,
    currentTab: MainTab,
    onTabSelected: (MainTab) -> Unit,
    compact: Boolean = false
) {
    val colors = LokapTheme.colors
    val selected = currentTab == tab
    if (compact) {
        // NavigationRailItem cao cố định 56dp; bản gọn: vùng chạm 48dp, nền tròn khi chọn
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(if (selected) colors.primary.copy(alpha = 0.15f) else Color.Transparent)
                .selectable(
                    selected = selected,
                    role = Role.Tab,
                    onClick = { onTabSelected(tab) }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = tab.icon(selected),
                contentDescription = tab.title,
                tint = if (selected) colors.primaryText else colors.textSecondary,
                modifier = Modifier.size(28.dp)
            )
        }
        return
    }
    NavigationRailItem(
        selected = selected,
        onClick = { onTabSelected(tab) },
        icon = {
            Icon(
                imageVector = tab.icon(selected),
                contentDescription = tab.title,
                modifier = Modifier.size(32.dp)
            )
        },
        label = null,
        alwaysShowLabel = false,
        colors = NavigationRailItemDefaults.colors(
            // Cùng màu với thanh dưới (bản tương phản WCAG AA của Nhật)
            selectedIconColor = colors.primaryText,
            unselectedIconColor = colors.textSecondary,
            indicatorColor = colors.primary.copy(alpha = 0.15f)
        )
    )
}

/** Icon tab: đặc khi đang chọn, viền khi không (giống thanh dưới). */
private fun MainTab.icon(selected: Boolean): ImageVector = when (this) {
    MainTab.FEED -> if (selected) Icons.Filled.Explore else Icons.Outlined.Explore
    MainTab.MAP -> if (selected) Icons.Filled.Map else Icons.Outlined.Map
    MainTab.CAMERA -> Icons.Filled.PhotoCamera
    MainTab.INBOX -> if (selected) Icons.Filled.ChatBubble else Icons.Outlined.ChatBubbleOutline
    MainTab.PROFILE -> if (selected) Icons.Filled.Person else Icons.Outlined.PersonOutline
}

@Preview(
    name = "Thanh tab - 320dp chữ 1.5",
    widthDp = 320,
    heightDp = 120,
    fontScale = 1.5f,
    showBackground = true,
    backgroundColor = 0xFF121214
)
@Composable
private fun LokapBottomNavBarNarrowPreview() {
    LokapTheme {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            LokapBottomNavBar(currentTab = MainTab.FEED, onTabSelected = {})
        }
    }
}

@Preview(name = "Thanh tab - chữ 2.0", heightDp = 120, fontScale = 2f, showBackground = true, backgroundColor = 0xFF121214)
@Composable
private fun LokapBottomNavBarLargeFontPreview() {
    LokapTheme {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            LokapBottomNavBar(currentTab = MainTab.MAP, onTabSelected = {})
        }
    }
}

@Preview(name = "Rail - Tablet", device = Devices.TABLET, showBackground = true, backgroundColor = 0xFF121214)
@Composable
private fun LokapNavRailPreview() {
    LokapTheme {
        Row(modifier = Modifier.fillMaxSize()) {
            LokapNavRail(currentTab = MainTab.INBOX, onTabSelected = {})
        }
    }
}
