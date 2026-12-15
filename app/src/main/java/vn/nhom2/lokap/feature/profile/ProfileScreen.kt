package vn.nhom2.lokap.feature.profile

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import coil3.compose.AsyncImage
import vn.nhom2.lokap.core.designsystem.adaptive.CardMaxWidth
import vn.nhom2.lokap.core.designsystem.adaptive.LocalTabBarSpace
import vn.nhom2.lokap.core.designsystem.adaptive.LokapAdaptivePreviews
import vn.nhom2.lokap.core.designsystem.adaptive.PhotoGridCells
import vn.nhom2.lokap.core.designsystem.component.*
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.core.designsystem.theme.ThemeManager
import vn.nhom2.lokap.core.designsystem.theme.regionGradient
import vn.nhom2.lokap.core.navigation.Route
import vn.nhom2.lokap.core.navigation.StudioHomeRoute
import vn.nhom2.lokap.core.navigation.TripsRoute
import vn.nhom2.lokap.core.navigation.navigateSingleTop
import vn.nhom2.lokap.core.navigation.navigateToTab
import vn.nhom2.lokap.core.navigation.popBackStackSafely
import vn.nhom2.lokap.domain.model.*
import vn.nhom2.lokap.feature.map.LokapMap
fun NavGraphBuilder.profileScreen(navController: NavController) {
    composable<Route.Profile> {
        ProfileRoute(
            onNavigateBack = { navController.popBackStackSafely() },
            onNavigateToSettings = {
                navController.navigateSingleTop(Route.Settings)
            },
            onNavigateToFriends = { navController.navigateSingleTop(Route.Friends) },
            onNavigateToFootprints = { navController.navigateSingleTop(Route.Footprints) },
            onNavigateToStamps = { navController.navigateSingleTop(Route.Stamps) },
            onNavigateToAddFriend = { navController.navigateSingleTop(Route.AddFriend()) },
            onNavigateToStudio = { navController.navigateSingleTop(StudioHomeRoute) },
            onNavigateToTrips = { navController.navigateSingleTop(TripsRoute) },
            onNavigateToPostDetail = { postId ->
                navController.navigateSingleTop(Route.PostDetail(postId))
            },
            onNavigateToChat = { conversationId ->
                navController.navigateSingleTop(Route.Chat(conversationId))
            },
            onNavigateToRegionAlbum = { provinceCode, userId ->
                navController.navigateSingleTop(Route.RegionAlbum(
                        level = RegionLevel.PROVINCE.name,
                        code = provinceCode,
                        userId = userId
                    ))
            },
            onNavigateToTab = { tab ->
                when (tab) {
                    MainTab.FEED -> navController.navigateToTab(Route.Feed)
                    MainTab.MAP -> navController.navigateToTab(Route.Map)
                    MainTab.CAMERA -> navController.navigateToTab(Route.Camera)
                    MainTab.INBOX -> navController.navigateToTab(Route.Inbox)
                    MainTab.PROFILE -> Unit
                }
            }
        )
    }
}

@Composable
fun ProfileRoute(
    onNavigateBack: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToPostDetail: (String) -> Unit,
    onNavigateToChat: (String) -> Unit,
    onNavigateToRegionAlbum: (String, String?) -> Unit,
    onNavigateToTab: (MainTab) -> Unit = {},
    onNavigateToFriends: () -> Unit = {},
    onNavigateToFootprints: () -> Unit = {},
    onNavigateToStamps: () -> Unit = {},
    onNavigateToAddFriend: () -> Unit = {},
    onNavigateToStudio: () -> Unit = {},
    onNavigateToTrips: () -> Unit = {},
    viewModel: ProfileViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                ProfileEffect.NavigateBack -> onNavigateBack()
                ProfileEffect.NavigateToSettings -> onNavigateToSettings()
                ProfileEffect.NavigateToFriends -> onNavigateToFriends()
                ProfileEffect.NavigateToFootprints -> onNavigateToFootprints()
                ProfileEffect.NavigateToStamps -> onNavigateToStamps()
                ProfileEffect.NavigateToAddFriend -> onNavigateToAddFriend()
                is ProfileEffect.NavigateToPostDetail -> onNavigateToPostDetail(effect.postId)
                is ProfileEffect.NavigateToChat -> onNavigateToChat(effect.conversationId)
                is ProfileEffect.NavigateToRegionAlbum -> onNavigateToRegionAlbum(effect.provinceCode, effect.userId)
                is ProfileEffect.ShowMessage -> snackbarHostState.showSnackbar(effect.message)
            }
        }
    }

    ProfileScreen(
        uiState = uiState,
        onAction = viewModel::onAction,
        onNavigateToTab = onNavigateToTab,
        snackbarHostState = snackbarHostState,
        onNavigateToStudio = onNavigateToStudio,
        onNavigateToTrips = onNavigateToTrips
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    uiState: ProfileUiState,
    onAction: (ProfileAction) -> Unit,
    modifier: Modifier = Modifier,
    onNavigateToTab: (MainTab) -> Unit = {},
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    onNavigateToStudio: () -> Unit = {},
    onNavigateToTrips: () -> Unit = {}
) {
    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(LokapTheme.colors.background)
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)),
        containerColor = LokapTheme.colors.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            // Chừa chỗ thanh tab (0 khi có rail); thanh hệ thống + tai thỏ đã được đệm ở trên
            if (uiState.isMe) {
                Spacer(modifier = Modifier.height(LocalTabBarSpace.current))
            }
        },
        topBar = {
            if (uiState.isLoading || uiState.errorMessage != null || uiState.isUserNotFound || uiState.user == null) {
                ProfileTopBar(
                    username = uiState.user?.username,
                    isMe = uiState.isMe,
                    hasUser = uiState.user != null,
                    isBlocked = uiState.friendStatus == FriendStatus.BLOCKED,
                    onBackClick = { onAction(ProfileAction.NavigateBack) },
                    onSettingsClick = { onAction(ProfileAction.OpenSettings) },
                    onBlockClick = { onAction(ProfileAction.OpenBlockDialog) },
                    onUnblockClick = { onAction(ProfileAction.Unblock) }
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (uiState.isOffline) {
                OfflineBanner(modifier = Modifier.fillMaxWidth())
            }

            when {
                uiState.isLoading -> {
                    ProfileLoadingContent(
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
                            onRetry = { onAction(ProfileAction.Retry) },
                            modifier = Modifier.padding(LokapTheme.spacing.lg)
                        )
                    }
                }

                uiState.isUserNotFound || uiState.user == null -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        EmptyState(
                            title = "Người dùng không tồn tại",
                            actionLabel = "Quay lại",
                            onActionClick = { onAction(ProfileAction.NavigateBack) },
                            modifier = Modifier.padding(LokapTheme.spacing.lg)
                        )
                    }
                }

                else -> {
                    LazyVerticalGrid(
                        columns = PhotoGridCells,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = LokapTheme.spacing.xxl),
                        horizontalArrangement = Arrangement.spacedBy(1.5.dp),
                        verticalArrangement = Arrangement.spacedBy(1.5.dp)
                    ) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Box(
                                modifier = Modifier.fillMaxWidth(),
                                contentAlignment = Alignment.TopCenter
                            ) {
                                ProfileHeaderSection(
                                    uiState = uiState,
                                    onAction = onAction,
                                    onOpenStudio = onNavigateToStudio,
                                    onOpenTrips = onNavigateToTrips,
                                    modifier = Modifier
                                        .widthIn(max = CardMaxWidth)
                                        .fillMaxWidth()
                                )
                            }
                        }

                        item(span = { GridItemSpan(maxLineSpan) }) {
                            // Nền + viền trải hết bề ngang như lưới ảnh; chỉ các tab gói trong CardMaxWidth
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(LokapTheme.colors.surface)
                                    .border(width = 0.5.dp, color = LokapTheme.colors.outline),
                                contentAlignment = Alignment.TopCenter
                            ) {
                                ProfileTabSelector(
                                    selectedTab = uiState.selectedTab,
                                    showFootprints = uiState.showFootprints,
                                    showSaved = uiState.isMe,
                                    onSelectTab = { onAction(ProfileAction.SelectTab(it)) },
                                    modifier = Modifier
                                        .widthIn(max = CardMaxWidth)
                                        .fillMaxWidth()
                                )
                            }
                        }

                        when (uiState.selectedTab) {
                            ProfileTab.PHOTOS -> {
                                if (uiState.visiblePosts.isEmpty()) {
                                    item(span = { GridItemSpan(maxLineSpan) }) {
                                        ProfilePhotoFeedback(uiState.photoStatus, "Chưa có ảnh", onAction)
                                    }
                                } else {
                                    items(
                                        items = uiState.visiblePosts,
                                        key = { it.id }
                                    ) { post ->
                                        ProfilePhotoGridItem(
                                            post = post,
                                            onClick = { onAction(ProfileAction.ClickPost(post.id)) }
                                        )
                                    }
                                }
                            }

                            ProfileTab.FOOTPRINTS -> if (uiState.showFootprints) {
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    ProfileFootprintsSection(
                                        uiState = uiState,
                                        onAction = onAction
                                    )
                                }
                            }

                            ProfileTab.SAVED -> {
                                if (uiState.savedPosts.isEmpty()) {
                                    item(span = { GridItemSpan(maxLineSpan) }) {
                                        EmptyState(
                                            title = "Chưa lưu bài nào",
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(
                                                    horizontal = LokapTheme.spacing.md,
                                                    vertical = LokapTheme.spacing.xxl
                                                )
                                        )
                                    }
                                } else {
                                    items(
                                        items = uiState.savedPosts,
                                        key = { "saved_${it.id}" }
                                    ) { post ->
                                        ProfilePhotoGridItem(
                                            post = post,
                                            onClick = { onAction(ProfileAction.ClickPost(post.id)) }
                                        )
                                    }
                                }
                            }

                            ProfileTab.REPOSTS -> {
                                if (uiState.repostedPosts.isEmpty()) {
                                    item(span = { GridItemSpan(maxLineSpan) }) {
                                        EmptyState(
                                            title = "Chưa có bài đăng lại",
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(
                                                    horizontal = LokapTheme.spacing.md,
                                                    vertical = LokapTheme.spacing.xxl
                                                )
                                        )
                                    }
                                } else {
                                    items(
                                        items = uiState.repostedPosts,
                                        key = { "repost_${it.id}" }
                                    ) { post ->
                                        ProfilePhotoGridItem(
                                            post = post,
                                            onClick = { onAction(ProfileAction.ClickPost(post.id)) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (uiState.isBlockDialogOpen) {
        BlockUserDialog(
            displayName = uiState.user?.displayName.orEmpty(),
            onConfirm = { onAction(ProfileAction.ConfirmBlock) },
            onDismiss = { onAction(ProfileAction.DismissBlockDialog) }
        )
    }

    if (uiState.isEditSheetOpen) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { onAction(ProfileAction.DismissEditProfileSheet) },
            sheetState = sheetState,
            shape = LokapTheme.shapes.sheet,
            containerColor = LokapTheme.colors.surface,
            contentColor = LokapTheme.colors.textPrimary
        ) {
            EditProfileBottomSheetContent(
                displayName = uiState.editDisplayNameInput,
                username = uiState.editUsernameInput,
                bio = uiState.editBioInput,
                avatarPath = uiState.editAvatarPath,
                isImportingAvatar = uiState.isImportingAvatar,
                displayNameError = uiState.editDisplayNameError,
                usernameError = uiState.editUsernameError,
                isSaving = uiState.isSavingProfile,
                onNameChange = { onAction(ProfileAction.ChangeEditDisplayName(it)) },
                onUsernameChange = { onAction(ProfileAction.ChangeEditUsername(it)) },
                onBioChange = { onAction(ProfileAction.ChangeEditBio(it)) },
                onPickAvatar = { onAction(ProfileAction.PickEditAvatar(it)) },
                onRemoveAvatar = { onAction(ProfileAction.RemoveEditAvatar) },
                onCancel = { onAction(ProfileAction.DismissEditProfileSheet) },
                onSave = { onAction(ProfileAction.SaveEditProfile) }
            )
        }
    }

    if (uiState.isNoteSheetOpen) {
        val noteSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { onAction(ProfileAction.DismissNoteSheet) },
            sheetState = noteSheetState,
            shape = LokapTheme.shapes.sheet,
            containerColor = LokapTheme.colors.surface,
            contentColor = LokapTheme.colors.textPrimary
        ) {
            ProfileNoteBottomSheetContent(
                noteText = uiState.noteTextInput,
                trackTitle = uiState.noteTrackTitleInput,
                trackArtist = uiState.noteTrackArtistInput,
                musicApp = uiState.noteMusicAppInput.orEmpty(),
                hasExistingNote = uiState.user?.note?.isActive() == true,
                isSaving = uiState.isSavingNote,
                onNoteTextChange = { onAction(ProfileAction.ChangeNoteText(it)) },
                onTrackTitleChange = { onAction(ProfileAction.ChangeNoteTrackTitle(it)) },
                onTrackArtistChange = { onAction(ProfileAction.ChangeNoteTrackArtist(it)) },
                onApplyDetectedTrack = { title, artist, app ->
                    onAction(ProfileAction.ApplyDetectedTrack(title, artist, app))
                },
                onClearMusic = { onAction(ProfileAction.ClearNoteMusic) },
                onDeleteNote = { onAction(ProfileAction.DeleteNote) },
                onSaveNote = { onAction(ProfileAction.SaveNote) }
            )
        }
    }
}

@Composable
private fun ProfileTopBar(
    username: String?,
    isMe: Boolean,
    onBackClick: () -> Unit,
    onSettingsClick: () -> Unit,
    hasUser: Boolean = false,
    isBlocked: Boolean = false,
    onBlockClick: () -> Unit = {},
    onUnblockClick: () -> Unit = {}
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.sm, vertical = spacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!isMe) {
            IconButton(onClick = onBackClick) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Quay lại",
                    tint = colors.textPrimary
                )
            }
        } else {
            Spacer(modifier = Modifier.width(spacing.md))
        }

        Text(
            text = if (username != null) "@$username" else "Hồ sơ cá nhân",
            style = MaterialTheme.typography.titleMedium.copy(
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold
            ),
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        if (isMe) {
            SettingsCircleButton(contentDescription = "Cài đặt", onClick = onSettingsClick)
        } else if (hasUser) {
            // Hồ sơ người khác: nút cài đặt cùng chỗ với hồ sơ của mình, mở menu Chặn / Bỏ chặn
            var menuExpanded by remember { mutableStateOf(false) }
            Box {
                SettingsCircleButton(
                    contentDescription = "Tuỳ chọn với người này",
                    onClick = { menuExpanded = true }
                )
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    modifier = Modifier.background(colors.surfaceHigh)
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = if (isBlocked) "Bỏ chặn" else "Chặn",
                                color = if (isBlocked) colors.textPrimary else colors.error
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Block,
                                contentDescription = null,
                                tint = if (isBlocked) colors.textPrimary else colors.error
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            if (isBlocked) onUnblockClick() else onBlockClick()
                        }
                    )
                }
            }
        }
    }
}

/** Nút tròn bánh răng 38dp (vùng chạm 48dp) ở góc phải thanh trên của hồ sơ. */
@Composable
private fun SettingsCircleButton(contentDescription: String, onClick: () -> Unit) {
    val colors = LokapTheme.colors
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = CircleShape,
            color = colors.surfaceHigh,
            border = BorderStroke(1.dp, colors.outline.copy(alpha = 0.25f)),
            modifier = Modifier.size(38.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = contentDescription,
                    tint = colors.textPrimary,
                    modifier = Modifier.size(25.dp)
                )
            }
        }
    }
}

@Composable
internal fun OtherUserRelationshipBar(
    friendStatus: FriendStatus,
    isWorking: Boolean,
    isFriendLimitReached: Boolean,
    onAction: (ProfileAction) -> Unit
) {
    var friendMenuExpanded by remember { mutableStateOf(false) }

    when (friendStatus) {
        FriendStatus.NONE -> {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                PinkButton(
                    text = "Kết bạn",
                    leadingIcon = Icons.Default.Add,
                    enabled = !isFriendLimitReached && !isWorking,
                    onClick = { onAction(ProfileAction.SendFriendRequest) },
                    modifier = Modifier.fillMaxWidth()
                )
                if (isFriendLimitReached) {
                    Spacer(modifier = Modifier.height(LokapTheme.spacing.xs))
                    Text(
                        text = "Bạn đã đạt giới hạn tối đa 20 bạn bè",
                        style = MaterialTheme.typography.labelSmall,
                        color = LokapTheme.colors.accentYellowStrong
                    )
                }
            }
        }

        FriendStatus.REQUEST_SENT -> {
            GhostButton(
                text = "Đã gửi lời mời · Huỷ",
                leadingIcon = Icons.Default.Close,
                enabled = !isWorking,
                onClick = { onAction(ProfileAction.CancelFriendRequest) },
                modifier = Modifier.fillMaxWidth()
            )
        }

        FriendStatus.REQUEST_RECEIVED -> {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(LokapTheme.spacing.sm)
                ) {
                    PinkButton(
                        text = "Chấp nhận",
                        leadingIcon = Icons.Default.Check,
                        enabled = !isFriendLimitReached && !isWorking,
                        onClick = { onAction(ProfileAction.AcceptFriendRequest) },
                        modifier = Modifier.weight(1f)
                    )
                    GhostButton(
                        text = "Từ chối",
                        leadingIcon = Icons.Default.Close,
                        enabled = !isWorking,
                        onClick = { onAction(ProfileAction.DeclineFriendRequest) },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (isFriendLimitReached) {
                    Spacer(modifier = Modifier.height(LokapTheme.spacing.xs))
                    Text(
                        text = "Đã đủ 20 bạn",
                        style = MaterialTheme.typography.labelSmall,
                        color = LokapTheme.colors.accentYellowStrong
                    )
                }
            }
        }

        FriendStatus.FRIENDS -> {
            Box(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(LokapTheme.spacing.sm)
                ) {
                    PinkButton(
                        text = "Nhắn tin",
                        onClick = { onAction(ProfileAction.MessageUser) },
                        modifier = Modifier.weight(1f)
                    )
                    GhostButton(
                        text = "Bạn bè",
                        leadingIcon = Icons.Default.Person,
                        enabled = !isWorking,
                        onClick = { friendMenuExpanded = true },
                        modifier = Modifier.weight(1f)
                    )
                }

                DropdownMenu(
                    expanded = friendMenuExpanded,
                    onDismissRequest = { friendMenuExpanded = false },
                    modifier = Modifier.background(LokapTheme.colors.surfaceHigh)
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "Nhắn tin",
                                color = LokapTheme.colors.textPrimary
                            )
                        },
                        onClick = {
                            friendMenuExpanded = false
                            onAction(ProfileAction.MessageUser)
                        }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "Huỷ kết bạn",
                                color = LokapTheme.colors.error
                            )
                        },
                        onClick = {
                            friendMenuExpanded = false
                            onAction(ProfileAction.Unfriend)
                        }
                    )
                }
            }
        }

        FriendStatus.BLOCKED -> {
            GhostButton(
                text = "Đã chặn · Bỏ chặn",
                enabled = !isWorking,
                onClick = { onAction(ProfileAction.Unblock) },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun ProfileTabSelector(
    selectedTab: ProfileTab,
    showFootprints: Boolean,
    showSaved: Boolean,
    onSelectTab: (ProfileTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LokapTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup(),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically
    ) {
        ProfileTab.entries.forEach { tab ->
            if (tab == ProfileTab.FOOTPRINTS && !showFootprints) return@forEach
            // Đã lưu: riêng tư, chỉ hiện trên hồ sơ của chính mình (LK-02)
            if (tab == ProfileTab.SAVED && !showSaved) return@forEach
            val isSelected = selectedTab == tab
            val icon = when (tab) {
                ProfileTab.PHOTOS -> Icons.Default.GridView
                ProfileTab.FOOTPRINTS -> Icons.Rounded.LocationOn
                ProfileTab.SAVED -> Icons.Default.BookmarkBorder
                ProfileTab.REPOSTS -> Icons.Default.Repeat
            }

            val itemColor by animateColorAsState(
                targetValue = if (isSelected) colors.primaryText else colors.textSecondary,
                animationSpec = spring(stiffness = Spring.StiffnessLow)
            )

            Column(
                // Trợ năng: báo vai trò Tab và trạng thái đang chọn, không chỉ đổi màu và gạch chân
                modifier = Modifier
                    .weight(1f)
                    .selectable(
                        selected = isSelected,
                        role = Role.Tab,
                        onClick = { onSelectTab(tab) }
                    )
                    .padding(top = 7.dp, bottom = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = itemColor,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = tab.titleVi,
                    color = itemColor,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.5.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(3.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.5f)
                        .height(2.dp)
                        .clip(CircleShape)
                        .background(if (isSelected) colors.primary else Color.Transparent)
                )
            }
        }
    }
}

@Composable
private fun ProfilePhotoGridItem(
    post: Post,
    onClick: () -> Unit
) {
    // Số cảm xúc thật của bài (không còn "lượt xem" giả)
    val viewCount = remember(post.reactions) {
        val count = post.reactions.sumOf { it.count }
        if (count >= 1000) {
            String.format(java.util.Locale.US, "%.1fK", count / 1000.0)
        } else {
            count.toString()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(3f / 4f)
            .background(LokapTheme.colors.surfaceHigh)
            .clickable(onClick = onClick)
    ) {
        AsyncImage(
            model = post.imageUrl,
            contentDescription = post.caption?.takeIf { it.isNotBlank() } ?: post.location.provinceName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .align(Alignment.BottomCenter)
                .background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        colors = listOf(
                            androidx.compose.ui.graphics.Color.Transparent,
                            androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.72f)
                        )
                    )
                )
        )

        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Favorite,
                contentDescription = "Cảm xúc",
                tint = androidx.compose.ui.graphics.Color.White,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = viewCount,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = androidx.compose.ui.graphics.Color.White,
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun ProfilePhotoFeedback(
    status: ProfilePhotoStatus,
    emptyTitle: String,
    onAction: (ProfileAction) -> Unit
) {
    val padding = Modifier.padding(horizontal = LokapTheme.spacing.md, vertical = LokapTheme.spacing.xl)
    when (status) {
        ProfilePhotoStatus.LOADING -> Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(1.5.dp)
        ) {
            repeat(3) { ShimmerBox(Modifier.weight(1f).aspectRatio(3f / 4f)) }
        }
        ProfilePhotoStatus.ERROR -> ErrorState(
            message = "Không tải được ảnh",
            onRetry = { onAction(ProfileAction.Retry) },
            modifier = padding
        )
        ProfilePhotoStatus.READY -> EmptyState(title = emptyTitle, modifier = padding)
    }
}

@Composable
private fun ProfileFootprintsSection(
    uiState: ProfileUiState,
    onAction: (ProfileAction) -> Unit
) {
    if (uiState.visitedProvinces.isEmpty()) {
        ProfilePhotoFeedback(uiState.photoStatus, "Chưa có dấu chân", onAction)
        return
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = LokapTheme.spacing.md,
                vertical = LokapTheme.spacing.xs
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .footprintMapHeight(maxHeight = 420.dp)
                .clip(LokapTheme.shapes.cameraFrame)
                .border(
                    width = 1.dp,
                    color = LokapTheme.colors.outline,
                    shape = LokapTheme.shapes.cameraFrame
                )
        ) {
            LokapMap(
                bubbles = uiState.mapBubbles,
                landmarks = uiState.landmarks,
                camera = uiState.mapCamera,
                onCameraChange = { onAction(ProfileAction.UpdateMapCamera(it)) },
                onBubbleClick = { onAction(ProfileAction.ClickMapBubble(it)) },
                onLandmarkClick = {},
                modifier = Modifier.fillMaxSize()
            )

            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(LokapTheme.spacing.sm)
                    .clip(LokapTheme.shapes.pill)
                    .background(LokapTheme.colors.surface.copy(alpha = 0.85f))
                    .padding(
                        horizontal = LokapTheme.spacing.sm,
                        vertical = LokapTheme.spacing.xs
                    )
            ) {
                Text(
                    text = "Đã mở khoá ${uiState.visitedProvincesCount}/${uiState.totalProvincesCount} tỉnh",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = LokapTheme.colors.primaryText
                )
            }
        }

        Spacer(modifier = Modifier.height(LokapTheme.spacing.md))

        Text(
            text = "Hộ chiếu vùng miền",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = LokapTheme.colors.textPrimary
        )

        Spacer(modifier = Modifier.height(LokapTheme.spacing.sm))

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(LokapTheme.spacing.sm),
            contentPadding = PaddingValues(vertical = LokapTheme.spacing.xs)
        ) {
            items(
                items = uiState.visitedProvinces,
                key = { it.code }
            ) { province ->
                RegionCard(
                    code = province.code,
                    regionName = province.name,
                    photoUrls = province.photoUrls,
                    postCount = province.postCount,
                    visited = true,
                    onClick = { onAction(ProfileAction.ClickProvinceCard(province.code)) },
                    modifier = Modifier.width(210.dp)
                )
            }
        }
    }
}

@Composable
private fun EditProfileBottomSheetContent(
    displayName: String,
    username: String,
    bio: String,
    avatarPath: String?,
    isImportingAvatar: Boolean,
    displayNameError: String?,
    usernameError: String?,
    isSaving: Boolean,
    onNameChange: (String) -> Unit,
    onUsernameChange: (String) -> Unit,
    onBioChange: (String) -> Unit,
    onPickAvatar: (String) -> Unit,
    onRemoveAvatar: () -> Unit,
    onCancel: () -> Unit,
    onSave: () -> Unit
) {
    val colors = LokapTheme.colors
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        uri?.toString()?.let(onPickAvatar)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(
                horizontal = LokapTheme.spacing.lg,
                vertical = LokapTheme.spacing.md
            )
    ) {
        Text(
            text = "Chỉnh sửa hồ sơ",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary
        )

        Spacer(modifier = Modifier.height(LokapTheme.spacing.md))

        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(contentAlignment = Alignment.BottomEnd) {
                AvatarRing(
                    avatarUrl = avatarPath,
                    displayName = displayName.ifBlank { username.ifBlank { "L" } },
                    size = 80.dp,
                    hasNewPost = false,
                    onClick = {
                        if (!isSaving && !isImportingAvatar) {
                            photoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                    }
                )
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(colors.primary)
                        .border(2.dp, colors.surface, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (isImportingAvatar) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            color = colors.onPrimary,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.CameraAlt,
                            contentDescription = null,
                            tint = colors.onPrimary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = colors.primarySoft,
                    modifier = Modifier
                        .heightIn(min = 36.dp)
                        .clip(CircleShape)
                        .clickable(enabled = !isSaving && !isImportingAvatar) {
                            photoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CameraAlt,
                            contentDescription = null,
                            tint = colors.onPrimarySoft,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (avatarPath.isNullOrBlank()) "Chọn ảnh đại diện" else "Đổi ảnh đại diện",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.onPrimarySoft
                        )
                    }
                }

                if (!avatarPath.isNullOrBlank()) {
                    Surface(
                        shape = CircleShape,
                        color = colors.surfaceHigh,
                        modifier = Modifier
                            .heightIn(min = 36.dp)
                            .clip(CircleShape)
                            .clickable(enabled = !isSaving && !isImportingAvatar) { onRemoveAvatar() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                tint = colors.error,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Xoá ảnh",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.error
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(LokapTheme.spacing.md))

        OutlinedTextField(
            value = displayName,
            onValueChange = onNameChange,
            singleLine = true,
            label = { Text("Tên hiển thị") },
            isError = displayNameError != null,
            supportingText = {
                Text(
                    text = displayNameError ?: "${displayName.trim().length}/30",
                    color = if (displayNameError != null) LokapTheme.colors.error else LokapTheme.colors.textTertiary
                )
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = LokapTheme.colors.primary,
                unfocusedBorderColor = LokapTheme.colors.outline,
                errorBorderColor = LokapTheme.colors.error,
                focusedLabelColor = LokapTheme.colors.primaryText,
                unfocusedLabelColor = LokapTheme.colors.textSecondary,
                cursorColor = LokapTheme.colors.primary,
                focusedTextColor = LokapTheme.colors.textPrimary,
                unfocusedTextColor = LokapTheme.colors.textPrimary
            ),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(LokapTheme.spacing.sm))

        OutlinedTextField(
            value = username,
            onValueChange = onUsernameChange,
            singleLine = true,
            label = { Text("Tên người dùng (@username)") },
            isError = usernameError != null,
            supportingText = usernameError?.let { err ->
                { Text(text = err, color = LokapTheme.colors.error) }
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = LokapTheme.colors.primary,
                unfocusedBorderColor = LokapTheme.colors.outline,
                errorBorderColor = LokapTheme.colors.error,
                focusedLabelColor = LokapTheme.colors.primaryText,
                unfocusedLabelColor = LokapTheme.colors.textSecondary,
                cursorColor = LokapTheme.colors.primary,
                focusedTextColor = LokapTheme.colors.textPrimary,
                unfocusedTextColor = LokapTheme.colors.textPrimary
            ),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(LokapTheme.spacing.sm))

        OutlinedTextField(
            value = bio,
            onValueChange = onBioChange,
            maxLines = 3,
            label = { Text("Tiểu sử") },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = LokapTheme.colors.primary,
                unfocusedBorderColor = LokapTheme.colors.outline,
                errorBorderColor = LokapTheme.colors.error,
                focusedLabelColor = LokapTheme.colors.primaryText,
                unfocusedLabelColor = LokapTheme.colors.textSecondary,
                cursorColor = LokapTheme.colors.primary,
                focusedTextColor = LokapTheme.colors.textPrimary,
                unfocusedTextColor = LokapTheme.colors.textPrimary
            ),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(LokapTheme.spacing.lg))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(LokapTheme.spacing.sm)
        ) {
            GhostButton(
                text = "Huỷ",
                onClick = onCancel,
                modifier = Modifier.weight(1f)
            )
            PinkButton(
                text = "Lưu thay đổi",
                loading = isSaving,
                enabled = displayNameError == null && usernameError == null && displayName.trim().length in 2..30,
                onClick = onSave,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(LokapTheme.spacing.md))
    }
}

/**
 * Bản đồ Dấu chân: rộng hết hàng, cao 3/4 bề rộng (4:3) nhưng không quá [maxHeight].
 * aspectRatio rồi heightIn không chặn được chiều cao (ràng buộc đã cố định), nên tự đo.
 */
private fun Modifier.footprintMapHeight(maxHeight: Dp): Modifier = layout { measurable, constraints ->
    val width = if (constraints.hasBoundedWidth) constraints.maxWidth else constraints.minWidth
    val height = (width * 3 / 4)
        .coerceAtMost(maxHeight.roundToPx())
        .coerceIn(constraints.minHeight, constraints.maxHeight)
    val placeable = measurable.measure(Constraints.fixed(width, height))
    layout(width, height) { placeable.place(0, 0) }
}

@Composable
private fun ProfileLoadingContent(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(LokapTheme.spacing.md))
        ShimmerBox(
            modifier = Modifier.size(96.dp),
            shape = LokapTheme.shapes.pill
        )
        Spacer(modifier = Modifier.height(LokapTheme.spacing.md))
        ShimmerBox(
            modifier = Modifier
                .width(160.dp)
                .height(24.dp),
            shape = LokapTheme.shapes.pill
        )
        Spacer(modifier = Modifier.height(LokapTheme.spacing.xs))
        ShimmerBox(
            modifier = Modifier
                .width(100.dp)
                .height(16.dp),
            shape = LokapTheme.shapes.pill
        )
        Spacer(modifier = Modifier.height(LokapTheme.spacing.lg))
        ShimmerBox(
            modifier = Modifier
                .fillMaxWidth()
                .height(74.dp),
            shape = LokapTheme.shapes.card
        )
        Spacer(modifier = Modifier.height(LokapTheme.spacing.md))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(LokapTheme.spacing.xs)
        ) {
            repeat(3) {
                ShimmerBox(
                    modifier = Modifier
                        .weight(1f)
                        .aspectRatio(1f),
                    shape = LokapTheme.shapes.card
                )
            }
        }
    }
}





/** Dữ liệu mẫu cho preview: 1 người dùng + 6 ảnh (ảnh trống, chỉ xem bố cục). */
private fun previewProfileUiState(): ProfileUiState {
    val user = User(
        id = "preview_user",
        username = "lan.nguyen",
        displayName = "Nguyễn Thị Lan",
        avatarUrl = null,
        bio = "Đi đâu cũng chụp một tấm"
    )
    val location = PostLocation(
        level = LocationLevel.PROVINCE,
        provinceCode = "01",
        provinceName = "Hà Nội",
        wardCode = null,
        wardName = null,
        placeName = null,
        landmarkId = null,
        lat = null,
        lng = null
    )
    val takenAt = java.time.Instant.parse("2026-11-01T08:00:00Z")
    val posts = List(6) { index ->
        Post(
            id = "preview_post_$index",
            author = user,
            imageUrl = "",
            caption = null,
            audience = Audience.FRIENDS,
            location = location,
            takenAt = takenAt,
            publicVisibleAt = null,
            reactions = listOf(Reaction(emoji = "❤️", count = index * 3)),
            myReaction = null,
            sendState = PostSendState.SENT
        )
    }
    return ProfileUiState(
        isLoading = false,
        isMe = true,
        user = user,
        postCount = posts.size,
        friendCount = 12,
        visitedProvincesCount = 5,
        visiblePosts = posts
    )
}

@LokapAdaptivePreviews
@Composable
private fun ProfileAdaptivePreview() {
    LokapTheme {
        ProfileScreen(
            uiState = previewProfileUiState(),
            onAction = {}
        )
    }
}

@Preview(name = "Profile - Đang tải", showBackground = true)
@Composable
private fun ProfileLoadingPreview() {
    LokapTheme {
        ProfileScreen(
            uiState = ProfileUiState(isLoading = true),
            onAction = {}
        )
    }
}

@Preview(name = "Profile - Người dùng không tồn tại", showBackground = true)
@Composable
private fun ProfileNotFoundPreview() {
    LokapTheme {
        ProfileScreen(
            uiState = ProfileUiState(
                isLoading = false,
                isUserNotFound = true,
                user = null
            ),
            onAction = {}
        )
    }
}

@Preview(name = "Profile - Lỗi mạng", showBackground = true)
@Composable
private fun ProfileErrorPreview() {
    LokapTheme {
        ProfileScreen(
            uiState = ProfileUiState(
                isLoading = false,
                errorMessage = "Không tải được"
            ),
            onAction = {}
        )
    }
}
