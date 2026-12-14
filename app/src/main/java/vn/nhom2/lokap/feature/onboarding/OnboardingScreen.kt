package vn.nhom2.lokap.feature.onboarding

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.*
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import vn.nhom2.lokap.core.designsystem.adaptive.CardMaxWidth
import vn.nhom2.lokap.core.designsystem.adaptive.FormMaxWidth
import vn.nhom2.lokap.core.designsystem.adaptive.LokapAdaptivePreviews
import vn.nhom2.lokap.core.designsystem.adaptive.centeredMaxWidth
import vn.nhom2.lokap.core.designsystem.adaptive.isLargeFont
import vn.nhom2.lokap.core.designsystem.component.*
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.feature.auth.LoginRoute
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
fun NavGraphBuilder.onboardingScreen(navController: NavController) {
    composable<OnboardingRoute> {
        OnboardingRoute(
            onNavigateToLogin = {
                navController.navigate(LoginRoute) {
                    popUpTo(OnboardingRoute) { inclusive = true }
                    launchSingleTop = true
                }
            }
        )
    }
}

@Composable
fun OnboardingRoute(
    onNavigateToLogin: () -> Unit,
    viewModel: OnboardingViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    fun syncPermissions() {
        val cameraGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        val fineGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val notificationGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        viewModel.onAction(
            OnboardingAction.SyncPermissionState(
                cameraGranted = cameraGranted,
                fineLocationGranted = fineGranted,
                coarseLocationGranted = coarseGranted,
                notificationGranted = notificationGranted
            )
        )
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                syncPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val activity = context.findActivity()

        if (results.containsKey(Manifest.permission.CAMERA)) {
            val granted = results[Manifest.permission.CAMERA] == true
            val rationale = activity?.let {
                ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.CAMERA)
            } ?: false
            viewModel.onAction(OnboardingAction.CameraPermissionResult(granted, rationale))
        }

        if (results.containsKey(Manifest.permission.ACCESS_FINE_LOCATION) ||
            results.containsKey(Manifest.permission.ACCESS_COARSE_LOCATION)
        ) {
            val fine = results[Manifest.permission.ACCESS_FINE_LOCATION] == true
            val coarse = results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
            val rationale = activity?.let {
                ActivityCompat.shouldShowRequestPermissionRationale(
                    it,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            } ?: false
            viewModel.onAction(OnboardingAction.LocationPermissionResult(fine, coarse, rationale))
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            results.containsKey(Manifest.permission.POST_NOTIFICATIONS)
        ) {
            val granted = results[Manifest.permission.POST_NOTIFICATIONS] == true
            val rationale = activity?.let {
                ActivityCompat.shouldShowRequestPermissionRationale(
                    it,
                    Manifest.permission.POST_NOTIFICATIONS
                )
            } ?: false
            viewModel.onAction(OnboardingAction.NotificationPermissionResult(granted, rationale))
        }
    }

    LaunchedEffect(Unit) {
        viewModel.effect.collect { effect ->
            when (effect) {
                OnboardingEffect.NavigateToLogin -> onNavigateToLogin()
            }
        }
    }

    OnboardingScreen(
        uiState = uiState,
        onAction = viewModel::onAction,
        onRequestCamera = {
            permissionsLauncher.launch(arrayOf(Manifest.permission.CAMERA))
        },
        onRequestLocation = {
            permissionsLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        },
        onRequestNotification = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                vn.nhom2.lokap.core.permissions.NotificationPermission.markRequested(context)
                permissionsLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
            } else {
                viewModel.onAction(
                    OnboardingAction.NotificationPermissionResult(
                        granted = true,
                        shouldShowRationale = false
                    )
                )
            }
        },
        onOpenAppSettings = {
            context.openAppSettings()
        }
    )
}

@Composable
fun OnboardingScreen(
    uiState: OnboardingUiState,
    onAction: (OnboardingAction) -> Unit,
    onRequestCamera: () -> Unit,
    onRequestLocation: () -> Unit,
    onRequestNotification: () -> Unit,
    onOpenAppSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(LokapTheme.colors.background)
            .safeDrawingPadding()
            .padding(horizontal = LokapTheme.spacing.lg, vertical = LokapTheme.spacing.md),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LokapLogo(
            size = 36.dp,
            showText = true,
            modifier = Modifier.align(Alignment.Start)
        )

        // Phần giữa cuộn được: máy 320dp, chữ lớn vẫn thấy đủ 3 quyền; còn chỗ thì căn giữa
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            PermissionsPage(
                uiState = uiState,
                onRequestCamera = onRequestCamera,
                onRequestLocation = onRequestLocation,
                onRequestNotification = onRequestNotification,
                onOpenAppSettings = onOpenAppSettings
            )
        }

        PinkButton(
            text = "Bắt đầu",
            onClick = { onAction(OnboardingAction.StartClicked) },
            enabled = uiState.canStart,
            loading = uiState.isSubmitting,
            modifier = Modifier
                .widthIn(max = FormMaxWidth)
                .fillMaxWidth()
        )
    }
}

/** Một quyền trên màn: icon, tên, trạng thái và việc xin quyền khi chưa bị từ chối. */
private class PermissionEntry(
    val icon: ImageVector,
    val title: String,
    val status: PermissionStatus,
    val onRequest: () -> Unit
)

@Composable
private fun PermissionsPage(
    uiState: OnboardingUiState,
    onRequestCamera: () -> Unit,
    onRequestLocation: () -> Unit,
    onRequestNotification: () -> Unit,
    onOpenAppSettings: () -> Unit
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    val wc = LokapTheme.windowClass
    // Máy hẹp, chữ lớn: 3 thẻ vuông không đủ chỗ cho tên quyền nên xếp thành 3 hàng
    val useList = wc.isNarrow || isLargeFont()
    val permissionEntries = listOf(
        PermissionEntry(Icons.Filled.CameraAlt, "Camera", uiState.cameraStatus, onRequestCamera),
        PermissionEntry(Icons.Filled.LocationOn, "Vị trí", uiState.locationStatus, onRequestLocation),
        PermissionEntry(Icons.Filled.Notifications, "Thông báo", uiState.notificationStatus, onRequestNotification)
    )
    // Bị từ chối hẳn thì mở cài đặt app, còn lại hỏi quyền
    val onEntryClick: (PermissionEntry) -> Unit = { entry ->
        if (entry.status == PermissionStatus.DENIED) onOpenAppSettings() else entry.onRequest()
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = spacing.md),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Cấp quyền để bắt đầu",
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
            color = colors.textPrimary,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(spacing.xs))
        Text(
            text = "Chụp khoảnh khắc tức thì, ghim lên bản đồ và nhận tin từ bạn bè.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = spacing.md)
        )
        Spacer(modifier = Modifier.height(spacing.xl))

        if (useList) {
            Column(
                modifier = Modifier.centeredMaxWidth(FormMaxWidth),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                permissionEntries.forEach { entry ->
                    PermissionRow(
                        icon = entry.icon,
                        title = entry.title,
                        isGranted = entry.status == PermissionStatus.GRANTED,
                        isDenied = entry.status == PermissionStatus.DENIED,
                        onClick = { onEntryClick(entry) }
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier.centeredMaxWidth(CardMaxWidth),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                permissionEntries.forEach { entry ->
                    PermissionMinimalCard(
                        icon = entry.icon,
                        title = entry.title,
                        isGranted = entry.status == PermissionStatus.GRANTED,
                        isDenied = entry.status == PermissionStatus.DENIED,
                        onClick = { onEntryClick(entry) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

/** Câu TalkBack đọc cho một quyền: tên + trạng thái, đọc một lần. */
private fun permissionStatusText(title: String, isGranted: Boolean, isDenied: Boolean): String = when {
    isGranted -> "$title, đã cấp"
    isDenied -> "$title, bị từ chối, bấm để mở cài đặt"
    else -> "$title, chưa cấp, bấm để cấp quyền"
}

@Composable
private fun PermissionMinimalCard(
    icon: ImageVector,
    title: String,
    isGranted: Boolean,
    isDenied: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LokapTheme.colors
    val primaryColor = colors.primary
    val statusAccessibilityText = permissionStatusText(title, isGranted, isDenied)

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = colors.surface,
        border = BorderStroke(
            width = if (isGranted) 2.dp else 1.dp,
            color = if (isGranted) primaryColor else colors.outline.copy(alpha = 0.25f)
        ),
        shadowElevation = if (isGranted) 3.dp else 1.dp,
        modifier = modifier
            .aspectRatio(0.95f)
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onClick)
            // Gộp cả ô thành một mục để TalkBack chỉ đọc tên + trạng thái một lần
            // (không có dòng này sẽ đọc "Camera, Camera, Đã cấp")
            .clearAndSetSemantics {
                role = Role.Button
                contentDescription = statusAccessibilityText
            }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp)
        ) {

            PermissionStatusDot(
                isGranted = isGranted,
                modifier = Modifier.align(Alignment.TopEnd)
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(if (isGranted) colors.primarySoft else colors.surfaceHigh),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (isGranted) colors.onPrimarySoft else colors.textSecondary,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = title,
                    color = if (isGranted) colors.textPrimary else colors.textSecondary,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 13.5.sp,
                        fontWeight = if (isGranted) FontWeight.Bold else FontWeight.SemiBold
                    ),
                    maxLines = 1,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

/** Một quyền dạng hàng (máy hẹp, chữ lớn): icon 32dp, tên tối đa 2 dòng, chấm trạng thái. */
@Composable
private fun PermissionRow(
    icon: ImageVector,
    title: String,
    isGranted: Boolean,
    isDenied: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LokapTheme.colors
    val primaryColor = colors.primary
    val statusAccessibilityText = permissionStatusText(title, isGranted, isDenied)

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = colors.surface,
        border = BorderStroke(
            width = if (isGranted) 2.dp else 1.dp,
            color = if (isGranted) primaryColor else colors.outline.copy(alpha = 0.25f)
        ),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            // Như thẻ: TalkBack đọc tên + trạng thái một lần
            .clearAndSetSemantics {
                role = Role.Button
                contentDescription = statusAccessibilityText
            }
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 56.dp)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isGranted) primaryColor else colors.textPrimary.copy(alpha = 0.85f),
                modifier = Modifier.size(32.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (isGranted) FontWeight.ExtraBold else FontWeight.Bold,
                color = if (isGranted) colors.textPrimary else colors.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            PermissionStatusDot(isGranted = isGranted)
        }
    }
}

/** Chấm trạng thái 24dp: ✓ đã cấp, ✕ chưa cấp. */
@Composable
private fun PermissionStatusDot(isGranted: Boolean, modifier: Modifier = Modifier) {
    val colors = LokapTheme.colors
    val primaryColor = colors.primary

    Box(
        modifier = modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(if (isGranted) primaryColor else colors.surfaceHigh)
            .border(
                width = 0.5.dp,
                color = if (isGranted) primaryColor else colors.outline.copy(alpha = 0.35f),
                shape = CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (isGranted) Icons.Filled.Check else Icons.Filled.Close,
            contentDescription = if (isGranted) "Đã cấp" else "Chưa cấp",
            tint = if (isGranted) colors.buttonText else colors.textSecondary.copy(alpha = 0.7f),
            modifier = Modifier.size(16.dp)
        )
    }
}

private fun Context.findActivity(): Activity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

private fun Context.openAppSettings() {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", packageName, null)
    ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    startActivity(intent)
}

@Preview(showBackground = true, name = "Onboarding - Permissions Mixed & Coarse")
@Composable
private fun OnboardingPermissionsPreview() {
    LokapTheme {
        OnboardingScreen(
            uiState = OnboardingUiState(
                cameraStatus = PermissionStatus.GRANTED,
                locationStatus = PermissionStatus.GRANTED,
                locationAccuracy = LocationAccuracyState.COARSE_ONLY,
                notificationStatus = PermissionStatus.DENIED
            ),
            onAction = {},
            onRequestCamera = {},
            onRequestLocation = {},
            onRequestNotification = {},
            onOpenAppSettings = {}
        )
    }
}

@LokapAdaptivePreviews
@Composable
private fun OnboardingAdaptivePreview() {
    LokapTheme {
        OnboardingScreen(
            uiState = OnboardingUiState(
                cameraStatus = PermissionStatus.GRANTED,
                notificationStatus = PermissionStatus.DENIED
            ),
            onAction = {},
            onRequestCamera = {},
            onRequestLocation = {},
            onRequestNotification = {},
            onOpenAppSettings = {}
        )
    }
}
