package vn.nhom2.lokap.feature.inbox

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import vn.nhom2.lokap.core.common.formatTimeAgo
import vn.nhom2.lokap.core.designsystem.adaptive.ListMaxWidth
import vn.nhom2.lokap.core.designsystem.adaptive.ListPaneWidth
import vn.nhom2.lokap.core.designsystem.adaptive.LocalTabBarSpace
import vn.nhom2.lokap.core.designsystem.adaptive.LokapAdaptivePreviews
import vn.nhom2.lokap.core.designsystem.adaptive.centeredMaxWidth
import vn.nhom2.lokap.core.designsystem.adaptive.isLargeFont
import vn.nhom2.lokap.core.designsystem.component.*
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.core.media.NowPlayingReader
import vn.nhom2.lokap.core.navigation.PaneHandoffEffect
import vn.nhom2.lokap.core.navigation.Route
import vn.nhom2.lokap.core.navigation.TwinShotRoute
import vn.nhom2.lokap.core.navigation.navigateSingleTop
import vn.nhom2.lokap.core.navigation.navigateToTab
import vn.nhom2.lokap.core.navigation.openInPane
import vn.nhom2.lokap.core.navigation.popBackStackSafely
import vn.nhom2.lokap.domain.model.Conversation
import vn.nhom2.lokap.domain.model.User
import vn.nhom2.lokap.feature.chat.ChatRoute
import vn.nhom2.lokap.feature.city.CityReshootInboxEntry
import vn.nhom2.lokap.feature.city.ProvideCityNavigator

private const val PANE_FADE_MS = 200

/**
 * Compact/Medium: một cột, bấm hội thoại mở Chat toàn màn.
 * Expanded: danh sách 360dp + khung Chat là NavHost lồng (bắt đầu ở [Route.PaneEmpty]).
 * Hàng tô sáng và Back cùng đọc một nguồn là back stack lồng; rời Expanded thì Chat được trao ra màn toàn màn.
 */
fun NavGraphBuilder.inboxScreen(navController: NavController) {
    composable<Route.Inbox> {
        val wc = LokapTheme.windowClass
        val paneNav = rememberNavController()
        val paneEntry by paneNav.currentBackStackEntryAsState()
        val selectedId = if (wc.isExpanded) {
            paneEntry
                ?.takeIf { entry -> entry.destination.hasRoute<Route.Chat>() }
                ?.toRoute<Route.Chat>()
                ?.conversationId
        } else {
            null
        }
        PaneHandoffEffect(expanded = wc.isExpanded, paneNav = paneNav, selectedKey = selectedId) { id ->
            navController.navigateSingleTop(Route.Chat(conversationId = id))
        }

        Row(modifier = Modifier.fillMaxSize()) {
            // InboxRoute luôn là con đầu của Row: đổi lớp cửa sổ không dựng lại danh sách
            Box(
                modifier = if (wc.isExpanded) {
                    // Cột trái không chạm mép phải cửa sổ: bỏ inset bên phải (thanh điều hướng khi máy ngang)
                    Modifier
                        .width(ListPaneWidth)
                        .fillMaxHeight()
                        .consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.End))
                } else {
                    Modifier.weight(1f).fillMaxHeight()
                }
            ) {
                // Dòng "Nhờ chụp tiếp" (Đợt 4c) mở màn Thành phố qua CompositionLocal
                ProvideCityNavigator(navController) { InboxRoute(
                    onNavigateToChat = { conversationId ->
                        if (wc.isExpanded) {
                            // Bấm lại hội thoại đang mở: giữ nguyên, không dựng lại Chat
                            if (conversationId != selectedId) {
                                paneNav.openInPane(Route.Chat(conversationId = conversationId))
                            }
                        } else {
                            navController.navigateSingleTop(Route.Chat(conversationId = conversationId))
                        }
                    },
                    onNavigateBack = {
                        navController.popBackStackSafely()
                    },
                    onNavigateToTab = { tab ->
                        when (tab) {
                            MainTab.FEED -> navController.navigateToTab(Route.Feed)
                            MainTab.MAP -> navController.navigateToTab(Route.Map)
                            MainTab.CAMERA -> navController.navigateToTab(Route.Camera)
                            MainTab.INBOX -> Unit
                            MainTab.PROFILE -> navController.navigateToTab(Route.Profile())
                        }
                    },
                    selectedConversationId = selectedId,
                    onNavigateToTwinShot = { navController.navigateSingleTop(TwinShotRoute) }
                ) }
            }

            if (wc.isExpanded) {
                VerticalDivider(color = LokapTheme.colors.outline)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        // Khung Chat không chạm mép trái cửa sổ: bỏ inset bên trái (tai thỏ khi máy ngang)
                        .consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))
                ) {
                    NavHost(
                        navController = paneNav,
                        startDestination = Route.PaneEmpty,
                        modifier = Modifier.fillMaxSize(),
                        enterTransition = { fadeIn(tween(PANE_FADE_MS)) },
                        exitTransition = { fadeOut(tween(PANE_FADE_MS)) },
                        // Như NavHost ngoài: vuốt back không thu nhỏ khung, thả tay là về khung trống
                        predictivePopEnterTransition = { EnterTransition.None },
                        predictivePopExitTransition = { ExitTransition.None }
                    ) {
                        composable<Route.PaneEmpty> {
                            ChatPaneEmpty()
                        }
                        composable<Route.Chat> {
                            ChatRoute(
                                showBackButton = false,
                                onNavigateBack = { paneNav.popBackStack() },
                                onNavigateToCamera = { navController.navigateSingleTop(it) },
                                onNavigateToPostDetail = { postId ->
                                    navController.navigateSingleTop(Route.PostDetail(id = postId))
                                },
                                onNavigateToProfile = { userId ->
                                    navController.navigateSingleTop(Route.Profile(userId = userId))
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Khung Chat khi chưa chọn hội thoại (Expanded). */
@Composable
private fun ChatPaneEmpty() {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
            .padding(spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(spacing.md, Alignment.CenterVertically)
    ) {
        Box(
            modifier = Modifier
                .size(88.dp)
                .clip(CircleShape)
                .background(colors.surfaceHigh)
                .border(1.dp, colors.outline, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.Chat,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(44.dp)
            )
        }
        Text(
            text = "Chọn cuộc trò chuyện",
            style = MaterialTheme.typography.titleMedium,
            color = colors.textSecondary,
            textAlign = TextAlign.Center
        )
    }
}

/** [selectedConversationId]: hội thoại đang mở ở khung phải (Expanded), hàng đó được tô sáng. */
@Composable
fun InboxRoute(
    onNavigateToChat: (String) -> Unit,
    onNavigateBack: () -> Unit,
    onNavigateToTab: (MainTab) -> Unit = {},
    selectedConversationId: String? = null,
    onNavigateToTwinShot: () -> Unit = {},
    viewModel: InboxViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    // Effect sống suốt màn: luôn gọi callback mới nhất (đổi lớp cửa sổ, đổi hội thoại đang chọn)
    val currentOnNavigateToChat by rememberUpdatedState(onNavigateToChat)
    val currentOnNavigateBack by rememberUpdatedState(onNavigateBack)

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is InboxEffect.NavigateToChat -> currentOnNavigateToChat(effect.conversationId)
                InboxEffect.NavigateBack -> currentOnNavigateBack()
            }
        }
    }

    InboxScreen(
        uiState = uiState,
        onAction = viewModel::onAction,
        onNavigateToTab = onNavigateToTab,
        selectedConversationId = selectedConversationId,
        onNavigateToTwinShot = onNavigateToTwinShot
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen(
    uiState: InboxUiState,
    onAction: (InboxAction) -> Unit,
    modifier: Modifier = Modifier,
    onNavigateToTab: (MainTab) -> Unit = {},
    selectedConversationId: String? = null,
    onNavigateToTwinShot: () -> Unit = {}
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    val windowClass = LokapTheme.windowClass
    var searchQuery by rememberSaveable { mutableStateOf("") }

    val filteredItems = remember(uiState.items, searchQuery) {
        if (searchQuery.isBlank()) {
            uiState.items
        } else {
            uiState.items.filter { item ->
                item.conversation.friend.displayName.contains(searchQuery, ignoreCase = true) ||
                    item.displayPreview.contains(searchQuery, ignoreCase = true)
            }
        }
    }

    val totalUnread = remember(uiState.items) {
        uiState.items.sumOf { it.conversation.unreadCount }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            // Thanh hệ thống + tai thỏ (máy ngang); bàn phím để nguyên như cũ
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
            // Medium: một cột ≤ 640dp căn giữa; khung 360dp ở Expanded thì không ảnh hưởng
            .centeredMaxWidth(ListMaxWidth)
    ) {
        InboxTopBar(
            totalUnreadCount = totalUnread,
            onBackClick = { onAction(InboxAction.NavigateBack) },
            onNewMessageClick = { onAction(InboxAction.OpenNewMessageSheet) },
            onTwinShotClick = onNavigateToTwinShot
        )

        if (uiState.isOffline) {
            OfflineBanner(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.md, vertical = spacing.xs)
            )
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = {
                Text(
                    text = "Tìm kiếm cuộc trò chuyện...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textTertiary
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(20.dp)
                )
            },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Xoá",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            },
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = colors.surfaceHigh,
                unfocusedContainerColor = colors.surfaceHigh,
                focusedBorderColor = colors.primary.copy(alpha = 0.5f),
                unfocusedBorderColor = Color.Transparent,
                focusedTextColor = colors.textPrimary,
                unfocusedTextColor = colors.textPrimary
            ),
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.lg, vertical = spacing.xs)
        )

        // Màn thấp (điện thoại ngang): bỏ hàng story để danh sách còn chỗ
        var previewNoteFriend by remember { mutableStateOf<User?>(null) }
        if (uiState.friends.isNotEmpty() && searchQuery.isBlank() && !windowClass.isShort) {
            ActiveFriendsStoriesBar(
                friends = uiState.friends,
                onSelectFriend = { friend ->
                    if (friend.note?.isActive() == true) {
                        previewNoteFriend = friend
                    } else {
                        onAction(InboxAction.SelectFriendToChat(friend))
                    }
                },
                onCameraClick = {
                    onNavigateToTab(MainTab.CAMERA)
                }
            )
        }
        val activePreviewFriend = previewNoteFriend
        val activePreviewNote = activePreviewFriend?.note?.takeIf { it.isActive() }
        if (activePreviewFriend != null && activePreviewNote != null) {
            val context = LocalContext.current
            AlertDialog(
                onDismissRequest = { previewNoteFriend = null },
                containerColor = colors.surface,
                titleContentColor = colors.textPrimary,
                textContentColor = colors.textSecondary,
                shape = RoundedCornerShape(20.dp),
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AvatarRing(
                            avatarUrl = activePreviewFriend.avatarUrl,
                            displayName = activePreviewFriend.displayName,
                            size = 38.dp
                        )
                        Column {
                            Text(
                                text = activePreviewFriend.displayName,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = colors.textPrimary
                            )
                            Text(
                                text = "@${activePreviewFriend.username}",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary
                            )
                        }
                    }
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (activePreviewNote.text.isNotBlank()) {
                            Text(
                                text = activePreviewNote.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textPrimary
                            )
                        }
                        if (activePreviewNote.hasMusic) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = colors.primarySoft.copy(alpha = 0.6f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        NowPlayingReader.openTrack(
                                            context = context,
                                            title = activePreviewNote.trackTitle.orEmpty(),
                                            artist = activePreviewNote.trackArtist,
                                            appName = activePreviewNote.musicApp
                                        )
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MusicNote,
                                        contentDescription = null,
                                        tint = colors.onPrimarySoft,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = activePreviewNote.trackTitle.orEmpty(),
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                            color = colors.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val sub = listOfNotNull(
                                            activePreviewNote.trackArtist?.takeIf { it.isNotBlank() },
                                            activePreviewNote.musicApp?.takeIf { it.isNotBlank() }
                                        ).joinToString(" · ")
                                        if (sub.isNotBlank()) {
                                            Text(
                                                text = sub,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = colors.textSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = "Nghe nhạc",
                                        tint = colors.primaryText,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        }
                    }
                },
                dismissButton = {
                    if (activePreviewNote.hasMusic) {
                        TextButton(
                            onClick = {
                                NowPlayingReader.openTrack(
                                    context = context,
                                    title = activePreviewNote.trackTitle.orEmpty(),
                                    artist = activePreviewNote.trackArtist,
                                    appName = activePreviewNote.musicApp
                                )
                            }
                        ) {
                            Text("Nghe nhạc", color = colors.primaryText, fontWeight = FontWeight.Bold)
                        }
                    } else {
                        TextButton(onClick = { previewNoteFriend = null }) {
                            Text("Đóng", color = colors.textSecondary)
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val target = activePreviewFriend
                            previewNoteFriend = null
                            onAction(InboxAction.SelectFriendToChat(target))
                        }
                    ) {
                        Text("Nhắn tin", color = colors.primaryText, fontWeight = FontWeight.Bold)
                    }
                }
            )
        }

        // Đợt 4c: lời nhờ chụp tiếp (feature/city); không có lời nhờ nào thì không hiện
        if (searchQuery.isBlank()) {
            CityReshootInboxEntry(Modifier.padding(horizontal = spacing.lg, vertical = spacing.xs))
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when {
                uiState.isLoading -> {
                    InboxLoadingList()
                }

                uiState.errorMessage != null -> {
                    ErrorState(
                        message = uiState.errorMessage,
                        onRetry = { onAction(InboxAction.Retry) },
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(spacing.lg)
                    )
                }

                uiState.items.isEmpty() -> {
                    EmptyState(
                        title = "Chưa có tin nhắn nào",
                        actionLabel = "Soạn tin mới",
                        onActionClick = { onAction(InboxAction.OpenNewMessageSheet) },
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(spacing.lg)
                    )
                }

                filteredItems.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(spacing.lg),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Không tìm thấy cuộc trò chuyện nào phù hợp",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textSecondary
                        )
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            horizontal = spacing.lg,
                            vertical = spacing.sm
                        ),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(
                            items = filteredItems,
                            key = { it.conversation.id }
                        ) { item ->
                            SwipeableConversationRow(
                                item = item,
                                now = uiState.now,
                                isSelected = item.conversation.id == selectedConversationId,
                                onClick = {
                                    onAction(InboxAction.OpenConversation(item.conversation.id))
                                },
                                onMarkRead = {
                                    item.conversation.lastIncomingAt?.let { onAction(InboxAction.MarkAsRead(item.conversation.id, it)) }
                                }
                            )
                        }
                    }
                }
            }
        }

        // Chỗ cho thanh tab dưới (0 khi có rail); thanh hệ thống đã được đệm ở trên
        Spacer(modifier = Modifier.height(LocalTabBarSpace.current))
    }

    if (uiState.isNewMessageSheetOpen) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { onAction(InboxAction.DismissNewMessageSheet) },
            sheetState = sheetState,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            containerColor = colors.surface,
            contentColor = colors.textPrimary
        ) {
            NewMessageFriendPickerSheet(
                friends = uiState.friends,
                onSelectFriend = { friend ->
                    onAction(InboxAction.SelectFriendToChat(friend))
                }
            )
        }
    }
}

@Composable
private fun InboxTopBar(
    totalUnreadCount: Int,
    onBackClick: () -> Unit,
    onNewMessageClick: () -> Unit,
    onTwinShotClick: () -> Unit = {}
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.lg, vertical = spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        // weight(1f): chữ lớn thì tiêu đề co lại, nút Soạn tin không bị đẩy khỏi màn
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Hộp thư",
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 20.sp
                ),
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )

            if (totalUnreadCount > 0) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.primary.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.35f))
                ) {
                    Text(
                        text = "$totalUnreadCount mới",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = colors.primaryText,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(spacing.sm))

        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .clickable(onClickLabel = "Mở TwinShot", role = Role.Button, onClick = onTwinShotClick),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = CircleShape,
                color = colors.primarySoft,
                modifier = Modifier.size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Group,
                        contentDescription = "Mở TwinShot",
                        tint = colors.onPrimarySoft,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(4.dp))

        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .clickable(onClickLabel = "Soạn tin mới", onClick = onNewMessageClick),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = CircleShape,
                color = colors.primary,
                shadowElevation = 2.dp,
                modifier = Modifier.size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "Soạn tin mới",
                        tint = colors.buttonText,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ActiveFriendsStoriesBar(
    friends: List<User>,
    onSelectFriend: (User) -> Unit,
    onCameraClick: () -> Unit
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    // Chữ lớn: chỉ còn vòng ảnh, nhãn ẩn (tên đọc qua contentDescription)
    val showLabels = !isLargeFont()
    val sortedFriends = remember(friends) {
        friends.sortedByDescending { it.note?.isActive() == true }
    }

    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = spacing.xs),
        contentPadding = PaddingValues(horizontal = spacing.lg),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {

        item(key = "quick_camera") {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onCameraClick)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(colors.surfaceHigh)
                        .border(1.5.dp, colors.primary, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.CameraAlt,
                        contentDescription = "Chụp nhanh",
                        tint = colors.primaryText,
                        modifier = Modifier.size(21.dp)
                    )
                }
                if (showLabels) {
                    Text(
                        text = "Chụp ảnh",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 72.dp)
                    )
                }
            }
        }

        items(items = sortedFriends, key = { it.id }) { friend ->
            val activeNote = remember(friend.note) { friend.note?.takeIf { it.isActive() } }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.Bottom),
                modifier = Modifier
                    .then(if (showLabels) Modifier.widthIn(min = 60.dp, max = 82.dp) else Modifier)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onSelectFriend(friend) }
                    .then(
                        if (showLabels) Modifier
                        else Modifier.semantics { contentDescription = friend.displayName }
                    )
            ) {
                if (activeNote != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = colors.surfaceHigh,
                        border = BorderStroke(
                            width = 0.7.dp,
                            color = if (activeNote.hasMusic) colors.primary.copy(alpha = 0.45f) else colors.outline.copy(alpha = 0.3f)
                        ),
                        shadowElevation = 1.dp,
                        modifier = Modifier.widthIn(max = 82.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            if (activeNote.hasMusic) {
                                Icon(
                                    imageVector = Icons.Rounded.MusicNote,
                                    contentDescription = null,
                                    tint = colors.primaryText,
                                    modifier = Modifier.size(11.dp)
                                )
                            }
                            Text(
                                text = activeNote.trackTitle?.takeIf { it.isNotBlank() } ?: activeNote.text,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    fontWeight = if (activeNote.hasMusic) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                AvatarRing(
                    avatarUrl = friend.avatarUrl,
                    displayName = friend.displayName,
                    size = 52.dp,
                    hasNewPost = activeNote != null
                )
                if (showLabels) {
                    Text(
                        text = friend.displayName.split(" ").lastOrNull() ?: friend.displayName,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 72.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeableConversationRow(
    item: InboxConversationItem,
    now: java.time.Instant,
    isSelected: Boolean,
    onClick: () -> Unit,
    onMarkRead: () -> Unit
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing

    val dismissState = rememberSwipeToDismissBoxState(
        positionalThreshold = { it * 0.5f }
    )

    LaunchedEffect(dismissState.targetValue) {
        if (dismissState.targetValue == SwipeToDismissBoxValue.EndToStart) {
            onMarkRead()
            dismissState.snapTo(SwipeToDismissBoxValue.Settled)
        }
    }

    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        enableDismissFromEndToStart = true,
        backgroundContent = {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.surfaceHigh)
                    .padding(horizontal = spacing.md),
                contentAlignment = Alignment.CenterEnd
            ) {
                TextButton(onClick = onMarkRead) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(spacing.xs))
                    Text(
                        text = "Đã đọc",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.primary
                    )
                }
            }
        }
    ) {
        ConversationRowContent(
            item = item,
            now = now,
            isSelected = isSelected,
            onClick = onClick
        )
    }
}

@Composable
private fun ConversationRowContent(
    item: InboxConversationItem,
    now: java.time.Instant,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val colors = LokapTheme.colors
    val conv = item.conversation
    val isUnread = conv.unreadCount > 0

    // Hàng đang mở ở khung phải (Expanded): nền surfaceHigh + viền hồng đậm, khác hàng chưa đọc
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (isUnread || isSelected) colors.surfaceHigh else colors.surface,
        border = BorderStroke(
            width = if (isSelected) 2.dp else 1.dp,
            color = when {
                isSelected -> colors.primary
                isUnread -> colors.primary.copy(alpha = 0.35f)
                else -> colors.outline.copy(alpha = 0.2f)
            }
        ),
        shadowElevation = if (isUnread) 2.dp else 0.5.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .semantics { selected = isSelected }
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box {
                AvatarRing(
                    avatarUrl = conv.friend.avatarUrl,
                    displayName = conv.friend.displayName,
                    size = 50.dp,
                    hasNewPost = item.hasNewPostFromFriend
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = conv.friend.displayName,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = if (isUnread) FontWeight.ExtraBold else FontWeight.SemiBold,
                            fontSize = 14.5.sp
                        ),
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    Text(
                        text = formatTimeAgo(conv.lastMessageAt, now),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isUnread) colors.primaryText else colors.textTertiary
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = item.displayPreview,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = if (isUnread) FontWeight.SemiBold else FontWeight.Normal,
                            fontSize = 12.5.sp
                        ),
                        color = if (isUnread) colors.textPrimary else colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    if (conv.unreadCount > 0) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = CircleShape,
                            color = colors.primary
                        ) {
                            Text(
                                text = conv.unreadCount.toString(),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = colors.buttonText,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NewMessageFriendPickerSheet(
    friends: List<User>,
    onSelectFriend: (User) -> Unit
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    var query by rememberSaveable { mutableStateOf("") }

    val filtered = remember(friends, query) {
        if (query.isBlank()) friends
        else friends.filter {
            it.displayName.contains(query, ignoreCase = true) ||
                it.username.contains(query, ignoreCase = true)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.lg, vertical = spacing.sm)
    ) {
        Text(
            text = "Trò chuyện mới",
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
            color = colors.textPrimary,
            modifier = Modifier.padding(vertical = spacing.xs)
        )

        Spacer(modifier = Modifier.height(spacing.sm))

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Tìm tên bạn bè...", color = colors.textTertiary) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(22.dp)
                )
            },
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = colors.surfaceHigh,
                unfocusedContainerColor = colors.surfaceHigh,
                focusedBorderColor = colors.primary.copy(alpha = 0.5f),
                unfocusedBorderColor = Color.Transparent,
                focusedTextColor = colors.textPrimary,
                unfocusedTextColor = colors.textPrimary
            ),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(spacing.md))

        if (filtered.isEmpty()) {
            EmptyState(
                title = if (query.isBlank()) "Chưa có bạn" else "Không tìm thấy",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = spacing.lg)
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = spacing.xl),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(
                    items = filtered,
                    key = { it.id }
                ) { friend ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = colors.surfaceHigh.copy(alpha = 0.5f),
                        border = BorderStroke(1.dp, colors.outline.copy(alpha = 0.15f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onSelectFriend(friend) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AvatarRing(
                                avatarUrl = friend.avatarUrl,
                                displayName = friend.displayName,
                                size = 44.dp
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = friend.displayName,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = friend.username,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            // Nhắn tin: chỉ icon, vùng chạm 48dp
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(colors.primary.copy(alpha = 0.12f))
                                    .clickable(role = Role.Button) { onSelectFriend(friend) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Send,
                                    contentDescription = "Nhắn tin",
                                    tint = colors.primary,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InboxLoadingList() {
    val spacing = LokapTheme.spacing
    val shapes = LokapTheme.shapes

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = spacing.lg, vertical = spacing.sm),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        repeat(6) {
            ShimmerBox(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(72.dp),
                shape = shapes.card
            )
        }
    }
}

// ---------- Preview cỡ màn khó (320dp, chữ lớn, ngang, tablet) ----------

@LokapAdaptivePreviews
@Composable
private fun InboxScreenAdaptivePreview() {
    val now = java.time.Instant.parse("2026-11-20T08:00:00Z")
    val an = User(id = "u1", username = "an.nguyen", displayName = "Nguyễn Văn An", avatarUrl = null)
    val binh = User(id = "u2", username = "binh.tran", displayName = "Trần Thị Bình", avatarUrl = null)
    LokapTheme {
        InboxScreen(
            uiState = InboxUiState(
                items = listOf(
                    InboxConversationItem(
                        conversation = Conversation(
                            id = "c1",
                            friend = an,
                            lastMessagePreview = "Tối nay đi ăn không?",
                            lastMessageAt = now.minusSeconds(5 * 60),
                            unreadCount = 2
                        ),
                        displayPreview = "Tối nay đi ăn không?",
                        hasNewPostFromFriend = true
                    ),
                    InboxConversationItem(
                        conversation = Conversation(
                            id = "c2",
                            friend = binh,
                            lastMessagePreview = "Ảnh Hội An đẹp quá!",
                            lastMessageAt = now.minusSeconds(2 * 60 * 60),
                            unreadCount = 0
                        ),
                        displayPreview = "Ảnh Hội An đẹp quá!"
                    )
                ),
                friends = listOf(an, binh),
                now = now
            ),
            onAction = {},
            selectedConversationId = "c2"
        )
    }
}
