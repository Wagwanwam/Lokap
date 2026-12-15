package vn.nhom2.lokap.feature.settings

import kotlinx.coroutines.launch
import androidx.compose.material3.CircularProgressIndicator
import vn.nhom2.lokap.feature.city.CitySettingsViewModel
import vn.nhom2.lokap.feature.auth.rememberGoogleSignInLauncher
import vn.nhom2.lokap.feature.auth.GoogleSignInResult
import vn.nhom2.lokap.domain.repository.ReauthMethod
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DataSaverOn
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.*
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.*
import androidx.core.content.ContextCompat
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import vn.nhom2.lokap.core.designsystem.adaptive.ListMaxWidth
import vn.nhom2.lokap.core.designsystem.adaptive.LokapAdaptivePreviews
import vn.nhom2.lokap.core.designsystem.adaptive.centeredMaxWidth
import vn.nhom2.lokap.core.designsystem.adaptive.isLargeFont
import vn.nhom2.lokap.core.designsystem.component.*
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.core.designsystem.theme.ThemeMode
import vn.nhom2.lokap.core.navigation.Route
import vn.nhom2.lokap.core.navigation.TripRoute
import vn.nhom2.lokap.core.navigation.navigateSingleTop
import vn.nhom2.lokap.core.navigation.navigateClearingBackStack
import vn.nhom2.lokap.core.navigation.popBackStackSafely
import vn.nhom2.lokap.domain.model.*
import vn.nhom2.lokap.feature.auth.AuthValidators
import vn.nhom2.lokap.feature.auth.LoginRoute
fun NavGraphBuilder.settingsScreen(navController: NavController) {
    composable<Route.Settings> {
        SettingsRoute(
            onNavigateBack = { navController.popBackStackSafely() },
            onNavigateToLogin = { navController.navigateClearingBackStack(LoginRoute) },
            onOpenTrip = { navController.navigateSingleTop(TripRoute(it)) }
        )
    }
}

@Composable
fun SettingsRoute(
    onNavigateBack: () -> Unit,
    onNavigateToLogin: () -> Unit,
    onOpenTrip: (String) -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }

    val appVersionLabel = remember(context) { resolveAppVersion(context) }
    val googleSignIn = rememberGoogleSignInLauncher()

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.onAction(SettingsAction.UpdateNotificationPermissionState(granted))
        if (!granted) {
            openAppNotificationSettings(context)
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val cameraGranted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED
                val locationGranted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    ) == PackageManager.PERMISSION_GRANTED
                val notificationGranted = hasPostNotificationsPermission(context)
                viewModel.onAction(
                    SettingsAction.UpdateAllPermissionsState(
                        cameraGranted = cameraGranted,
                        locationGranted = locationGranted,
                        notificationGranted = notificationGranted
                    )
                )
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                SettingsEffect.NavigateBack -> onNavigateBack()
                SettingsEffect.NavigateToLogin -> onNavigateToLogin()
                is SettingsEffect.OpenTrip -> onOpenTrip(effect.id)
                SettingsEffect.RequestNotificationPermissionOrOpenSettings -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        vn.nhom2.lokap.core.permissions.NotificationPermission.markRequested(context)
                        permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        openAppNotificationSettings(context)
                    }
                }
                SettingsEffect.OpenAppSettings -> {
                    val intent = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null)
                    ).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                }
                is SettingsEffect.ShowMessage -> snackbarHostState.showSnackbar(effect.message)
                SettingsEffect.LaunchGoogleReauth -> launch {
                    // Màn bị huỷ giữa chừng vẫn báo Cancelled để hộp thoại hết trạng thái "Đang xoá"
                    var result: GoogleSignInResult = GoogleSignInResult.Cancelled
                    try {
                        result = googleSignIn.launch()
                    } finally {
                        viewModel.onAction(SettingsAction.DeleteGoogleReauthFinished(result))
                    }
                }
            }
        }
    }

    SettingsScreen(
        uiState = uiState.copy(appVersionLabel = appVersionLabel),
        onAction = viewModel::onAction,
        snackbarHostState = snackbarHostState
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    onAction: (SettingsAction) -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() }
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            // Thanh hệ thống + tai thỏ (máy ngang); ô nhập nằm trong hộp thoại/sheet riêng
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)),
        containerColor = colors.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.sm, vertical = spacing.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { onAction(SettingsAction.NavigateBack) }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Quay lại",
                        tint = colors.textPrimary
                    )
                }
                // LK-53: chữ lớn thì xuống dòng thay vì cắt còn "quyền riêng…"
                Text(
                    text = "Cài đặt và quyền riêng tư",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.5.sp
                    ),
                    color = colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .centeredMaxWidth(ListMaxWidth),
            contentPadding = PaddingValues(
                start = spacing.md,
                end = spacing.md,
                top = spacing.sm,
                bottom = spacing.xxl
            ),
            verticalArrangement = Arrangement.spacedBy(spacing.lg)
        ) {

            item {
                // Chưa tải xong hồ sơ (mở app khi mất mạng): ô trống, không lấy dữ liệu mẫu
                val user = uiState.currentUser ?: User(id = "", username = "", displayName = "…", avatarUrl = null)
                SettingsGroup(title = "Tài khoản") {

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onAction(SettingsAction.OpenEditProfileSheet) }
                            .padding(horizontal = spacing.md, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AvatarRing(
                            avatarUrl = user.avatarUrl,
                            displayName = user.displayName,
                            size = 46.dp
                        )
                        // LK-32: chữ lớn thì tên được 2 dòng, username xuống dòng chứ không cắt (≤ 21 ký tự)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = user.displayName,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.5.sp
                                ),
                                color = colors.textPrimary,
                                maxLines = if (isLargeFont()) 2 else 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "@${user.username}",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                color = colors.textTertiary
                            )
                        }
                        Surface(
                            shape = CircleShape,
                            color = colors.primary.copy(alpha = 0.12f),
                            modifier = Modifier
                                .heightIn(min = 34.dp)
                                .clip(CircleShape)
                                .clickable { onAction(SettingsAction.OpenEditProfileSheet) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = null,
                                    tint = colors.primaryText,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Sửa",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.sp
                                    ),
                                    color = colors.primaryText
                                )
                            }
                        }
                    }

                    HorizontalDivider(
                        color = colors.outline.copy(alpha = 0.12f),
                        thickness = 0.6.dp,
                        modifier = Modifier.padding(start = 50.dp)
                    )

                    SettingsItemRow(
                        icon = Icons.Rounded.Lock,
                        title = "Đổi mật khẩu",
                        onClick = { onAction(SettingsAction.OpenChangePasswordDialog) }
                    )

                    SettingsItemRow(
                        icon = Icons.Rounded.Phone,
                        title = "Số điện thoại",
                        trailingText = uiState.recoveryPhone ?: "Chưa lưu",
                        onClick = { onAction(SettingsAction.OpenRecoveryPhoneDialog) }
                    )

                    SettingsItemRow(
                        icon = Icons.Rounded.AlternateEmail,
                        title = "Email liên kết",
                        trailingText = "${uiState.linkedEmails.size} email",
                        onClick = { onAction(SettingsAction.OpenLinkedEmailsDialog) },
                        showDivider = false
                    )
                }
            }

            item {
                SettingsGroup(title = "Hiển thị") {
                    val themeLabel = when (uiState.themeMode) {
                        ThemeMode.SYSTEM -> "Theo hệ thống"
                        ThemeMode.DARK -> "Tối"
                        ThemeMode.LIGHT -> "Sáng"
                    }
                    SettingsItemRow(
                        icon = Icons.Rounded.Palette,
                        title = "Giao diện màu",
                        trailingText = themeLabel,
                        onClick = { onAction(SettingsAction.OpenThemeDialog) }
                    )

                    SettingsSwitchRow(
                        icon = Icons.Rounded.DataSaverOn,
                        title = "Tiết kiệm dữ liệu",
                        checked = uiState.dataSaverEnabled,
                        onCheckedChange = { onAction(SettingsAction.ToggleDataSaver(it)) }
                    )

                    SettingsSwitchRow(
                        icon = Icons.Rounded.SaveAlt,
                        title = "Lưu ảnh vào máy",
                        checked = uiState.autoSaveToGallery,
                        onCheckedChange = { onAction(SettingsAction.ToggleAutoSave(it)) },
                        showDivider = false
                    )
                }
            }

            item {
                SettingsGroup(title = "Riêng tư") {
                    SettingsItemRow(
                        icon = Icons.Rounded.LocationOn,
                        title = "Mức vị trí",
                        trailingText = uiState.defaultLocationLevel.labelVi,
                        onClick = { onAction(SettingsAction.OpenLocationLevelDialog) }
                    )

                    // Đợt 4b: thẻ gợi ý địa danh sau khi chụp (lưu trên máy)
                    PlaceSuggestionSwitchRow()

                    // "Hiện Online" đã ẩn: app chưa có trạng thái online ở đâu nên công tắc không có tác dụng
                    // (giữ trường showOnline trong dữ liệu để không vỡ rules/test)

                    SettingsItemRow(
                        icon = Icons.Rounded.Block,
                        title = "Danh sách chặn",
                        trailingText = "${uiState.blockedUsers.size} người",
                        onClick = { onAction(SettingsAction.OpenBlockedUsersDialog) },
                        showDivider = false
                    )
                }
            }

            item {
                SettingsGroup(title = "Quyền") {
                    SettingsItemRow(
                        icon = Icons.Rounded.PhotoCamera,
                        title = "Camera",
                        trailingContent = {
                            PermissionStatusBadge(isGranted = uiState.hasCameraPermission)
                        },
                        onClick = { onAction(SettingsAction.ClickOpenAppSettings) }
                    )

                    SettingsItemRow(
                        icon = Icons.Rounded.MyLocation,
                        title = "Vị trí",
                        trailingContent = {
                            PermissionStatusBadge(isGranted = uiState.hasLocationPermission)
                        },
                        onClick = { onAction(SettingsAction.ClickOpenAppSettings) }
                    )

                    SettingsItemRow(
                        icon = Icons.Rounded.Notifications,
                        title = "Thông báo",
                        trailingContent = {
                            PermissionStatusBadge(isGranted = uiState.hasNotificationPermission)
                        },
                        onClick = {
                            if (!uiState.hasNotificationPermission) {
                                onAction(SettingsAction.ClickGrantNotificationPermission)
                            } else {
                                onAction(SettingsAction.ClickOpenAppSettings)
                            }
                        }
                    )

                    SettingsItemRow(
                        icon = Icons.Rounded.Settings,
                        title = "Cài đặt hệ thống",
                        onClick = { onAction(SettingsAction.ClickOpenAppSettings) },
                        showDivider = false
                    )
                }
            }

            item {
                SettingsGroup(title = "Dữ liệu") {
                    SettingsItemRow(
                        icon = Icons.Rounded.CleaningServices,
                        title = "Bộ nhớ đệm ảnh",
                        trailingContent = {
                            Surface(
                                shape = CircleShape,
                                color = colors.surfaceHigh,
                                border = BorderStroke(1.dp, colors.outline.copy(alpha = 0.3f)),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable(enabled = !uiState.isClearingCache) { onAction(SettingsAction.ClearCache) }
                            ) {
                                Text(
                                    text = if (uiState.isClearingCache) "Đang xoá…" else "Xoá cache",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.5.sp
                                    ),
                                    color = colors.textPrimary,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        },
                        showDivider = false
                    )
                }
            }

            item {
                SettingsGroup(title = "Về Lokap & Tài khoản") {
                    SettingsItemRow(
                        icon = Icons.Rounded.Description,
                        title = "Chính sách bảo mật",
                        onClick = { onAction(SettingsAction.OpenPrivacyPolicy) }
                    )

                    SettingsItemRow(
                        icon = Icons.Rounded.Info,
                        title = "Phiên bản ứng dụng",
                        trailingText = "v${uiState.appVersionLabel}"
                    )

                    SettingsItemRow(
                        icon = Icons.AutoMirrored.Rounded.Logout,
                        iconTint = colors.error,
                        title = if (uiState.isLoggingOut) "Đang đăng xuất…" else "Đăng xuất",
                        titleColor = colors.error,
                        onClick = if (uiState.isLoggingOut) null else ({ onAction(SettingsAction.OpenLogoutDialog) })
                    )

                    SettingsItemRow(
                        icon = Icons.Rounded.DeleteForever,
                        iconTint = colors.error,
                        title = "Xoá tài khoản vĩnh viễn",
                        titleColor = colors.error,
                        onClick = { onAction(SettingsAction.OpenDeleteAccountDialog) },
                        showDivider = false
                    )
                }
            }

            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = spacing.md),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    LokapLogo(size = 36.dp, showText = true)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Bản đồ khoảnh khắc Việt Nam",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 13.sp),
                        color = colors.textTertiary
                    )
                }
            }
        }
    }

    if (uiState.isEditProfileSheetOpen) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { onAction(SettingsAction.DismissEditProfileSheet) },
            sheetState = sheetState,
            shape = LokapTheme.shapes.sheet,
            containerColor = colors.surface,
            contentColor = colors.textPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = spacing.lg, vertical = spacing.md)
            ) {
                Text(
                    text = "Chỉnh sửa hồ sơ",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = colors.textPrimary
                )
                Spacer(modifier = Modifier.height(spacing.md))

                OutlinedTextField(
                    value = uiState.editDisplayNameInput,
                    onValueChange = { onAction(SettingsAction.ChangeEditDisplayName(it)) },
                    singleLine = true,
                    label = { Text("Tên hiển thị") },
                    isError = uiState.editDisplayNameError != null,
                    supportingText = {
                        Text(
                            text = uiState.editDisplayNameError ?: "${uiState.editDisplayNameInput.length}/30",
                            color = if (uiState.editDisplayNameError != null) colors.error else colors.textTertiary
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(spacing.sm))

                OutlinedTextField(
                    value = uiState.editUsernameInput,
                    onValueChange = { onAction(SettingsAction.ChangeEditUsername(it)) },
                    singleLine = true,
                    label = { Text("Username (@)") },
                    isError = uiState.editUsernameError != null,
                    supportingText = uiState.editUsernameError?.let { err ->
                        { Text(text = err, color = colors.error) }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(spacing.sm))

                OutlinedTextField(
                    value = uiState.editBioInput,
                    onValueChange = { onAction(SettingsAction.ChangeEditBio(it)) },
                    maxLines = 3,
                    label = { Text("Tiểu sử") },
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(spacing.lg))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(spacing.sm)
                ) {
                    GhostButton(
                        text = "Huỷ",
                        onClick = { onAction(SettingsAction.DismissEditProfileSheet) },
                        modifier = Modifier.weight(1f)
                    )
                    PinkButton(
                        text = "Lưu thay đổi",
                        enabled = uiState.editDisplayNameError == null && uiState.editUsernameError == null && uiState.editDisplayNameInput.isNotBlank(),
                        onClick = { onAction(SettingsAction.SaveEditProfile) },
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(modifier = Modifier.height(spacing.md))
            }
        }
    }

    if (uiState.showThemeDialog) {
        AlertDialog(
            onDismissRequest = { onAction(SettingsAction.DismissThemeDialog) },
            containerColor = colors.surface,
            title = {
                Text(
                    text = "Chọn giao diện",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = colors.textPrimary
                )
            },
            text = {
                Column {
                    ThemeMode.entries.forEach { mode ->
                        val selected = uiState.themeMode == mode
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .selectable(
                                    selected = selected,
                                    role = Role.RadioButton,
                                    onClick = { onAction(SettingsAction.SelectThemeMode(mode)) }
                                )
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = null,
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = colors.primary,
                                    unselectedColor = colors.textSecondary
                                )
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = mode.labelVi,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                ),
                                color = colors.textPrimary
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { onAction(SettingsAction.DismissThemeDialog) }) {
                    Text("Đóng", color = colors.primary, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (uiState.showLocationLevelDialog) {
        AlertDialog(
            onDismissRequest = { onAction(SettingsAction.DismissLocationLevelDialog) },
            containerColor = colors.surface,
            title = {
                Text(
                    text = "Mức độ chi tiết vị trí",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = colors.textPrimary
                )
            },
            text = {
                Column {
                    LocationLevel.entries.forEach { level ->
                        val selected = uiState.defaultLocationLevel == level
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .selectable(
                                    selected = selected,
                                    role = Role.RadioButton,
                                    onClick = { onAction(SettingsAction.SelectLocationLevel(level)) }
                                )
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = null,
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = colors.primary,
                                    unselectedColor = colors.textSecondary
                                )
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = level.labelVi,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                    ),
                                    color = colors.textPrimary
                                )
                                Text(
                                    text = level.descVi,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.textTertiary
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { onAction(SettingsAction.DismissLocationLevelDialog) }) {
                    Text("Đóng", color = colors.primary, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (uiState.showBlockedUsersDialog) {
        AlertDialog(
            onDismissRequest = { onAction(SettingsAction.DismissBlockedUsersDialog) },
            containerColor = colors.surface,
            title = {
                Text(
                    text = "Danh sách chặn (${uiState.blockedUsers.size})",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = colors.textPrimary
                )
            },
            text = {
                if (uiState.blockedUsers.isEmpty()) {
                    Text(
                        text = "Bạn chưa chặn người dùng nào.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        uiState.blockedUsers.forEach { user ->
                            BlockedUserItemRow(
                                user = user,
                                onUnblock = { onAction(SettingsAction.UnblockUser(user.id)) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { onAction(SettingsAction.DismissBlockedUsersDialog) }) {
                    Text("Đóng", color = colors.primary, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (uiState.showRecoveryPhoneDialog) {
        var phoneInput by rememberSaveable { mutableStateOf(uiState.recoveryPhone ?: "") }
        val phoneError = SettingsValidators.validateRecoveryPhone(phoneInput)
        AlertDialog(
            onDismissRequest = { onAction(SettingsAction.DismissRecoveryPhoneDialog) },
            containerColor = colors.surface,
            title = {
                Text(
                    text = "Số điện thoại",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = colors.textPrimary
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Lưu riêng cho tài khoản này trên thiết bị. Số chưa được xác minh và chưa dùng để khôi phục tài khoản.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )
                    OutlinedTextField(
                        value = phoneInput,
                        onValueChange = { phoneInput = it },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        isError = phoneInput.isNotEmpty() && phoneError != null,
                        supportingText = {
                            if (phoneInput.isNotEmpty() && phoneError != null) Text(phoneError)
                        },
                        placeholder = { Text("0912 345 678", color = colors.textTertiary) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (uiState.recoveryPhone != null) {
                        TextButton(onClick = { onAction(SettingsAction.RemoveRecoveryPhone) }) {
                            Text("Xóa số điện thoại", color = colors.error)
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { onAction(SettingsAction.DismissRecoveryPhoneDialog) }) {
                    Text("Huỷ", color = colors.textSecondary)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { onAction(SettingsAction.SaveRecoveryPhone(phoneInput.trim())) },
                    enabled = phoneError == null
                ) {
                    Text("Lưu", color = if (phoneError == null) colors.primary else colors.textTertiary, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (uiState.showLinkedEmailsDialog) {
        var newEmailInput by rememberSaveable { mutableStateOf("") }
        val emailError = SettingsValidators.validateLinkedEmail(newEmailInput)
        AlertDialog(
            onDismissRequest = { onAction(SettingsAction.DismissLinkedEmailsDialog) },
            containerColor = colors.surface,
            title = {
                Text(
                    text = "Email liên kết",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = colors.textPrimary
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Lưu riêng cho tài khoản này trên thiết bị. Email chưa được xác minh và chưa dùng để đăng nhập hoặc khôi phục tài khoản.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )
                    uiState.linkedEmails.forEach { email ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.surfaceHigh)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AlternateEmail,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = email,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { onAction(SettingsAction.RemoveLinkedEmail(email)) }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Xóa $email", tint = colors.error)
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    OutlinedTextField(
                        value = newEmailInput,
                        onValueChange = { newEmailInput = it },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        isError = newEmailInput.isNotEmpty() && emailError != null,
                        supportingText = {
                            if (newEmailInput.isNotEmpty() && emailError != null) Text(emailError)
                        },
                        placeholder = { Text("Thêm email phụ...", color = colors.textTertiary) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { onAction(SettingsAction.DismissLinkedEmailsDialog) }) {
                    Text("Đóng", color = colors.textSecondary)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (emailError == null) {
                            onAction(SettingsAction.AddLinkedEmail(newEmailInput.trim()))
                            newEmailInput = ""
                        }
                    },
                    enabled = emailError == null
                ) {
                    Text("Thêm", color = if (emailError == null) colors.primary else colors.textTertiary, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (uiState.showChangePasswordDialog) {
        // Giữ nội dung đã gõ khi xoay màn
        var oldPassword by rememberSaveable { mutableStateOf("") }
        var newPassword by rememberSaveable { mutableStateOf("") }
        var confirmPassword by rememberSaveable { mutableStateOf("") }
        // Cùng luật với Đăng ký (AuthValidators): ≥ 8 ký tự, có cả chữ và số
        val canSave = !uiState.isChangingPassword && oldPassword.isNotBlank() && AuthValidators.validatePassword(newPassword) == null && newPassword == confirmPassword

        AlertDialog(
            onDismissRequest = { onAction(SettingsAction.DismissChangePasswordDialog) },
            containerColor = colors.surface,
            title = {
                Text(
                    text = "Đổi mật khẩu",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = colors.textPrimary
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = oldPassword,
                        onValueChange = { oldPassword = it },
                        enabled = !uiState.isChangingPassword,
                        label = { Text("Mật khẩu hiện tại") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newPassword,
                        onValueChange = { newPassword = it },
                        enabled = !uiState.isChangingPassword,
                        label = { Text("Mật khẩu mới (≥ 8 ký tự, có chữ và số)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = confirmPassword,
                        onValueChange = { confirmPassword = it },
                        enabled = !uiState.isChangingPassword,
                        label = { Text("Xác nhận mật khẩu mới") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        isError = confirmPassword.isNotEmpty() && confirmPassword != newPassword,
                        modifier = Modifier.fillMaxWidth()
                    )
                    uiState.changePasswordError?.let { message ->
                        Text(message, color = colors.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !uiState.isChangingPassword,
                    onClick = { onAction(SettingsAction.DismissChangePasswordDialog) }
                ) {
                    Text("Huỷ", color = colors.textSecondary)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { onAction(SettingsAction.ConfirmChangePassword(oldPassword, newPassword)) },
                    enabled = canSave
                ) {
                    Text(if (uiState.isChangingPassword) "Đang lưu…" else "Lưu", color = if (canSave) colors.primary else colors.textTertiary, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (uiState.showPrivacyPolicy) {
        PrivacyPolicyDialog(onDismiss = { onAction(SettingsAction.DismissPrivacyPolicy) })
    }

    if (uiState.showLogoutDialog) {
        if (uiState.unsentCount != 0 || uiState.tripCount != 0) {
            LogoutUnsentDialog(
                unsentCount = uiState.unsentCount,
                tripCount = uiState.tripCount,
                pendingDeletes = uiState.logoutPendingDeletes,
                onWait = { onAction(SettingsAction.WaitForUnsent) },
                onDropAndLogout = { onAction(SettingsAction.ConfirmLogout) }
            )
        } else {
            LogoutConfirmDialog(
                pendingSends = uiState.logoutPendingSends,
                pendingDeletes = uiState.logoutPendingDeletes,
                onDismiss = { onAction(SettingsAction.DismissLogoutDialog) },
                onConfirm = { onAction(SettingsAction.ConfirmLogout) }
            )
        }
    }

    if (uiState.ownedTrips.isNotEmpty()) {
        OwnedTripsDialog(
            trips = uiState.ownedTrips,
            onOpen = { onAction(SettingsAction.OpenOwnedTrip(it)) },
            onDismiss = { onAction(SettingsAction.DismissOwnedTrips) }
        )
    }

    if (uiState.showDeleteAccountDialog) {
        DeleteAccountConfirmDialog(
            confirmInput = uiState.deleteConfirmTextInput,
            isConfirmEnabled = uiState.isDeleteConfirmEnabled,
            reauthMethod = uiState.deleteReauthMethod,
            password = uiState.deletePasswordInput,
            isDeleting = uiState.isDeletingAccount,
            error = uiState.deleteAccountError,
            onInputChange = { onAction(SettingsAction.ChangeDeleteConfirmText(it)) },
            onPasswordChange = { onAction(SettingsAction.ChangeDeletePassword(it)) },
            onDismiss = { onAction(SettingsAction.DismissDeleteAccountDialog) },
            onConfirm = { onAction(SettingsAction.ConfirmDeleteAccount) }
        )
    }
}

@Composable
private fun SettingsGroup(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(spacing.xs)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 14.5.sp
            ),
            color = colors.textPrimary,
            modifier = Modifier.padding(start = spacing.sm, bottom = 2.dp)
        )

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = colors.surfaceHigh.copy(alpha = 0.75f),
            border = BorderStroke(0.8.dp, colors.outline.copy(alpha = 0.25f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                content()
            }
        }
    }
}

@Composable
private fun SettingsItemRow(
    icon: ImageVector,
    title: String,
    trailingText: String? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    iconTint: Color = LokapTheme.colors.textPrimary,
    titleColor: Color = LokapTheme.colors.textPrimary,
    onClick: (() -> Unit)? = null,
    showDivider: Boolean = true,
    /** Có giá trị thì cả dòng là một công tắc (xem [SettingsSwitchRow]). */
    checked: Boolean? = null,
    onCheckedChange: ((Boolean) -> Unit)? = null
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    val largeFont = isLargeFont()
    // Chữ lớn hoặc máy hẹp: giá trị xuống dưới tên mục để tên không bị cắt còn "Giao…"
    val stackTrailing = trailingContent == null && !trailingText.isNullOrBlank() &&
        (largeFont || LokapTheme.windowClass.isNarrow)

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    when {
                        // Gộp tên mục với trạng thái bật/tắt thành một nút Switch cho trợ năng (LK-17)
                        checked != null && onCheckedChange != null -> Modifier.toggleable(
                            value = checked,
                            role = Role.Switch,
                            onValueChange = onCheckedChange
                        )
                        onClick != null -> Modifier.clickable(onClick = onClick)
                        else -> Modifier
                    }
                )
                .padding(horizontal = spacing.md, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(20.dp)
            )

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.sp
                    ),
                    color = titleColor,
                    maxLines = if (largeFont) 2 else 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (stackTrailing) {
                    Text(
                        text = trailingText.orEmpty(),
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp),
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (trailingContent != null) {
                trailingContent()
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (!stackTrailing && !trailingText.isNullOrBlank()) {
                        Text(
                            text = trailingText,
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp),
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                    if (onClick != null) {
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = colors.textTertiary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        if (showDivider) {
            HorizontalDivider(
                color = colors.outline.copy(alpha = 0.12f),
                thickness = 0.6.dp,
                modifier = Modifier.padding(start = 48.dp)
            )
        }
    }
}

/**
 * LK-17: cả dòng là một công tắc mang tên mục (Role.Switch), bấm chỗ nào trên dòng cũng đổi.
 * Switch bên phải chỉ để nhìn (onCheckedChange = null) nên không thành nút riêng không có tên.
 */
@Composable
private fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    showDivider: Boolean = true
) {
    val colors = LokapTheme.colors
    SettingsItemRow(
        icon = icon,
        title = title,
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = colors.primary,
                    uncheckedThumbColor = colors.textSecondary,
                    uncheckedTrackColor = colors.surfaceHigh
                )
            )
        },
        showDivider = showDivider,
        checked = checked,
        onCheckedChange = onCheckedChange
    )
}

/** "Gợi ý địa danh" lưu trên máy (CitySettingsViewModel của feature/city), cùng kiểu dòng công tắc. */
@Composable
private fun PlaceSuggestionSwitchRow() {
    if (LocalInspectionMode.current) {
        SettingsSwitchRow(icon = Icons.Rounded.Place, title = "Gợi ý địa danh", checked = true, onCheckedChange = {})
        return
    }
    val vm: CitySettingsViewModel = hiltViewModel()
    val enabled by vm.suggestPlaces.collectAsStateWithLifecycle()
    SettingsSwitchRow(
        icon = Icons.Rounded.Place,
        title = "Gợi ý địa danh",
        checked = enabled,
        onCheckedChange = { vm.set(it) }
    )
}

@Composable
private fun PermissionStatusBadge(isGranted: Boolean) {
    val colors = LokapTheme.colors
    if (isGranted) {
        Surface(
            shape = CircleShape,
            color = Color(0xFF10B981).copy(alpha = 0.16f),
            modifier = Modifier.size(24.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Đã cấp",
                    tint = Color(0xFF10B981),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    } else {
        Surface(
            shape = CircleShape,
            color = colors.error.copy(alpha = 0.14f),
            modifier = Modifier.size(24.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Chưa cấp",
                    tint = colors.error,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun BlockedUserItemRow(
    user: User,
    onUnblock: () -> Unit
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surfaceHigh)
            .padding(spacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AvatarRing(
            avatarUrl = user.avatarUrl,
            displayName = user.displayName,
            size = 38.dp
        )
        Spacer(modifier = Modifier.width(spacing.sm))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = user.displayName,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                ),
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "@${user.username}",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(
            onClick = onUnblock,
            modifier = Modifier.size(44.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Block,
                contentDescription = "Bỏ chặn",
                tint = colors.primaryText,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/** Dòng cảnh báo trong hộp thoại Đăng xuất (rỗng khi không còn gì dở). */
internal fun logoutPendingNotes(pendingSends: Int, pendingDeletes: Int): List<String> = buildList {
    if (pendingDeletes > 0) add("$pendingDeletes ảnh chưa xoá xong trên máy chủ. Lokap xoá tiếp khi bạn đăng nhập lại tài khoản này.")
    if (pendingSends > 0) add("$pendingSends ảnh chưa gửi sẽ bị huỷ.")
}

@Composable
private fun LogoutConfirmDialog(
    pendingSends: Int,
    pendingDeletes: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val colors = LokapTheme.colors
    val notes = logoutPendingNotes(pendingSends, pendingDeletes)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textSecondary,
        title = {
            Text(
                text = "Đăng xuất khỏi Lokap?",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )
        },
        text = if (notes.isEmpty()) null else {
            { Text(notes.joinToString("\n"), style = MaterialTheme.typography.bodyMedium) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "Ở lại", color = colors.textSecondary)
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = "Đăng xuất",
                    color = colors.error,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    )
}

/** Còn ảnh chưa gửi: đăng xuất sẽ xoá bộ nhớ máy nên các ảnh này mất (mục 17). */
@Composable
private fun LogoutUnsentDialog(
    unsentCount: Int?,
    tripCount: Int?,
    pendingDeletes: Int,
    onWait: () -> Unit,
    onDropAndLogout: () -> Unit
) {
    val colors = LokapTheme.colors
    AlertDialog(
        onDismissRequest = onWait,
        containerColor = colors.surface,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textSecondary,
        title = {
            Text(
                text = "Đăng xuất?",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )
        },
        text = { Text((listOf(logoutWarning(unsentCount, tripCount)) + logoutPendingNotes(0, pendingDeletes)).joinToString("\n")) },
        dismissButton = {
            TextButton(onClick = onDropAndLogout) {
                Text(text = "Đăng xuất", color = colors.error)
            }
        },
        confirmButton = {
            TextButton(onClick = onWait) {
                Text(text = "Quay lại", color = colors.primary, fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
private fun OwnedTripsDialog(
    trips: List<vn.nhom2.lokap.domain.collab.TripInfo>,
    onOpen: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LokapTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textSecondary,
        title = { Text("Bạn còn là chủ ${trips.size} album") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text("Vào Thành viên để chuyển quyền chủ hoặc đóng album, rồi xoá tài khoản.")
                trips.forEach { trip ->
                    TextButton(onClick = { onOpen(trip.id) }) { Text(trip.title, color = colors.textPrimary) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Đóng", color = colors.textSecondary) } }
    )
}

@Composable
private fun DeleteAccountConfirmDialog(
    confirmInput: String,
    isConfirmEnabled: Boolean,
    reauthMethod: ReauthMethod,
    password: String,
    isDeleting: Boolean,
    error: String?,
    onInputChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = colors.error,
        unfocusedBorderColor = colors.outline,
        cursorColor = colors.error,
        focusedTextColor = colors.textPrimary,
        unfocusedTextColor = colors.textPrimary
    )

    AlertDialog(
        // Đang xoá thì không đóng được: chờ kết quả (lỗi hiện tại đây, xong thì về màn Đăng nhập)
        onDismissRequest = { if (!isDeleting) onDismiss() },
        containerColor = colors.surface,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textSecondary,
        title = {
            Text(
                text = "Xoá tài khoản vĩnh viễn?",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = colors.error
            )
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = "Xoá vĩnh viễn, không khôi phục được.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )

                Spacer(modifier = Modifier.height(spacing.md))

                Text(
                    text = "Nhập XOÁ để xác nhận",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )

                Spacer(modifier = Modifier.height(spacing.xs))

                OutlinedTextField(
                    value = confirmInput,
                    onValueChange = onInputChange,
                    enabled = !isDeleting,
                    singleLine = true,
                    placeholder = {
                        Text(text = "XOÁ", color = colors.textTertiary)
                    },
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(spacing.md))

                when (reauthMethod) {
                    ReauthMethod.PASSWORD -> OutlinedTextField(
                        value = password,
                        onValueChange = onPasswordChange,
                        enabled = !isDeleting,
                        singleLine = true,
                        label = { Text("Mật khẩu") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    ReauthMethod.GOOGLE -> Text(
                        text = "Bấm Xoá rồi chọn lại tài khoản Google của bạn",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )
                }

                if (error != null) {
                    Spacer(modifier = Modifier.height(spacing.xs))
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.error
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isDeleting) {
                Text(text = "Huỷ", color = if (isDeleting) colors.textTertiary else colors.textSecondary)
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = isConfirmEnabled
            ) {
                if (isDeleting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = colors.error
                    )
                    Spacer(modifier = Modifier.width(spacing.xs))
                }
                Text(
                    text = if (isDeleting) "Đang xoá…" else "Xoá vĩnh viễn",
                    color = if (isConfirmEnabled || isDeleting) colors.error else colors.textTertiary,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    )
}

@Preview(name = "Cài đặt", showBackground = true)
@Composable
private fun SettingsScreenPreview() {
    LokapTheme {
        SettingsScreen(uiState = SettingsUiState(), onAction = {})
    }
}

@LokapAdaptivePreviews
@Composable
private fun SettingsScreenAdaptivePreview() {
    LokapTheme {
        SettingsScreen(uiState = SettingsUiState(), onAction = {})
    }
}

private fun hasPostNotificationsPermission(context: Context): Boolean {
    return vn.nhom2.lokap.core.permissions.NotificationPermission.isGranted(context)
}

private fun openAppNotificationSettings(context: Context) {
    val intent = Intent().apply {
        action = Settings.ACTION_APP_NOTIFICATION_SETTINGS
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching {
        context.startActivity(intent)
    }.onFailure {
        val fallback = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(fallback) }
    }
}

private fun resolveAppVersion(context: Context): String {
    val fromBuildConfig = runCatching {
        val clazz = Class.forName("vn.nhom2.lokap.BuildConfig")
        val vName = clazz.getField("VERSION_NAME").get(null) as? String
        val vCode = clazz.getField("VERSION_CODE").get(null) as? Number
        if (!vName.isNullOrBlank()) {
            if (vCode != null) "$vName ($vCode)" else vName
        } else {
            null
        }
    }.getOrNull()

    if (fromBuildConfig != null) return fromBuildConfig

    return runCatching {
        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(0)
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }
        val versionName = pkgInfo.versionName ?: "1.0.0"
        val versionCode = PackageInfoCompat.getLongVersionCode(pkgInfo)
        "$versionName ($versionCode)"
    }.getOrDefault("1.0.0 (1)")
}
