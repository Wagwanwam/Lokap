package vn.nhom2.lokap.feature.profile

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
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.rounded.Approval
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Luggage
import androidx.compose.material.icons.rounded.Settings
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
                                        EmptyState(
                                            title = "Chưa có ảnh",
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
                displayNameError = uiState.editDisplayNameError,
                usernameError = uiState.editUsernameError,
                isSaving = uiState.isSavingProfile,
                onNameChange = { onAction(ProfileAction.ChangeEditDisplayName(it)) },
                onUsernameChange = { onAction(ProfileAction.ChangeEditUsername(it)) },
                onBioChange = { onAction(ProfileAction.ChangeEditBio(it)) },
                onCancel = { onAction(ProfileAction.DismissEditProfileSheet) },
                onSave = { onAction(ProfileAction.SaveEditProfile) }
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
private fun ProfileHeaderSection(
    uiState: ProfileUiState,
    onAction: (ProfileAction) -> Unit,
    modifier: Modifier = Modifier,
    onOpenStudio: () -> Unit = {},
    onOpenTrips: () -> Unit = {}
) {
    val user = uiState.user ?: return
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.md, vertical = spacing.sm),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = colors.surfaceHigh.copy(alpha = 0.65f),
            border = BorderStroke(1.dp, colors.outline.copy(alpha = 0.22f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {

                AvatarRing(
                    avatarUrl = user.avatarUrl,
                    displayName = user.displayName,
                    size = 76.dp,
                    hasNewPost = uiState.visiblePosts.isNotEmpty()
                )

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = user.displayName,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 19.5.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = colors.textPrimary,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "@${user.username}",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = colors.primaryText,
                        textAlign = TextAlign.Center
                    )
                }

                val bioText = user.bio.ifBlank { uiState.bio }
                if (bioText.isNotBlank()) {
                    Text(
                        text = bioText,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 14.sp,
                            lineHeight = 19.sp
                        ),
                        color = colors.textSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                }

                if (uiState.showFootprints) {
                    Surface(
                        shape = CircleShape,
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.outline.copy(alpha = 0.28f)),
                        modifier = Modifier.clip(CircleShape)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LocationOn,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Đã check-in ${uiState.visitedProvincesCount}/${uiState.totalProvincesCount} tỉnh thành",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.surface.copy(alpha = 0.7f),
                    border = BorderStroke(0.7.dp, colors.outline.copy(alpha = 0.2f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ProfileStatItem(
                            value = uiState.postCount.toString(),
                            label = "Bài viết",
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(22.dp)
                                .background(colors.outline.copy(alpha = 0.25f))
                        )
                        ProfileStatItem(
                            value = uiState.friendCount.toString(),
                            label = "Bạn bè",
                            modifier = Modifier.weight(1f),
                            onClick = if (uiState.isMe) {
                                { onAction(ProfileAction.OpenFriends) }
                            } else {
                                null
                            }
                        )
                        if (uiState.showFootprints) {
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(22.dp)
                                    .background(colors.outline.copy(alpha = 0.25f))
                            )
                            ProfileStatItem(
                                value = uiState.visitedProvincesCount.toString(),
                                label = "Dấu chân",
                                modifier = Modifier.weight(1f),
                                onClick = if (uiState.isMe) {
                                    { onAction(ProfileAction.OpenFootprints) }
                                } else {
                                    null
                                }
                            )
                        }
                    }
                }

                if (uiState.isMe) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = colors.primary,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(CircleShape)
                                .clickable { onAction(ProfileAction.OpenEditProfileSheet) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = null,
                                    tint = colors.onPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Chỉnh sửa hồ sơ",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp
                                    ),
                                    color = colors.onPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Surface(
                            shape = CircleShape,
                            color = colors.primarySoft,
                            modifier = Modifier
                                .sizeIn(minWidth = 52.dp, minHeight = 48.dp)
                                .clip(CircleShape)
                                .clickable { onAction(ProfileAction.OpenAddFriend) }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.PersonAdd,
                                    contentDescription = "Thêm bạn",
                                    tint = colors.onPrimarySoft,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }

                    ProfileShortcutRow(onAction = onAction, onOpenTrips = onOpenTrips)

                    // Studio (của nhóm, đang làm) giữ nút riêng dưới hàng ô
                    ProfileShortcutButton(
                        icon = Icons.Rounded.AutoStories,
                        label = "Studio",
                        contentDescription = "Mở Studio",
                        onClick = onOpenStudio,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    OtherUserRelationshipBar(
                        friendStatus = uiState.friendStatus,
                        isWorking = uiState.isUpdatingFriendship,
                        isFriendLimitReached = uiState.isFriendLimitReached,
                        onAction = onAction
                    )
                }
            }
        }
    }
}

/** Lối vào Bạn bè / Dấu chân / Dấu mộc / Album chung trên hồ sơ của mình: 4 ô bằng nhau, icon trên chữ dưới. */
@Composable
private fun ProfileShortcutRow(onAction: (ProfileAction) -> Unit, onOpenTrips: () -> Unit) {
    // Nhãn dài ("Album chung") xuống 2 dòng; 4 ô luôn cao bằng nhau
    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ProfileShortcutTile(
            icon = Icons.Rounded.Group,
            label = "Bạn bè",
            onClick = { onAction(ProfileAction.OpenFriends) },
            modifier = Modifier.weight(1f)
        )
        ProfileShortcutTile(
            icon = Icons.Rounded.LocationOn,
            label = "Dấu chân",
            onClick = { onAction(ProfileAction.OpenFootprints) },
            modifier = Modifier.weight(1f)
        )
        ProfileShortcutTile(
            icon = Icons.Rounded.Approval,
            label = "Dấu mộc",
            onClick = { onAction(ProfileAction.OpenStamps) },
            modifier = Modifier.weight(1f)
        )
        // Album chung = Chuyến đi (feature/trip): danh sách album chung với nhóm bạn
        ProfileShortcutTile(
            icon = Icons.Rounded.Luggage,
            label = "Album chung",
            onClick = onOpenTrips,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ProfileShortcutTile(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LokapTheme.colors
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colors.surface.copy(alpha = 0.7f),
        border = BorderStroke(0.7.dp, colors.outline.copy(alpha = 0.2f)),
        modifier = modifier
            .fillMaxHeight()
            .heightIn(min = 64.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClickLabel = "Mở $label", onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(26.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Nút lối vào Studio / Chuyến đi trên hồ sơ của mình, cùng màu nút Thêm bạn. */
@Composable
private fun ProfileShortcutButton(
    icon: ImageVector,
    label: String,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LokapTheme.colors
    Surface(
        shape = CircleShape,
        color = colors.primarySoft,
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .clickable(onClickLabel = contentDescription, role = Role.Button, onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.onPrimarySoft,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold, fontSize = 14.sp),
                color = colors.onPrimarySoft,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ProfileStatItem(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val colors = LokapTheme.colors
    Column(
        modifier = modifier
            // Bấm được (Bạn bè, Dấu chân của mình): vùng chạm ≥ 48dp
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .then(
                if (onClick != null) {
                    Modifier.clickable(role = Role.Button, onClickLabel = "Mở $label", onClick = onClick)
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 10.dp, vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically)
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(
                fontSize = 17.5.sp,
                fontWeight = FontWeight.ExtraBold
            ),
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            ),
            color = colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun OtherUserRelationshipBar(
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
    onSelectTab: (ProfileTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LokapTheme.colors
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically
    ) {
        ProfileTab.entries.forEach { tab ->
            if (tab == ProfileTab.FOOTPRINTS && !showFootprints) return@forEach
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
                modifier = Modifier
                    .weight(1f)
                    .clickable { onSelectTab(tab) }
                    .padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = itemColor,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = tab.titleVi,
                    color = itemColor,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(6.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.6f)
                        .height(2.5.dp)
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
private fun ProfileFootprintsSection(
    uiState: ProfileUiState,
    onAction: (ProfileAction) -> Unit
) {
    if (uiState.visitedProvinces.isEmpty()) {
        EmptyState(
            title = "Chưa có ảnh",
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = LokapTheme.spacing.md,
                    vertical = LokapTheme.spacing.xxl
                )
        )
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
                    color = LokapTheme.colors.primary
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
    displayNameError: String?,
    usernameError: String?,
    isSaving: Boolean,
    onNameChange: (String) -> Unit,
    onUsernameChange: (String) -> Unit,
    onBioChange: (String) -> Unit,
    onCancel: () -> Unit,
    onSave: () -> Unit
) {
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
            color = LokapTheme.colors.textPrimary
        )

        Spacer(modifier = Modifier.height(LokapTheme.spacing.xs))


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
                focusedLabelColor = LokapTheme.colors.primary,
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
                focusedLabelColor = LokapTheme.colors.primary,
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
                focusedLabelColor = LokapTheme.colors.primary,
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
