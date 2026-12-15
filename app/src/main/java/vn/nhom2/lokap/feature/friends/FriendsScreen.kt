package vn.nhom2.lokap.feature.friends

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.HowToReg
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import vn.nhom2.lokap.core.designsystem.adaptive.ListMaxWidth
import vn.nhom2.lokap.core.designsystem.adaptive.LokapAdaptivePreviews
import vn.nhom2.lokap.core.designsystem.adaptive.centeredMaxWidth
import vn.nhom2.lokap.core.designsystem.component.*
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.core.navigation.Route
import vn.nhom2.lokap.core.navigation.navigateSingleTop
import vn.nhom2.lokap.core.navigation.popBackStackSafely
import vn.nhom2.lokap.domain.model.*
fun NavGraphBuilder.friendsScreen(navController: NavController) {
    composable<Route.Friends> {
        FriendsRoute(
            onNavigateBack = { navController.popBackStackSafely() },
            onNavigateToAddFriend = { navController.navigateSingleTop(Route.AddFriend()) },
            onNavigateToProfile = { userId ->
                navController.navigateSingleTop(Route.Profile(userId = userId))
            }
        )
    }
}

@Composable
fun FriendsRoute(
    onNavigateBack: () -> Unit,
    onNavigateToAddFriend: () -> Unit,
    onNavigateToProfile: (String) -> Unit,
    viewModel: FriendsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                FriendsEffect.NavigateBack -> onNavigateBack()
                FriendsEffect.NavigateToAddFriend -> onNavigateToAddFriend()
                is FriendsEffect.NavigateToProfile -> onNavigateToProfile(effect.userId)
                is FriendsEffect.ShowMessage -> snackbarHostState.showSnackbar(effect.message)
            }
        }
    }

    FriendsScreen(
        uiState = uiState,
        onAction = viewModel::onAction,
        snackbarHostState = snackbarHostState
    )
}

@Composable
fun FriendsScreen(
    uiState: FriendsUiState,
    onAction: (FriendsAction) -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() }
) {
    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(LokapTheme.colors.background)
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)),
        containerColor = LokapTheme.colors.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            FriendsTopBar(
                friendCount = uiState.friendCount,
                maxFriends = uiState.maxFriends,
                onBackClick = { onAction(FriendsAction.NavigateBack) },
                onAddFriendClick = { onAction(FriendsAction.OpenAddFriend) }
            )
        }
    ) { innerPadding ->
        // Ô tìm, cảnh báo và danh sách cùng ≤ 640dp, căn giữa
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .centeredMaxWidth(ListMaxWidth)
        ) {
            if (uiState.isOffline) {
                OfflineBanner(modifier = Modifier.fillMaxWidth())
            }

            FriendsSearchBar(
                query = uiState.searchQuery,
                onQueryChange = { onAction(FriendsAction.ChangeSearchQuery(it)) },
                onClear = { onAction(FriendsAction.ClearSearch) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = LokapTheme.spacing.md,
                        vertical = LokapTheme.spacing.xs
                    )
            )

            if (uiState.isFriendLimitReached) {
                FriendLimitWarningBanner(
                    maxFriends = uiState.maxFriends,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = LokapTheme.spacing.md,
                            vertical = LokapTheme.spacing.xs
                        )
                )
            }

            when {
                uiState.isLoading -> {
                    FriendsLoadingList(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = LokapTheme.spacing.md)
                    )
                }

                uiState.errorMessage != null -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        ErrorState(
                            message = uiState.errorMessage,
                            onRetry = { onAction(FriendsAction.Retry) },
                            modifier = Modifier.padding(LokapTheme.spacing.lg)
                        )
                    }
                }

                uiState.isSearching && uiState.searchError != null -> {
                    // Tìm lỗi: không giữ người của lần tìm trước, báo lỗi kèm Thử lại
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        ErrorState(
                            message = uiState.searchError,
                            onRetry = { onAction(FriendsAction.RetrySearch) },
                            modifier = Modifier.padding(LokapTheme.spacing.lg)
                        )
                    }
                }

                uiState.isSearching && uiState.isSearchLoading && uiState.searchResults.isEmpty() -> {
                    FriendsLoadingList(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = LokapTheme.spacing.md)
                    )
                }

                uiState.isSearching -> {
                    if (uiState.searchResults.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            EmptyState(
                                title = "Không tìm thấy",
                                actionLabel = "Xoá tìm kiếm",
                                onActionClick = { onAction(FriendsAction.ClearSearch) },
                                modifier = Modifier.padding(LokapTheme.spacing.lg)
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                horizontal = LokapTheme.spacing.md,
                                vertical = LokapTheme.spacing.sm
                            ),
                            verticalArrangement = Arrangement.spacedBy(LokapTheme.spacing.sm)
                        ) {
                            item {
                                SectionHeaderRow(
                                    title = "Kết quả tìm kiếm",
                                    badgeCount = uiState.searchResults.size
                                )
                            }
                            items(
                                items = uiState.searchResults,
                                key = { "search_${it.user.id}" }
                            ) { item ->
                                SearchResultUserRow(
                                    item = item,
                                    isWorking = item.user.id in uiState.workingUserIds,
                                    isFriendLimitReached = uiState.isFriendLimitReached,
                                    onAction = onAction
                                )
                            }
                        }
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = LokapTheme.spacing.md,
                            end = LokapTheme.spacing.md,
                            top = LokapTheme.spacing.sm,
                            bottom = LokapTheme.spacing.xxl
                        ),
                        verticalArrangement = Arrangement.spacedBy(LokapTheme.spacing.sm)
                    ) {
                        if (uiState.incomingRequests.isNotEmpty()) {
                            item(key = "header_incoming") {
                                SectionHeaderRow(
                                    title = "Lời mời kết bạn",
                                    badgeCount = uiState.incomingRequests.size
                                )
                            }
                            items(
                                items = uiState.incomingRequests,
                                key = { "incoming_${it.id}" }
                            ) { user ->
                                IncomingRequestRow(
                                    user = user,
                                    isWorking = user.id in uiState.workingUserIds,
                                    isFriendLimitReached = uiState.isFriendLimitReached,
                                    onOpenProfile = { onAction(FriendsAction.OpenProfile(user.id)) },
                                    onAccept = { onAction(FriendsAction.AcceptRequest(user.id)) },
                                    onDecline = { onAction(FriendsAction.DeclineRequest(user.id)) }
                                )
                            }
                            item(key = "spacer_incoming") {
                                Spacer(modifier = Modifier.height(LokapTheme.spacing.xs))
                            }
                        }

                        if (uiState.sentRequests.isNotEmpty()) {
                            item(key = "header_sent") {
                                SectionHeaderRow(
                                    title = "Đã gửi",
                                    badgeCount = uiState.sentRequests.size
                                )
                            }
                            items(
                                items = uiState.sentRequests,
                                key = { "sent_${it.id}" }
                            ) { user ->
                                SentRequestRow(
                                    user = user,
                                    isWorking = user.id in uiState.workingUserIds,
                                    onOpenProfile = { onAction(FriendsAction.OpenProfile(user.id)) },
                                    onCancel = { onAction(FriendsAction.CancelSentRequest(user.id)) }
                                )
                            }
                            item(key = "spacer_sent") {
                                Spacer(modifier = Modifier.height(LokapTheme.spacing.xs))
                            }
                        }

                        item(key = "header_friends") {
                            SectionHeaderRow(
                                title = "Bạn bè (${uiState.friends.size})",
                                badgeCount = 0
                            )
                        }

                        if (uiState.friends.isEmpty()) {
                            item(key = "empty_friends") {
                                EmptyState(
                                    title = "Chưa có bạn",
                                    actionLabel = "Thêm bạn",
                                    onActionClick = { onAction(FriendsAction.OpenAddFriend) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = LokapTheme.spacing.xl)
                                )
                            }
                        } else {
                            items(
                                items = uiState.friends,
                                key = { "friend_${it.id}" }
                            ) { friend ->
                                FriendRowItem(
                                    user = friend,
                                    onClick = { onAction(FriendsAction.OpenProfile(friend.id)) },
                                    onRequestUnfriend = { onAction(FriendsAction.RequestUnfriendConfirm(friend)) },
                                    onRequestBlock = { onAction(FriendsAction.RequestBlockConfirm(friend)) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    uiState.pendingConfirmation?.let { pending ->
        FriendConfirmationDialog(
            pending = pending,
            onDismiss = { onAction(FriendsAction.DismissConfirmDialog) },
            onConfirm = { onAction(FriendsAction.ConfirmPendingAction) }
        )
    }
}

@Composable
private fun FriendsTopBar(
    friendCount: Int,
    maxFriends: Int,
    onBackClick: () -> Unit,
    onAddFriendClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = LokapTheme.spacing.sm,
                vertical = LokapTheme.spacing.xs
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBackClick) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Quay lại",
                tint = LokapTheme.colors.textPrimary
            )
        }

        // Một bộ đếm duy nhất (dòng dưới tiêu đề); đủ giới hạn thì đổi màu cảnh báo
        val limitReached = friendCount >= maxFriends
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Hội bạn thân",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = LokapTheme.colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "$friendCount/$maxFriends bạn",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (limitReached) FontWeight.Bold else null,
                color = if (limitReached) LokapTheme.colors.accentYellowStrong else LokapTheme.colors.textSecondary
            )
        }

        IconButton(onClick = onAddFriendClick) {
            Icon(
                imageVector = Icons.Default.PersonAdd,
                contentDescription = "Thêm bạn",
                tint = LokapTheme.colors.primary,
                modifier = Modifier.size(32.dp)
            )
        }
    }
}

@Composable
private fun FriendsSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        shape = LokapTheme.shapes.pill,
        placeholder = {
            Text(
                text = "Tìm bạn bè theo @username...",
                color = LokapTheme.colors.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = LokapTheme.colors.textSecondary
            )
        },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = onClear) {
                    Icon(
                        imageVector = Icons.Default.Clear,
                        contentDescription = "Xoá",
                        tint = LokapTheme.colors.textSecondary
                    )
                }
            }
        },
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = LokapTheme.colors.surface,
            unfocusedContainerColor = LokapTheme.colors.surface,
            focusedBorderColor = LokapTheme.colors.primary,
            unfocusedBorderColor = LokapTheme.colors.outline,
            cursorColor = LokapTheme.colors.primary,
            focusedTextColor = LokapTheme.colors.textPrimary,
            unfocusedTextColor = LokapTheme.colors.textPrimary
        ),
        modifier = modifier
    )
}

@Composable
private fun FriendLimitWarningBanner(
    maxFriends: Int,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(LokapTheme.shapes.card)
            .background(LokapTheme.colors.surfaceHigh)
            .border(
                width = 1.dp,
                color = LokapTheme.colors.accentYellow,
                shape = LokapTheme.shapes.card
            )
            .padding(LokapTheme.spacing.sm)
    ) {
        Text(
            text = "Đã đủ $maxFriends bạn",
            style = MaterialTheme.typography.bodySmall,
            color = LokapTheme.colors.accentYellowStrong
        )
    }
}

@Composable
private fun SectionHeaderRow(
    title: String,
    badgeCount: Int
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = LokapTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = LokapTheme.colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        if (badgeCount > 0) {
            Spacer(modifier = Modifier.width(LokapTheme.spacing.xs))
            BadgeDot(count = badgeCount)
        }
    }
}

@Composable
private fun SearchResultUserRow(
    item: FriendUserItemUi,
    isWorking: Boolean,
    isFriendLimitReached: Boolean,
    onAction: (FriendsAction) -> Unit
) {
    val user = item.user
    // Máy hẹp (< 360dp): cặp ✕ ✓ xuống dòng dưới tên
    val stackDecision = item.status == FriendStatus.REQUEST_RECEIVED && LokapTheme.windowClass.isNarrow
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(LokapTheme.shapes.card)
            .background(LokapTheme.colors.surface)
            .border(1.dp, LokapTheme.colors.outline, LokapTheme.shapes.card)
            .padding(LokapTheme.spacing.sm)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AvatarRing(
                avatarUrl = user.avatarUrl,
                displayName = user.displayName,
                size = 44.dp,
                onClick = { onAction(FriendsAction.OpenProfile(user.id)) }
            )

            Spacer(modifier = Modifier.width(LokapTheme.spacing.sm))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .combinedClickable(
                        onClick = { onAction(FriendsAction.OpenProfile(user.id)) }
                    )
            ) {
                Text(
                    text = user.displayName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = LokapTheme.colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "@${user.username}",
                    style = MaterialTheme.typography.bodySmall,
                    color = LokapTheme.colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!stackDecision) {
                Spacer(modifier = Modifier.width(LokapTheme.spacing.xs))

                // Chỉ nút tròn 48dp để tên đủ chỗ; mô tả đọc màn hình nói rõ hành động
                when (item.status) {
                    FriendStatus.NONE -> LokapCircleIconButton(
                        icon = Icons.Default.PersonAdd,
                        contentDescription = "Kết bạn",
                        enabled = !isFriendLimitReached && !isWorking,
                        containerColor = LokapTheme.colors.primary,
                        contentColor = LokapTheme.colors.onPrimary,
                        onClick = { onAction(FriendsAction.SendRequest(user.id)) }
                    )

                    FriendStatus.REQUEST_SENT -> LokapCircleIconButton(
                        icon = Icons.Default.Schedule,
                        contentDescription = "Huỷ lời mời",
                        enabled = !isWorking,
                        onClick = { onAction(FriendsAction.CancelSentRequest(user.id)) }
                    )

                    FriendStatus.REQUEST_RECEIVED -> RequestDecisionButtons(
                        acceptEnabled = !isFriendLimitReached && !isWorking,
                        declineEnabled = !isWorking,
                        onAccept = { onAction(FriendsAction.AcceptRequest(user.id)) },
                        onDecline = { onAction(FriendsAction.DeclineRequest(user.id)) }
                    )

                    FriendStatus.FRIENDS -> LokapCircleIconButton(
                        icon = Icons.Default.HowToReg,
                        contentDescription = "Bạn bè",
                        onClick = { onAction(FriendsAction.OpenProfile(user.id)) }
                    )

                    FriendStatus.BLOCKED -> LokapCircleIconButton(
                        icon = Icons.Default.Block,
                        contentDescription = "Bỏ chặn",
                        enabled = !isWorking,
                        onClick = { onAction(FriendsAction.UnblockUser(user.id)) }
                    )
                }
            }
        }

        if (stackDecision) {
            Spacer(modifier = Modifier.height(LokapTheme.spacing.sm))
            RequestDecisionButtons(
                acceptEnabled = !isFriendLimitReached && !isWorking,
                declineEnabled = !isWorking,
                onAccept = { onAction(FriendsAction.AcceptRequest(user.id)) },
                onDecline = { onAction(FriendsAction.DeclineRequest(user.id)) },
                modifier = Modifier.align(Alignment.End)
            )
        }
    }
}

/** Cặp nút tròn 48dp: ✕ Từ chối · ✓ Chấp nhận lời mời kết bạn. */
@Composable
private fun RequestDecisionButtons(
    acceptEnabled: Boolean,
    declineEnabled: Boolean,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(LokapTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LokapCircleIconButton(
            icon = Icons.Default.Close,
            contentDescription = "Từ chối",
            enabled = declineEnabled,
            onClick = onDecline
        )
        LokapCircleIconButton(
            icon = Icons.Default.Check,
            contentDescription = "Chấp nhận",
            enabled = acceptEnabled,
            containerColor = LokapTheme.colors.primary,
            contentColor = LokapTheme.colors.onPrimary,
            onClick = onAccept
        )
    }
}

@Composable
private fun IncomingRequestRow(
    user: User,
    isWorking: Boolean,
    isFriendLimitReached: Boolean,
    onOpenProfile: () -> Unit,
    onAccept: () -> Unit,
    onDecline: () -> Unit
) {
    // Máy hẹp (< 360dp): cặp ✕ ✓ xuống dòng dưới tên
    val stackDecision = LokapTheme.windowClass.isNarrow
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(LokapTheme.shapes.card)
            .background(LokapTheme.colors.surface)
            .border(1.dp, LokapTheme.colors.primarySoft, LokapTheme.shapes.card)
            .padding(LokapTheme.spacing.sm)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AvatarRing(
                avatarUrl = user.avatarUrl,
                displayName = user.displayName,
                size = 44.dp,
                hasNewPost = true,
                onClick = onOpenProfile
            )

            Spacer(modifier = Modifier.width(LokapTheme.spacing.sm))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .combinedClickable(onClick = onOpenProfile)
            ) {
                Text(
                    text = user.displayName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    color = LokapTheme.colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "@${user.username} muốn kết bạn",
                    style = MaterialTheme.typography.bodySmall,
                    color = LokapTheme.colors.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!stackDecision) {
                Spacer(modifier = Modifier.width(LokapTheme.spacing.xs))
                RequestDecisionButtons(
                    acceptEnabled = !isFriendLimitReached && !isWorking,
                    declineEnabled = !isWorking,
                    onAccept = onAccept,
                    onDecline = onDecline
                )
            }
        }

        if (stackDecision) {
            Spacer(modifier = Modifier.height(LokapTheme.spacing.sm))
            RequestDecisionButtons(
                acceptEnabled = !isFriendLimitReached && !isWorking,
                declineEnabled = !isWorking,
                onAccept = onAccept,
                onDecline = onDecline,
                modifier = Modifier.align(Alignment.End)
            )
        }
    }
}

@Composable
private fun SentRequestRow(
    user: User,
    isWorking: Boolean,
    onOpenProfile: () -> Unit,
    onCancel: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(LokapTheme.shapes.card)
            .background(LokapTheme.colors.surface)
            .border(1.dp, LokapTheme.colors.outline, LokapTheme.shapes.card)
            .padding(LokapTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AvatarRing(
            avatarUrl = user.avatarUrl,
            displayName = user.displayName,
            size = 44.dp,
            onClick = onOpenProfile
        )

        Spacer(modifier = Modifier.width(LokapTheme.spacing.sm))

        Column(
            modifier = Modifier
                .weight(1f)
                .combinedClickable(onClick = onOpenProfile)
        ) {
            Text(
                text = user.displayName,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = LokapTheme.colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "@${user.username} · Đang chờ phản hồi",
                style = MaterialTheme.typography.bodySmall,
                color = LokapTheme.colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.width(LokapTheme.spacing.xs))

        LokapCircleIconButton(
            icon = Icons.Default.Schedule,
            contentDescription = "Huỷ lời mời",
            enabled = !isWorking,
            onClick = onCancel
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FriendRowItem(
    user: User,
    onClick: () -> Unit,
    onRequestUnfriend: () -> Unit,
    onRequestBlock: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(LokapTheme.shapes.card)
                .background(LokapTheme.colors.surface)
                .border(1.dp, LokapTheme.colors.outline, LokapTheme.shapes.card)
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = { menuExpanded = true }
                )
                .padding(LokapTheme.spacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AvatarRing(
                avatarUrl = user.avatarUrl,
                displayName = user.displayName,
                size = 44.dp,
                onClick = onClick
            )

            Spacer(modifier = Modifier.width(LokapTheme.spacing.sm))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = user.displayName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = LokapTheme.colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "@${user.username} · Giữ lâu để tuỳ chọn",
                    style = MaterialTheme.typography.bodySmall,
                    color = LokapTheme.colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(onClick = { menuExpanded = true }) {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = "Tuỳ chọn bạn bè",
                    tint = LokapTheme.colors.textSecondary
                )
            }
        }

        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
            modifier = Modifier.background(LokapTheme.colors.surfaceHigh)
        ) {
            DropdownMenuItem(
                text = {
                    Text(
                        text = "Huỷ kết bạn",
                        color = LokapTheme.colors.textPrimary
                    )
                },
                onClick = {
                    menuExpanded = false
                    onRequestUnfriend()
                }
            )
            DropdownMenuItem(
                text = {
                    Text(
                        text = "Chặn người này",
                        color = LokapTheme.colors.error
                    )
                },
                onClick = {
                    menuExpanded = false
                    onRequestBlock()
                }
            )
        }
    }
}

@Composable
private fun FriendConfirmationDialog(
    pending: PendingFriendConfirmation,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val isBlock = pending.actionType == FriendConfirmActionType.BLOCK
    val title = if (isBlock) {
        "Chặn ${pending.user.displayName}?"
    } else {
        "Huỷ kết bạn với ${pending.user.displayName}?"
    }
    val description = if (isBlock) {
        "Hai bạn sẽ bị hủy kết bạn, không thể nhắn tin và không thấy bài của nhau trên bảng tin Bạn bè hoặc Khám phá. Bỏ chặn sẽ không tự kết bạn lại."
    } else {
        "Hai bạn sẽ không thể nhắn tin và không còn thấy ảnh của nhau trong bảng tin Bạn bè. Bài đã công khai vẫn có thể xuất hiện ở Khám phá."
    }
    val confirmLabel = if (isBlock) "Chặn ngay" else "Huỷ kết bạn"

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = LokapTheme.colors.surface,
        titleContentColor = LokapTheme.colors.textPrimary,
        textContentColor = LokapTheme.colors.textSecondary,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = "Giữ lại",
                    color = LokapTheme.colors.textSecondary
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = confirmLabel,
                    color = LokapTheme.colors.error,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    )
}

@Composable
private fun FriendsLoadingList(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(LokapTheme.spacing.sm)
    ) {
        Spacer(modifier = Modifier.height(LokapTheme.spacing.xs))
        repeat(6) {
            ShimmerBox(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(68.dp),
                shape = LokapTheme.shapes.card
            )
        }
    }
}





@Preview(name = "Friends - Không tìm thấy username", showBackground = true)
@Composable
private fun FriendsEmptySearchPreview() {
    LokapTheme {
        FriendsScreen(
            uiState = FriendsUiState(
                isLoading = false,
                searchQuery = "khong_ton_tai_99",
                debouncedQuery = "khong_ton_tai_99",
                searchResults = emptyList()
            ),
            onAction = {}
        )
    }
}

@Preview(name = "Friends - Chưa có bạn", showBackground = true)
@Composable
private fun FriendsNoFriendsPreview() {
    LokapTheme {
        FriendsScreen(
            uiState = FriendsUiState(
                isLoading = false,
                incomingRequests = emptyList(),
                sentRequests = emptyList(),
                friends = emptyList()
            ),
            onAction = {}
        )
    }
}

@Preview(name = "Friends - Đang tải & Lỗi", showBackground = true)
@Composable
private fun FriendsErrorPreview() {
    LokapTheme {
        FriendsScreen(
            uiState = FriendsUiState(
                isLoading = false,
                errorMessage = "Mất kết nối tới máy chủ Lokap."
            ),
            onAction = {}
        )
    }
}

private val previewFriendUsers = listOf(
    User(id = "u1", username = "nguyen_van_an_khang", displayName = "Nguyễn Văn An Khang Thịnh", avatarUrl = null),
    User(id = "u2", username = "minhkhoi", displayName = "Minh Khôi", avatarUrl = null),
    User(id = "u3", username = "thuha", displayName = "Thu Hà", avatarUrl = null)
)

@LokapAdaptivePreviews
@Preview(
    name = "Friends - 320dp chữ 2.0",
    widthDp = 320,
    heightDp = 568,
    fontScale = 2f,
    showBackground = true,
    backgroundColor = 0xFF121214
)
@Composable
private fun FriendsRequestsAdaptivePreview() {
    LokapTheme {
        FriendsScreen(
            uiState = FriendsUiState(
                isLoading = false,
                incomingRequests = listOf(previewFriendUsers[0]),
                sentRequests = listOf(previewFriendUsers[1]),
                friends = listOf(previewFriendUsers[2]),
                friendCount = 1
            ),
            onAction = {}
        )
    }
}

@Preview(
    name = "Friends - Kết quả tìm, 320dp chữ 2.0",
    widthDp = 320,
    heightDp = 568,
    fontScale = 2f,
    showBackground = true,
    backgroundColor = 0xFF121214
)
@Composable
private fun FriendsSearchResultsNarrowPreview() {
    LokapTheme {
        FriendsScreen(
            uiState = FriendsUiState(
                isLoading = false,
                searchQuery = "an",
                debouncedQuery = "an",
                searchResults = listOf(
                    FriendUserItemUi(previewFriendUsers[0], FriendStatus.REQUEST_RECEIVED),
                    FriendUserItemUi(previewFriendUsers[1], FriendStatus.NONE),
                    FriendUserItemUi(previewFriendUsers[2], FriendStatus.FRIENDS)
                )
            ),
            onAction = {}
        )
    }
}
