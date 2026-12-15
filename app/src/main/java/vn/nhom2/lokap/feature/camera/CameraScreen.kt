package vn.nhom2.lokap.feature.camera

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Size
import android.view.Surface
import android.view.View
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalZeroShutterLag
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview as CameraXPreview
import androidx.camera.core.UseCase
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import vn.nhom2.lokap.core.designsystem.adaptive.CardMaxWidth
import vn.nhom2.lokap.core.designsystem.adaptive.FormMaxWidth
import vn.nhom2.lokap.core.designsystem.adaptive.LocalTabBarSpace
import vn.nhom2.lokap.core.designsystem.adaptive.LokapAdaptivePreviews
import vn.nhom2.lokap.core.designsystem.adaptive.isLargeFont
import vn.nhom2.lokap.core.designsystem.component.*
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.core.designsystem.theme.regionGradient
import vn.nhom2.lokap.core.image.PhotoColorFilter
import vn.nhom2.lokap.core.navigation.rememberEntrySettled
import vn.nhom2.lokap.R
@Composable
fun CameraRoute(
    onNavigateToComposer: (String) -> Unit,
    onNavigateToFeed: () -> Unit,
    onNavigateToMap: () -> Unit,
    onNavigateToFriends: () -> Unit,
    onNavigateToInbox: () -> Unit,
    onNavigateToProfile: (String?) -> Unit,
    modifier: Modifier = Modifier,
    /** Mở từ đoạn chat: người nhận ảnh gửi riêng, hiện trên màn chụp trước khi bấm chụp. */
    directRecipient: CameraRecipient? = null,
    viewModel: CameraViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel, directRecipient) {
        directRecipient?.let { viewModel.initDirectRecipient(it.id, it.name) }
    }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var captureTriggerTick by remember { mutableIntStateOf(0) }

    fun shouldShowRationale(): Boolean = context.findActivity()?.let {
        ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.CAMERA)
    } ?: false

    val rationaleBeforeRequest = remember { booleanArrayOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        viewModel.onAction(
            CameraAction.OnPermissionResult(
                isGranted = isGranted,
                shouldShowRationale = shouldShowRationale(),
                shouldShowRationaleBefore = rationaleBeforeRequest[0]
            )
        )
    }

    val galleryPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted -> viewModel.onAction(CameraAction.OnGalleryPermissionResult(granted)) }

    fun requestCameraPermission() {
        rationaleBeforeRequest[0] = shouldShowRationale()
        permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED
                if (granted) {
                    viewModel.onAction(CameraAction.OnSyncPermissionGranted)
                } else if (viewModel.uiState.value.permission == CameraPermissionState.NOT_REQUESTED) {

                    requestCameraPermission()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                CameraEffect.LaunchPermissionRequest -> {
                    requestCameraPermission()
                }

                CameraEffect.OpenAppSettings -> {
                    val intent = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null)
                    ).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                }

                CameraEffect.TriggerCapture -> {
                    captureTriggerTick++
                }

                CameraEffect.RequestGalleryWritePermission -> {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                        galleryPermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    } else {
                        viewModel.onAction(CameraAction.OnGalleryPermissionResult(true))
                    }
                }

                is CameraEffect.ShowMessage -> Toast.makeText(context, effect.message, Toast.LENGTH_LONG).show()

                is CameraEffect.NavigateToComposer -> onNavigateToComposer(effect.imagePath)
                CameraEffect.NavigateToFeed -> onNavigateToFeed()
                CameraEffect.NavigateToMap -> onNavigateToMap()
                CameraEffect.NavigateToFriends -> onNavigateToFriends()
                CameraEffect.NavigateToInbox -> onNavigateToInbox()
                is CameraEffect.NavigateToProfile -> onNavigateToProfile(effect.userId)
            }
        }
    }

    CameraScreen(
        state = state,
        onAction = viewModel::onAction,
        onNavigateToTab = { tab ->
            when (tab) {
                MainTab.FEED -> onNavigateToFeed()
                MainTab.MAP -> onNavigateToMap()
                MainTab.CAMERA -> Unit
                MainTab.INBOX -> onNavigateToInbox()
                MainTab.PROFILE -> onNavigateToProfile(null)
            }
        },
        captureTriggerTick = captureTriggerTick,
        modifier = modifier
    )
}

@Composable
fun CameraScreen(
    state: CameraUiState,
    onAction: (CameraAction) -> Unit,
    modifier: Modifier = Modifier,
    onNavigateToTab: (MainTab) -> Unit = {},
    captureTriggerTick: Int = 0
) {
    val colors = LokapTheme.colors
    val wc = LokapTheme.windowClass
    val density = LocalDensity.current
    // Máy hẹp hoặc màn thấp: nút chụp 80dp cho vừa chỗ
    val shutterSize = if (wc.widthDp <= 340f || wc.isShort) 80.dp else 96.dp
    // Điện thoại ngang: nút chụp ở cột phải nên vòng bộ lọc mở sang trái
    val arc = if (wc.isShort) FilterArc.Left else FilterArc.Up
    val safeTopPx = WindowInsets.safeDrawing.getTop(density)
    var accumulatedDragY by remember { mutableFloatStateOf(0f) }

    // Tâm nút chụp trong toạ độ của Box gốc: vòng bộ lọc vẽ quanh điểm này
    var rootCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var rootSize by remember { mutableStateOf(IntSize.Zero) }
    var shutterCenter by remember { mutableStateOf(Offset.Zero) }
    val onShutterPositioned: (LayoutCoordinates) -> Unit = { coords ->
        val root = rootCoords
        if (root != null && root.isAttached && coords.isAttached) {
            shutterCenter = root.localPositionOf(
                coords,
                Offset(coords.size.width / 2f, coords.size.height / 2f)
            )
        }
    }

    // Vuốt lên sang Feed. Ngưỡng 30dp: 90px cũ ở 480dpi = 30dp, giữ đúng cảm giác vuốt cũ
    val swipeUpToFeed = Modifier.pointerInput(Unit) {
        val thresholdPx = 30.dp.toPx()
        detectVerticalDragGestures(
            onDragStart = { accumulatedDragY = 0f },
            onVerticalDrag = { change, dragAmount ->
                change.consume()
                accumulatedDragY += dragAmount
            },
            onDragEnd = {
                if (accumulatedDragY < -thresholdPx) {
                    onAction(CameraAction.OnSwipeUpToFeed)
                }
                accumulatedDragY = 0f
            }
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .onGloballyPositioned { rootCoords = it }
            .onSizeChanged { rootSize = it }
    ) {
        if (wc.isShort) {
            CameraLandscapeContent(
                state = state,
                onAction = onAction,
                captureTriggerTick = captureTriggerTick,
                shutterSize = shutterSize,
                onShutterPositioned = onShutterPositioned,
                modifier = swipeUpToFeed
            )
        } else {
            CameraPortraitContent(
                state = state,
                onAction = onAction,
                captureTriggerTick = captureTriggerTick,
                shutterSize = shutterSize,
                onShutterPositioned = onShutterPositioned,
                modifier = swipeUpToFeed
            )
        }

        val (ringItemDp, ringRadiusDp) = with(density) {
            filterRingDp(
                arc = arc,
                width = rootSize.width.toDp().value,
                height = rootSize.height.toDp().value,
                centerX = shutterCenter.x.toDp().value,
                centerY = shutterCenter.y.toDp().value,
                safeTop = safeTopPx.toDp().value,
                shutter = shutterSize.value
            )
        }
        FilterRingOverlay(
            open = state.isFilterPickerOpen,
            selected = state.selectedFilter,
            hovered = state.hoveredFilter,
            center = shutterCenter,
            radius = ringRadiusDp.dp,
            itemSize = ringItemDp.dp,
            arc = arc
        )
    }
}

/**
 * Cỡ nút và bán kính vòng bộ lọc (dp, theo thứ tự) để vòng và nhãn không ra khỏi màn.
 * [width], [height]: cỡ Box gốc; [centerX], [centerY]: tâm nút chụp; [safeTop]: thanh trạng thái (dp).
 */
private fun filterRingDp(
    arc: FilterArc,
    width: Float,
    height: Float,
    centerX: Float,
    centerY: Float,
    safeTop: Float,
    shutter: Float
): Pair<Float, Float> {
    val item = FilterRing.itemSizeFor(minOf(width, height))
    val radius = when (arc) {
        // Hai đầu cung vừa bề ngang; phía trên còn chỗ cho nhãn (54dp) và khoảng cách 14dp
        FilterArc.Up -> minOf(
            FilterRing.radiusFor(2f * minOf(centerX, width - centerX), item),
            centerY - 54f - 14f - item / 2f
        )
        // Nút đầu (thẳng trên) và nút cuối (thẳng dưới) cách mép 8dp
        FilterArc.Left -> minOf(
            FilterRing.Radius.value,
            centerY - safeTop - item / 2f - 8f,
            height - centerY - item / 2f - 8f
        )
    }
    // Chưa đo xong (cỡ 0): vẫn giữ các nút nằm ngoài nút chụp
    return item to radius.coerceAtLeast(shutter / 2f + item / 2f)
}

/** Màn dọc: thanh trên, khung vuông theo chỗ còn lại, hàng nút, chỗ cho thanh tab. */
@Composable
private fun CameraPortraitContent(
    state: CameraUiState,
    onAction: (CameraAction) -> Unit,
    captureTriggerTick: Int,
    shutterSize: Dp,
    onShutterPositioned: (LayoutCoordinates) -> Unit,
    modifier: Modifier = Modifier
) {
    val spacing = LokapTheme.spacing

    // SpaceBetween như cũ: chỗ dư chia đều giữa thanh trên, khung, hàng nút và chỗ thanh tab
    Column(
        modifier = modifier
            .fillMaxSize()
            .systemBarsPadding(),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Chụp gửi riêng: người nhận nằm ngay dưới thanh trên (cùng một khối với thanh trên trong SpaceBetween)
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CameraTopBar(
                state = state,
                onAction = onAction,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.lg, vertical = spacing.sm)
            )
            state.directRecipient?.let { recipient ->
                DirectRecipientBanner(
                    recipient = recipient,
                    modifier = Modifier.padding(start = spacing.lg, end = spacing.lg, bottom = spacing.sm)
                )
            }
        }

        // Khung = min(bề rộng − 32dp, chiều cao còn lại), không quá 560dp
        CameraFrame(
            state = state,
            onAction = onAction,
            captureTriggerTick = captureTriggerTick,
            modifier = Modifier
                .weight(1f, fill = false)
                .padding(horizontal = spacing.lg)
                .widthIn(max = CardMaxWidth)
                .aspectRatio(1f, matchHeightConstraintsFirst = true)
        )

        CameraControlsBar(
            state = state,
            onAction = onAction,
            shutterSize = shutterSize,
            onShutterPositioned = onShutterPositioned,
            modifier = Modifier
                .widthIn(max = FormMaxWidth)
                .fillMaxWidth()
                .padding(horizontal = spacing.lg)
        )

        // Chừa chỗ cho thanh tab dưới (0 khi có rail); thanh hệ thống đã nằm trong systemBarsPadding
        Spacer(modifier = Modifier.height(LocalTabBarSpace.current))
    }
}

/** Điện thoại ngang: avatar + logo bên trái, khung ở giữa, cột nút bên phải. */
@Composable
private fun CameraLandscapeContent(
    state: CameraUiState,
    onAction: (CameraAction) -> Unit,
    captureTriggerTick: Int,
    shutterSize: Dp,
    onShutterPositioned: (LayoutCoordinates) -> Unit,
    modifier: Modifier = Modifier
) {
    val spacing = LokapTheme.spacing

    Row(
        modifier = modifier
            .fillMaxSize()
            .safeDrawingPadding()
    ) {
        Column(
            modifier = Modifier
                .width(72.dp)
                .fillMaxHeight()
                .padding(vertical = spacing.sm),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(spacing.md)
        ) {
            AvatarRing(
                avatarUrl = state.me.avatarUrl,
                displayName = state.me.displayName,
                size = 52.dp,
                hasNewPost = true,
                onClick = { onAction(CameraAction.OnProfileClick) }
            )
            LokapLogo(size = 34.dp, showText = false)
        }

        // Khung ở giữa; chụp gửi riêng thì người nhận nằm ngay trên khung
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(spacing.sm),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(spacing.sm, Alignment.CenterVertically)
        ) {
            state.directRecipient?.let { recipient -> DirectRecipientBanner(recipient = recipient) }
            CameraFrame(
                state = state,
                onAction = onAction,
                captureTriggerTick = captureTriggerTick,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .widthIn(max = CardMaxWidth)
                    .aspectRatio(1f)
            )
        }

        Column(
            modifier = Modifier
                .width(120.dp)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.SpaceEvenly,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            FlashButton(state = state, onAction = onAction)
            CameraShutter(
                state = state,
                onAction = onAction,
                size = shutterSize,
                arc = FilterArc.Left,
                onPositioned = onShutterPositioned
            )
            FlipLensButton(state = state, onAction = onAction)
        }
    }
}

/** Khung vuông: xin quyền, báo lỗi hoặc ô xem trước camera, kèm lớp "Đang xử lý ảnh…". */
@Composable
private fun CameraFrame(
    state: CameraUiState,
    onAction: (CameraAction) -> Unit,
    captureTriggerTick: Int,
    modifier: Modifier = Modifier
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    val shapes = LokapTheme.shapes

    Box(
        modifier = modifier
            .clip(shapes.cameraFrame)
            .background(colors.surface)
            .border(1.5.dp, colors.outline, shapes.cameraFrame),
        contentAlignment = Alignment.Center
    ) {
        when {
            state.permission != CameraPermissionState.GRANTED -> {
                PermissionPromptContent(
                    permissionState = state.permission,
                    onRequestPermission = { onAction(CameraAction.OnRequestPermissionClick) },
                    onOpenSettings = { onAction(CameraAction.OnOpenSettingsClick) }
                )
            }

            state.cameraError != null -> {
                // Chữ lớn, khung nhỏ: thẻ lỗi cuộn trong khung; vừa khung thì tắt cuộn để vuốt lên vẫn sang Feed
                val scroll = rememberScrollState()
                ErrorState(
                    message = state.cameraError,
                    onRetry = { onAction(CameraAction.OnRetryCamera) },
                    modifier = Modifier
                        .verticalScroll(scroll, enabled = scroll.maxValue > 0)
                        .padding(spacing.lg)
                )
            }

            else -> {
                CameraPreviewViewport(
                    state = state,
                    previewFilter = state.previewFilter,
                    captureTriggerTick = captureTriggerTick,
                    onDoubleTapFlip = { onAction(CameraAction.OnToggleLens) },
                    onZoomChange = { onAction(CameraAction.OnZoomChange(it)) },
                    onPhotoSaved = { onAction(CameraAction.OnPhotoSaved(it)) },
                    onCameraError = { onAction(CameraAction.OnCameraError(it)) }
                )
            }
        }

        if (state.isCapturing) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.background.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(spacing.sm)
                ) {
                    CircularProgressIndicator(color = colors.primary)
                    Text(
                        text = "Đang xử lý ảnh…",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.textPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun CameraTopBar(
    state: CameraUiState,
    onAction: (CameraAction) -> Unit,
    modifier: Modifier = Modifier
) {
    // Bản đồ và Hộp thư đã có ở thanh điều hướng dưới: phía trên chỉ giữ avatar + logo ở giữa
    Box(
        modifier = modifier.heightIn(min = 52.dp),
        contentAlignment = Alignment.Center
    ) {
        AvatarRing(
            avatarUrl = state.me.avatarUrl,
            displayName = state.me.displayName,
            modifier = Modifier.align(Alignment.CenterStart),
            size = 52.dp,
            hasNewPost = true,
            onClick = { onAction(CameraAction.OnProfileClick) }
        )

        // Chữ lớn: bỏ chữ "Lokap" để logo không đè avatar
        LokapLogo(
            modifier = Modifier.align(Alignment.Center),
            size = 34.dp,
            showText = !isLargeFont()
        )
    }
}

/**
 * Người nhận khi chụp từ đoạn chat: tên đầy đủ (xuống dòng khi chữ lớn, không cắt) và @username,
 * để biết ảnh sẽ đi đến ai ngay từ trước khi chụp.
 */
@Composable
private fun DirectRecipientBanner(
    recipient: CameraRecipient,
    modifier: Modifier = Modifier
) {
    val colors = LokapTheme.colors
    val shape = LokapTheme.shapes.card
    DirectRecipientLabel(
        name = recipient.name,
        username = recipient.username,
        textStyle = MaterialTheme.typography.titleSmall,
        modifier = modifier
            .widthIn(max = FormMaxWidth)
            .clip(shape)
            .background(colors.surfaceHigh)
            .border(1.dp, colors.primary, shape)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    )
}

/** Hàng nút ở màn dọc: flash, nút chụp (vòng bộ lọc mở lên trên), lật máy ảnh. */
@Composable
private fun CameraControlsBar(
    state: CameraUiState,
    onAction: (CameraAction) -> Unit,
    shutterSize: Dp,
    onShutterPositioned: (LayoutCoordinates) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        FlashButton(state = state, onAction = onAction)
        CameraShutter(
            state = state,
            onAction = onAction,
            size = shutterSize,
            arc = FilterArc.Up,
            onPositioned = onShutterPositioned
        )
        FlipLensButton(state = state, onAction = onAction)
    }
}

/** Nút flash, lật máy ảnh và nút chụp chỉ bấm được khi camera đã sẵn sàng. */
private val CameraUiState.controlsEnabled: Boolean
    get() = permission == CameraPermissionState.GRANTED && !isCapturing && cameraError == null

/**
 * Nút chụp. Chạm để chụp; nhấn giữ rồi lướt theo cung [arc] để chọn bộ lọc.
 * [onPositioned] báo vị trí nút để vẽ vòng bộ lọc quanh tâm nút.
 */
@Composable
private fun CameraShutter(
    state: CameraUiState,
    onAction: (CameraAction) -> Unit,
    size: Dp,
    arc: FilterArc,
    onPositioned: (LayoutCoordinates) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    // Ngón tay ra khỏi mép nút 8dp mới bắt đầu chọn (nút 96dp: 56dp như cũ)
    val activationPx = with(LocalDensity.current) { (size / 2 + 8.dp).toPx() }
    // Camera chỉ được dựng sau animation chuyển màn: bấm chụp trước đó thì bỏ qua (không đổi giao diện nút),
    // tránh kẹt "Đang xử lý ảnh…" nếu rời màn trước khi camera kịp dựng
    val cameraReady = rememberEntrySettled()
    var lastHover by remember { mutableStateOf<PhotoColorFilter?>(null) }

    ShutterButton(
        onClick = { if (cameraReady) onAction(CameraAction.OnShutterClick) },
        enabled = state.controlsEnabled,
        size = size,
        centerIcon = (state.hoveredFilter ?: state.selectedFilter)
            .takeIf { it != PhotoColorFilter.ORIGINAL }
            ?.icon,
        longPressLabel = "Đổi bộ lọc màu",
        onLongPressStart = {
            lastHover = null
            onAction(CameraAction.OnFilterPickerOpen)
        },
        onLongPressDrag = { offset ->
            val index = FilterRing.indexAt(offset.x, offset.y, activationPx, arc = arc)
            val hover = index?.let { FilterRing.filters[it] }
            if (hover != lastHover) {
                lastHover = hover
                if (hover != null) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onAction(CameraAction.OnFilterHover(hover))
            }
        },
        onLongPressEnd = { onAction(CameraAction.OnFilterPickerRelease) },
        onAccessibilityLongClick = { onAction(CameraAction.OnCycleFilter) },
        modifier = modifier.onGloballyPositioned(onPositioned)
    )
}

@Composable
private fun FlashButton(
    state: CameraUiState,
    onAction: (CameraAction) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LokapTheme.colors
    val isOn = state.flashMode != FlashMode.OFF
    CameraSideButton(
        icon = when (state.flashMode) {
            FlashMode.OFF -> Icons.Filled.FlashOff
            FlashMode.ON -> Icons.Filled.FlashOn
            FlashMode.AUTO -> Icons.Filled.FlashAuto
        },
        contentDescription = "Đèn flash",
        tint = if (isOn) colors.primary else colors.textSecondary,
        borderColor = if (isOn) colors.primary else colors.outline,
        hidden = state.isFilterPickerOpen,
        enabled = state.controlsEnabled,
        onClick = { onAction(CameraAction.OnCycleFlash) },
        modifier = modifier
    )
}

@Composable
private fun FlipLensButton(
    state: CameraUiState,
    onAction: (CameraAction) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LokapTheme.colors
    CameraSideButton(
        icon = Icons.Rounded.Refresh,
        contentDescription = "Lật máy ảnh",
        tint = colors.textPrimary,
        borderColor = colors.outline,
        hidden = state.isFilterPickerOpen,
        enabled = state.controlsEnabled,
        onClick = { onAction(CameraAction.OnToggleLens) },
        modifier = modifier
    )
}

/** Nút tròn 68dp cạnh nút chụp; [hidden] khi vòng bộ lọc mở để vòng có chỗ. */
@Composable
private fun CameraSideButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    borderColor: Color,
    hidden: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LokapTheme.colors
    val pill = LokapTheme.shapes.pill
    val sideAlpha by animateFloatAsState(
        targetValue = if (hidden) 0f else 1f,
        animationSpec = tween(160),
        label = "side_controls_alpha"
    )

    Box(
        modifier = modifier
            .alpha(sideAlpha)
            .size(68.dp)
            .clip(pill)
            .background(colors.surfaceHigh)
            .border(width = 1.dp, color = borderColor, shape = pill)
            .clickable(enabled = enabled && !hidden, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(34.dp)
        )
    }
}

@Composable
private fun PermissionPromptContent(
    permissionState: CameraPermissionState,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    // Chữ lớn, khung nhỏ: cuộn trong khung; vừa khung thì tắt cuộn để vuốt lên vẫn sang Feed
    val scroll = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll, enabled = scroll.maxValue > 0)
            .padding(spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = when (permissionState) {
                CameraPermissionState.PERMANENTLY_DENIED -> "Chưa có quyền máy ảnh"
                else -> "Cần máy ảnh"
            },
            style = MaterialTheme.typography.titleLarge,
            color = colors.textPrimary,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(spacing.lg))

        if (permissionState == CameraPermissionState.PERMANENTLY_DENIED) {
            PinkButton(
                text = "Mở Cài đặt",
                onClick = onOpenSettings
            )
        } else {
            PinkButton(
                text = "Cho phép",
                onClick = onRequestPermission
            )
        }
    }
}

@OptIn(ExperimentalZeroShutterLag::class)
@SuppressLint("MissingPermission")
@Composable
private fun CameraPreviewViewport(
    state: CameraUiState,
    previewFilter: PhotoColorFilter,
    captureTriggerTick: Int,
    onDoubleTapFlip: () -> Unit,
    onZoomChange: (Float) -> Unit,
    onPhotoSaved: (String) -> Unit,
    onCameraError: (String) -> Unit
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    val isPreview = LocalInspectionMode.current

    if (isPreview) {

        val gradient = regionGradient("da-nang")
        val previewColorFilter = previewFilter.composeColorFilter()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind { drawRect(brush = gradient, colorFilter = previewColorFilter) },
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(spacing.xs)
            ) {
                Text(
                    text = if (state.lensFacing == CameraLens.FRONT) "Camera trước · 1080p" else "Camera sau · 1080p",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onPrimary
                )
                Text(
                    text = "Chạm đúp để lật · Chụm 2 ngón để thu phóng",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onPrimary
                )
            }
        }
        return
    }

    // Bind CameraX trong frame đầu của animation chuyển màn (nhất là khi Back) làm animation giật:
    // đợi animation xong mới dựng camera, trong lúc chờ vẽ nền đen giống PreviewView chưa có hình.
    if (!rememberEntrySettled()) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black))
        return
    }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Rời màn thì gỡ use case của màn này: lần quay lại CameraX không mở lại camera cũ lúc ON_START
    // rồi mới unbindAll + bind (mở camera 2 lần mỗi lần quay lại)
    val boundUseCases = remember { BoundUseCases() }
    DisposableEffect(boundUseCases) {
        onDispose { boundUseCases.release() }
    }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    var cameraRef by remember { mutableStateOf<Camera?>(null) }
    var imageCaptureRef by remember { mutableStateOf<ImageCapture?>(null) }

    val currentZoom by rememberUpdatedState(state.zoomRatio)

    LaunchedEffect(state.lensFacing, lifecycleOwner) {
        try {
            val cameraProvider = ProcessCameraProvider.awaitInstance(context)
            val lensInt = if (state.lensFacing == CameraLens.FRONT) {
                CameraSelector.LENS_FACING_FRONT
            } else {
                CameraSelector.LENS_FACING_BACK
            }
            val cameraSelector = CameraSelector.Builder()
                .requireLensFacing(lensInt)
                .build()

            val resolutionSelector = ResolutionSelector.Builder()
                .setResolutionStrategy(
                    ResolutionStrategy(
                        Size(1080, 1920),
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                    )
                )
                .build()

            val previewUseCase = CameraXPreview.Builder()
                .setResolutionSelector(resolutionSelector)
                .build()
                .also { it.surfaceProvider = previewView.surfaceProvider }

            val zslSupported = cameraProvider.isZslSupported(cameraSelector)
            val captureMode = if (zslSupported) {
                ImageCapture.CAPTURE_MODE_ZERO_SHUTTER_LAG
            } else {
                ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
            }

            val captureUseCase = ImageCapture.Builder()
                .setCaptureMode(captureMode)
                .setResolutionSelector(resolutionSelector)
                .setTargetRotation(previewView.display?.rotation ?: Surface.ROTATION_0)
                .build()

            cameraProvider.unbindAll()
            val boundCamera = cameraProvider.bindToLifecycle(
                lifecycleOwner,
                cameraSelector,
                previewUseCase,
                captureUseCase
            )
            boundUseCases.provider = cameraProvider
            boundUseCases.useCases = arrayOf(previewUseCase, captureUseCase)
            cameraRef = boundCamera
            imageCaptureRef = captureUseCase
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            onCameraError("Máy ảnh đang bận hoặc không thể khởi tạo. Vui lòng thử lại.")
        }
    }

    // Xoay ngang → ngang ngược không dựng lại Activity: theo dõi màn hình để ảnh chụp không lộn 180°
    DisposableEffect(imageCaptureRef, previewView) {
        val capture = imageCaptureRef
        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                val display = previewView.display ?: return
                if (display.displayId == displayId) capture?.targetRotation = display.rotation
            }
        }
        previewView.display?.let { capture?.targetRotation = it.rotation }
        if (capture != null) displayManager?.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        onDispose { displayManager?.unregisterDisplayListener(listener) }
    }

    LaunchedEffect(state.flashMode, imageCaptureRef) {
        imageCaptureRef?.flashMode = when (state.flashMode) {
            FlashMode.OFF -> ImageCapture.FLASH_MODE_OFF
            FlashMode.ON -> ImageCapture.FLASH_MODE_ON
            FlashMode.AUTO -> ImageCapture.FLASH_MODE_AUTO
        }
    }

    LaunchedEffect(state.zoomRatio, cameraRef) {
        cameraRef?.cameraControl?.setZoomRatio(state.zoomRatio)
    }

    LaunchedEffect(captureTriggerTick) {
        if (captureTriggerTick == 0) return@LaunchedEffect
        val capture = imageCaptureRef ?: run {
            onCameraError("Máy ảnh chưa sẵn sàng để chụp.")
            return@LaunchedEffect
        }

        val outputFile = File(context.cacheDir, "lokap_${System.currentTimeMillis()}.jpg")
        val metadata = ImageCapture.Metadata().apply {
            isReversedHorizontal = (state.lensFacing == CameraLens.FRONT)
        }
        val outputOptions = ImageCapture.OutputFileOptions.Builder(outputFile)
            .setMetadata(metadata)
            .build()

        capture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    onPhotoSaved(outputFile.absolutePath)
                }

                override fun onError(exception: ImageCaptureException) {
                    onCameraError("Không thể lưu ảnh chụp. Vui lòng thử lại.")
                }
            }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = { onDoubleTapFlip() }
                )
            }
            .pointerInput(Unit) {

                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        if (event.changes.count { it.pressed } >= 2) {
                            val zoomChange = event.calculateZoom()
                            if (zoomChange != 1f) {
                                onZoomChange(currentZoom * zoomChange)
                                event.changes.forEach { it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
    ) {
        AndroidView(
            factory = { previewView },
            update = { view -> view.applyColorFilter(previewFilter) },
            modifier = Modifier.fillMaxSize()
        )
    }
}

/** Use case mà viewport camera đã bind: chỉ gỡ đúng phần của màn này, không đụng use case của màn khác. */
private class BoundUseCases {
    var provider: ProcessCameraProvider? = null
    var useCases: Array<UseCase> = emptyArray()

    // CameraX bắt buộc gọi trên main thread (onDispose của Compose chạy trên main thread)
    fun release() {
        provider?.unbind(*useCases)
        provider = null
        useCases = emptyArray()
    }
}

/**
 * Xem trước bộ lọc ngay trên camera: vẽ PreviewView (chế độ COMPATIBLE = TextureView) qua một hardware layer
 * có ColorMatrixColorFilter. Chạy được từ API 26 (RenderEffect của Compose cần API 31).
 */
private fun PreviewView.applyColorFilter(filter: PhotoColorFilter) {
    if (getTag(R.id.lokap_preview_filter) == filter) return
    setTag(R.id.lokap_preview_filter, filter)
    val values = filter.matrix
    if (values == null) {
        setLayerType(View.LAYER_TYPE_NONE, null)
    } else {
        setLayerType(
            View.LAYER_TYPE_HARDWARE,
            Paint().apply { colorFilter = ColorMatrixColorFilter(ColorMatrix(values)) }
        )
    }
}

@OptIn(ExperimentalZeroShutterLag::class)
private fun ProcessCameraProvider.isZslSupported(selector: CameraSelector): Boolean {
    return try {
        availableCameraInfos
            .let { selector.filter(it) }
            .firstOrNull()
            ?.isZslSupported == true
    } catch (_: Exception) {
        false
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Preview(name = "1. Camera - Bình thường", showBackground = true, backgroundColor = 0xFF0B0B0D)
@Composable
private fun CameraScreenNormalPreview() {
    LokapTheme {
        CameraScreen(
            state = CameraUiState(
                permission = CameraPermissionState.GRANTED,
                flashMode = FlashMode.AUTO
            ),
            onAction = {}
        )
    }
}

/** Màn dọc 320dp, chữ lớn, điện thoại ngang, tablet. */
@LokapAdaptivePreviews
@Composable
private fun CameraScreenNormalAdaptivePreview() {
    CameraScreenNormalPreview()
}

@Preview(name = "1b. Camera - Chụp gửi riêng", showBackground = true, backgroundColor = 0xFF0B0B0D)
@Composable
private fun CameraScreenDirectPreview() {
    LokapTheme {
        CameraScreen(
            state = CameraUiState(
                permission = CameraPermissionState.GRANTED,
                directRecipient = CameraRecipient("u_2", "Nguyễn Hoàng Khôi Nguyên", "khoinguyen2026")
            ),
            onAction = {}
        )
    }
}

/** Người nhận ở màn dọc 320dp, chữ lớn, điện thoại ngang, tablet. */
@LokapAdaptivePreviews
@Composable
private fun CameraScreenDirectAdaptivePreview() {
    CameraScreenDirectPreview()
}

@Preview(name = "2. Camera - Chưa cấp quyền", showBackground = true, backgroundColor = 0xFF0B0B0D)
@Composable
private fun CameraScreenPermissionDeniedPreview() {
    LokapTheme {
        CameraScreen(
            state = CameraUiState(
                permission = CameraPermissionState.DENIED
            ),
            onAction = {}
        )
    }
}

@Preview(name = "3. Camera - Từ chối vĩnh viễn", showBackground = true, backgroundColor = 0xFF0B0B0D)
@Composable
private fun CameraScreenPermanentlyDeniedPreview() {
    LokapTheme {
        CameraScreen(
            state = CameraUiState(
                permission = CameraPermissionState.PERMANENTLY_DENIED
            ),
            onAction = {}
        )
    }
}

@Preview(name = "4. Camera - Đang chụp", showBackground = true, backgroundColor = 0xFF0B0B0D)
@Composable
private fun CameraScreenCapturingPreview() {
    LokapTheme {
        CameraScreen(
            state = CameraUiState(
                permission = CameraPermissionState.GRANTED,
                isCapturing = true
            ),
            onAction = {}
        )
    }
}

@Preview(name = "5. Camera - Đang chọn bộ lọc", showBackground = true, backgroundColor = 0xFF0B0B0D)
@Composable
private fun CameraScreenFilterPickerPreview() {
    LokapTheme {
        CameraScreen(
            state = CameraUiState(
                permission = CameraPermissionState.GRANTED,
                selectedFilter = PhotoColorFilter.ORIGINAL,
                isFilterPickerOpen = true,
                hoveredFilter = PhotoColorFilter.WARM_GOLDEN
            ),
            onAction = {}
        )
    }
}

/** Vòng bộ lọc ở các cỡ màn khó: cung trên (dọc) và cung trái (điện thoại ngang). */
@LokapAdaptivePreviews
@Composable
private fun CameraScreenFilterPickerAdaptivePreview() {
    CameraScreenFilterPickerPreview()
}
