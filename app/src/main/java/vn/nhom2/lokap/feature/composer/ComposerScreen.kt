package vn.nhom2.lokap.feature.composer

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.scaleIn
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CropPortrait
import androidx.compose.material.icons.rounded.FlightTakeoff
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.*
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import kotlinx.coroutines.launch
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import coil3.compose.AsyncImage
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import vn.nhom2.lokap.core.image.ImageProcessor
import vn.nhom2.lokap.core.image.StampRenderer
import vn.nhom2.lokap.feature.city.CityPlaceSuggestion
import vn.nhom2.lokap.domain.model.PhotoDecoration
import java.io.File
import vn.nhom2.lokap.core.designsystem.adaptive.FormMaxWidth
import vn.nhom2.lokap.core.designsystem.adaptive.LokapAdaptivePreviews
import vn.nhom2.lokap.core.designsystem.component.*
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.core.navigation.TripAddPhotoRoute
import vn.nhom2.lokap.core.navigation.navigateSingleTop
import vn.nhom2.lokap.core.navigation.Route
import vn.nhom2.lokap.core.navigation.popBackStackSafely
import vn.nhom2.lokap.domain.model.Audience
import vn.nhom2.lokap.domain.model.LocationLevel
import vn.nhom2.lokap.domain.model.limitPostCaption
import vn.nhom2.lokap.domain.model.PublishDelay

/**
 * Phần ngoài ảnh của màn Soạn bài, đo theo mã: top bar 52 + đệm 16, khoảng 12 + chấm 12,
 * hàng nút 96, chọn người xem ~97, đệm đáy 16 = ~301dp; cộng ~19dp cho 3 khoảng giãn.
 */
internal val ComposerChromeHeight = 320.dp

/** Cạnh ảnh vuông (dp): vừa bề ngang trừ lề 16 hai bên và chiều cao còn lại sau phần ngoài ảnh, kẹp 160–480. */
internal fun composerPhotoSide(widthDp: Float, heightDp: Float): Float =
    minOf(widthDp - 32f, heightDp - ComposerChromeHeight.value).coerceIn(160f, 480f)

/** Nút Gửi tròn, cùng cỡ nút chụp. */
private val SendButtonSize = 96.dp

fun NavGraphBuilder.composerScreen(navController: NavController) {
    composable<Route.DirectComposer> { entry ->
        val route = entry.toRoute<Route.DirectComposer>()
        ComposerRoute(
            imagePath = route.imagePath,
            directRecipient = DirectRecipient(route.recipientId, route.recipientName),
            onNavigateBack = { navController.popBackStackSafely() },
            onPostSent = {
                // Quay về Chat hoặc Hộp thư hai cột, bỏ qua cả màn chụp riêng.
                if (!navController.popBackStack<Route.DirectCamera>(inclusive = true)) {
                    navController.popBackStackSafely()
                }
            }
        )
    }
    composable<Route.Composer> { backStackEntry ->
        val route = backStackEntry.toRoute<Route.Composer>()
        val landmarkId = route.landmarkId
        ComposerRoute(
            imagePath = route.imagePath,
            landmarkId = landmarkId,
            onNavigateBack = { navController.popBackStackSafely() },
            onAddToTrip = { path -> navController.navigateSingleTop(TripAddPhotoRoute(imagePath = path)) },
            onPostSent = {
                // Ảnh địa danh: về thẳng màn Địa danh (bỏ qua camera nếu chụp từ đó) để thấy ảnh vừa đăng
                val backToLandmark = landmarkId != null &&
                    navController.popBackStack(Route.Landmark(id = landmarkId), inclusive = false)
                if (!backToLandmark) navController.popBackStackSafely()
            }
        )
    }
}

@Composable
fun ComposerRoute(
    imagePath: String,
    onNavigateBack: () -> Unit,
    landmarkId: String? = null,
    directRecipient: DirectRecipient? = null,
    onPostSent: () -> Unit = onNavigateBack,
    modifier: Modifier = Modifier,
    /** Null thì không có nút "Thêm vào chuyến đi" (luồng gửi riêng). Nhận đường dẫn ảnh đang soạn. */
    onAddToTrip: ((String) -> Unit)? = null,
    viewModel: ComposerViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // Quyền vị trí bị từ chối lúc trước: chạm nhãn vị trí để xin lại. Bị từ chối hẳn ("Không hỏi lại")
    // thì hệ thống không hiện hộp thoại nữa → gợi ý mở Cài đặt ứng dụng.
    var requestedLevel by rememberSaveable { mutableStateOf<LocationLevel?>(null) }
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val level = requestedLevel
        requestedLevel = null
        if (results.values.any { it }) {
            if (level != null) viewModel.onAction(ComposerAction.OnSelectLocationLevel(level))
            else viewModel.onAction(ComposerAction.OnRetryLocation)
        } else {
            val activity = context.findActivity()
            val blocked = activity != null && LocationPermissions.none {
                ActivityCompat.shouldShowRequestPermissionRationale(activity, it)
            }
            if (blocked) {
                scope.launch {
                    val result = snackbarHostState.showSnackbar(
                        message = "Cần quyền vị trí",
                        actionLabel = "Cài đặt",
                        withDismissAction = true,
                        duration = SnackbarDuration.Long
                    )
                    if (result == SnackbarResult.ActionPerformed) context.openAppSettings()
                }
            }
        }
    }
    val onLocationClick: (() -> Unit)? = if (state.canRetryLocation) {
        {
            if (context.hasLocationPermission()) viewModel.onAction(ComposerAction.OnRetryLocation)
            else locationPermissionLauncher.launch(LocationPermissions)
        }
    } else null
    // Chọn mức khác Toàn quốc khi chưa có quyền vị trí: xin quyền trước, được thì chọn đúng mức đó
    val dispatch: (ComposerAction) -> Unit = { action ->
        if (action is ComposerAction.OnSelectLocationLevel && action.level != LocationLevel.COUNTRY &&
            !context.hasLocationPermission()) {
            requestedLevel = action.level
            viewModel.onAction(ComposerAction.OnDismissLevelMenu)
            locationPermissionLauncher.launch(LocationPermissions)
        } else {
            viewModel.onAction(action)
        }
    }

    LaunchedEffect(imagePath, directRecipient, landmarkId) {
        viewModel.initVoiceCache(context.cacheDir)
        directRecipient?.let(viewModel::initDirectRecipient)
        viewModel.initImagePath(imagePath)
        viewModel.initLandmark(landmarkId)
    }

    // Không hiển thị chế độ Bạn bè trong lúc khởi tạo hoặc khôi phục ảnh gửi riêng (mở từ Chat).
    // Mở từ camera thì người dùng tự chọn "Gửi riêng" trên màn này, không chặn.
    if (directRecipient != null && state.directRecipient != directRecipient) return

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                ComposerEffect.NavigateBackToCamera -> onNavigateBack()
                ComposerEffect.PostSent -> onPostSent()
                is ComposerEffect.ShowMessage -> scope.launch { snackbarHostState.showSnackbar(effect.message) }
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        ComposerScreen(
            state = state,
            onAction = dispatch,
            onLocationClick = onLocationClick,
            onAddToTrip = onAddToTrip?.let { addToTrip -> { addToTrip(imagePath) } },
            // Đợt 4b: gợi ý địa danh dùng lại vị trí vừa lấy; chọn thì như mở từ màn Địa danh
            placeSuggestion = {
                CityPlaceSuggestion(
                    allowed = state.locationStatus == LocationAcquisitionState.READY &&
                        state.locationLevel != LocationLevel.COUNTRY && !state.isLandmarkMode &&
                        state.directRecipient == null && !state.isSubmitting,
                    onPick = viewModel::initLandmark
                )
            }
        )
        // Lỗi gửi bài hiện ở đáy màn; nút Gửi đã mở lại để thử lần nữa
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
        )
    }
}

/**
 * Màn gửi ảnh (bố cục giống màn "Gửi đến…" kiểu Locket, theo màu của Lokap):
 * ảnh ở cùng khung với camera, chú thích nằm trên ảnh, vuốt ảnh để đổi khung/dấu chìm (chấm bên dưới),
 * hàng nút ✕ · Gửi · ✨ cùng vị trí với flash · chụp · lật, cuối màn chọn Bạn bè / Công khai.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComposerScreen(
    state: ComposerUiState,
    onAction: (ComposerAction) -> Unit,
    modifier: Modifier = Modifier,
    /** Khác null khi chưa có vị trí vì quyền/GPS: nhãn vị trí thành nút xin quyền lại. */
    onLocationClick: (() -> Unit)? = null,
    /** Khác null thì có nút "Thêm vào chuyến đi" cạnh Bạn bè / Công khai. */
    onAddToTrip: (() -> Unit)? = null,
    /** Thẻ gợi ý địa danh của feature/city, đặt dưới nhãn vị trí. */
    placeSuggestion: (@Composable () -> Unit)? = null
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    val isPreview = LocalInspectionMode.current
    val scope = rememberCoroutineScope()
    val stamps = PhotoWatermarkStamp.entries

    val source = if (isPreview) null else rememberStampSource(state.imagePath, state.openedAt)

    val pagerState = rememberPagerState(initialPage = state.selectedStamp.ordinal) { stamps.size }
    val currentOnAction by rememberUpdatedState(onAction)
    var showStampName by remember { mutableStateOf(false) }
    var showStampPicker by remember { mutableStateOf(false) }
    // Vuốt xong trang nào thì chọn dấu đó; hiện tên dấu ~1 giây (bỏ qua lần mở màn)
    LaunchedEffect(pagerState) {
        var first = true
        snapshotFlow { pagerState.settledPage }.collectLatest { page ->
            currentOnAction(ComposerAction.OnSelectStamp(stamps[page]))
            if (first) {
                first = false
                return@collectLatest
            }
            showStampName = true
            delay(1100)
            showStampName = false
        }
    }
    val captionBottom by animateDpAsState(
        targetValue = when (stamps[pagerState.currentPage]) {
            PhotoWatermarkStamp.ART_POLAROID -> 54.dp
            PhotoWatermarkStamp.KODAK_FILM_35MM -> 26.dp
            else -> 14.dp
        },
        label = "caption_bottom"
    )

    // Lớp ngoài đo cỡ màn TRƯỚC bàn phím: gõ chú thích thì cạnh ảnh không co.
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            // Thanh hệ thống + tai thỏ (máy xoay ngang). KHÔNG dùng safeDrawing vì gồm cả bàn phím:
            // lớp ngoài phải đo cỡ màn trước bàn phím, bàn phím do imePadding bên trong lo.
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
    ) {
        val fullWidth = maxWidth
        val fullHeight = maxHeight
        val photoSide = composerPhotoSide(fullWidth.value, fullHeight.value).dp
        // Cao tối thiểu = màn hình; bàn phím mở (imePadding) thì nội dung cuộn, ô chú thích tự cuộn vào tầm nhìn.
        BoxWithConstraints(modifier = Modifier.fillMaxSize().imePadding()) {
            val screenHeight = maxHeight
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = screenHeight)
                    .padding(bottom = spacing.lg),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                ComposerTopBar(
                    locationLabel = state.locationLabel,
                    isLandmark = state.isLandmarkMode,
                    screenWidth = fullWidth,
                    onLocationClick = onLocationClick,
                    levelMenu = if (state.isLandmarkMode || state.isSubmitting) null else LevelMenuState(
                        current = state.locationLevel,
                        isOpen = state.isLevelMenuOpen,
                        wardAvailable = state.locationStatus != LocationAcquisitionState.READY ||
                            state.currentWardCode.isNotBlank(),
                        onOpen = { onAction(ComposerAction.OnOpenLevelMenu) },
                        onDismiss = { onAction(ComposerAction.OnDismissLevelMenu) },
                        onSelect = { onAction(ComposerAction.OnSelectLocationLevel(it)) }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.lg, vertical = spacing.sm)
                )

                // Mức Địa điểm: chip đổi địa điểm cụ thể (mở lại bảng tìm)
                if (!state.isLandmarkMode && state.locationLevel == LocationLevel.PLACE) {
                    PlaceChip(
                        enabled = !state.isSubmitting,
                        onClick = { onAction(ComposerAction.OnOpenPlaceSheet) }
                    )
                }

                placeSuggestion?.invoke()

                Spacer(modifier = Modifier.weight(1f))

                // Cạnh ảnh theo cả bề ngang lẫn chiều cao: máy thấp vẫn thấy đủ ảnh, nút Gửi và người xem
                Box(
                    modifier = Modifier
                        .size(photoSide)
                        .clip(LokapTheme.shapes.cameraFrame)
                        .background(colors.surface)
                        .border(1.5.dp, colors.outline, LokapTheme.shapes.cameraFrame)
                ) {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize()
                    ) { page ->
                        FramedPhoto(source, state.decoration(stamps[page]), state.imagePath)
                    }

                    androidx.compose.animation.AnimatedVisibility(
                        visible = showStampName,
                        enter = fadeIn(tween(150)),
                        exit = fadeOut(tween(220)),
                        modifier = Modifier.align(Alignment.Center)
                    ) {
                        val stamp = stamps[pagerState.currentPage]
                        // Nền hồng chủ đạo như nhãn của vòng bộ lọc
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(colors.primary)
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(stamp.icon, contentDescription = null, tint = colors.onPrimary, modifier = Modifier.size(18.dp))
                            Text(stamp.labelVi, color = colors.onPrimary, fontSize = 15f.fixedSp(), fontWeight = FontWeight.SemiBold)
                        }
                    }

                    // Chú thích cố định trên ảnh (không trượt theo trang), cùng kiểu với ảnh ở bảng tin
                    PhotoCaptionField(
                        value = state.caption,
                        onValueChange = { onAction(ComposerAction.OnCaptionChange(it)) },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(start = spacing.md, end = spacing.md, bottom = captionBottom)
                    )
                }

                Spacer(modifier = Modifier.height(spacing.md))
                PageDots(count = stamps.size, current = pagerState.currentPage)

                Spacer(modifier = Modifier.weight(1f))

                Box(modifier = Modifier.widthIn(max = FormMaxWidth).fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = spacing.lg),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        ComposerSideButton(
                            icon = Icons.Rounded.Close,
                            description = "Huỷ",
                            onClick = { onAction(ComposerAction.OnCancelClick) }
                        )
                        SendButton(
                            enabled = state.canSend && !pagerState.isScrollInProgress &&
                                stamps[pagerState.currentPage] == state.selectedStamp,
                            loading = state.isSubmitting,
                            description = "Gửi · ${state.audienceSummary}",
                            onClick = { onAction(ComposerAction.OnSendClick) }
                        )
                        ComposerSideButton(
                            icon = Icons.Rounded.AutoAwesome,
                            description = if (state.voicePath != null) {
                                "Chọn khung ảnh, ghi âm. Đã có ghi âm"
                            } else {
                                "Chọn khung ảnh, ghi âm"
                            },
                            onClick = { showStampPicker = true },
                            badgeIcon = Icons.Rounded.Mic.takeIf { state.voicePath != null }
                        )
                    }

                    if (showStampPicker) {
                        StampPickerPopup(
                            selected = stamps[pagerState.currentPage],
                            screenWidth = fullWidth,
                            onSelect = { stamp ->
                                showStampPicker = false
                                scope.launch { pagerState.animateScrollToPage(stamp.ordinal) }
                            },
                            onDismiss = { showStampPicker = false }
                        ) {
                            // Ghi âm nằm chung bảng ✨; đóng bảng giữa lúc giữ thì huỷ bản ghi (VoiceRecordRow onDispose)
                            VoiceRecordRow(
                                voicePath = state.voicePath,
                                voiceDurationMs = state.voiceDurationMs,
                                enabled = !state.isSubmitting,
                                onRecordingChanged = { onAction(ComposerAction.OnRecordingChanged(it)) },
                                onRecorded = { path, ms -> onAction(ComposerAction.OnVoiceRecorded(path, ms)) },
                                onRemove = { onAction(ComposerAction.OnRemoveVoice) },
                                idleLabel = "Giữ để ghi âm"
                            )
                        }
                    }
                }

                if (state.directRecipient == null) {
                    Text(
                        text = state.audienceSummary,
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.textPrimary,
                        modifier = Modifier.padding(top = spacing.sm)
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                if (state.directRecipient != null) {
                    Row(
                        modifier = Modifier.widthIn(max = FormMaxWidth).padding(spacing.lg),
                        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, tint = colors.primary)
                        Text(
                            text = state.audienceSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = colors.textPrimary,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        // Chọn trên màn này (không phải mở từ Chat) thì bỏ được, về Bạn bè
                        if (!state.isDirectLocked && !state.isSubmitting) {
                            IconButton(onClick = { onAction(ComposerAction.OnSelectDirectRecipient(null)) }) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = "Bỏ gửi riêng",
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }
                } else {
                    AudiencePicker(
                        audience = state.audience,
                        lockedPublic = state.isLandmarkMode,
                        onSelectAudience = { onAction(ComposerAction.OnSelectAudience(it)) },
                        // Ảnh địa danh luôn đăng công khai; đang gửi thì không rời màn
                        onAddToTrip = onAddToTrip.takeIf {
                            !state.isLandmarkMode && !state.isSubmitting && state.audience != Audience.DIRECT &&
                                state.directRecipient == null && source != null
                        },
                        modifier = Modifier.widthIn(max = FormMaxWidth).fillMaxWidth()
                    )
                    AudienceExtras(
                        state = state,
                        onAction = onAction,
                        modifier = Modifier.padding(top = spacing.sm, bottom = spacing.md)
                    )
                }
            }
        }
    }

    if (state.isPlaceSheetOpen && !state.isLandmarkMode) {
        PlacePickerDialog(state, onAction)
    }

    if (state.showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { onAction(ComposerAction.OnDismissDiscardDialog) },
            title = {
                Text(
                    text = "Bỏ ảnh này?",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
            },
            confirmButton = {
                TextButton(onClick = { onAction(ComposerAction.OnConfirmDiscard) }) {
                    Text(text = "Bỏ ảnh", color = colors.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { onAction(ComposerAction.OnDismissDiscardDialog) }) {
                    Text(text = "Tiếp tục chỉnh sửa", color = colors.textPrimary)
                }
            },
            containerColor = colors.surface,
            shape = LokapTheme.shapes.dialog
        )
    }
}

/** Mức mặc định Địa điểm cần người gửi xác nhận điểm cụ thể, kể cả khi không tìm được gợi ý. */
@Composable
private fun PlacePickerDialog(state: ComposerUiState, onAction: (ComposerAction) -> Unit) {
    val showProvince = { onAction(ComposerAction.OnSelectLocationLevel(LocationLevel.PROVINCE)) }
    AlertDialog(
        onDismissRequest = { onAction(ComposerAction.OnDismissPlaceSheet) },
        title = { Text("Chọn địa điểm") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.placeSearchQuery,
                    onValueChange = { onAction(ComposerAction.OnPlaceSearchQueryChange(it)) },
                    label = { Text("Tìm địa điểm") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Column(Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState())) {
                    state.filteredPlaces.forEach { place ->
                        Column(
                            Modifier.fillMaxWidth().clickable { onAction(ComposerAction.OnSelectPlace(place)) }
                                .padding(vertical = 10.dp)
                        ) {
                            Text(place.name, style = MaterialTheme.typography.titleSmall)
                            Text(place.address, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = showProvince) { Text("Chỉ hiện tỉnh, thành phố") } },
        dismissButton = {
            TextButton(onClick = { onAction(ComposerAction.OnSelectLocationLevel(LocationLevel.COUNTRY)) }) {
                Text("Toàn quốc")
            }
        }
    )
}

/** Menu chọn mức vị trí trên chip vị trí (mục 8). */
private class LevelMenuState(
    val current: LocationLevel,
    val isOpen: Boolean,
    /** Đã định vị mà không ra phường (vùng chưa có dữ liệu): tắt mục Phường. */
    val wardAvailable: Boolean,
    val onOpen: () -> Unit,
    val onDismiss: () -> Unit,
    val onSelect: (LocationLevel) -> Unit
)

/** Thứ tự từ rộng đến hẹp. "Toàn quốc" không dùng GPS. */
private val LevelMenuOrder = listOf(LocationLevel.COUNTRY, LocationLevel.PROVINCE, LocationLevel.WARD, LocationLevel.PLACE)

@Composable
private fun LocationLevelMenu(menu: LevelMenuState) {
    val colors = LokapTheme.colors
    DropdownMenu(
        expanded = menu.isOpen,
        onDismissRequest = menu.onDismiss,
        containerColor = colors.surfaceHigh
    ) {
        LevelMenuOrder.forEach { level ->
            val selected = level == menu.current
            DropdownMenuItem(
                text = {
                    Text(
                        text = level.labelVi,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        color = colors.textPrimary
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = if (level == LocationLevel.COUNTRY) Icons.Filled.Public else Icons.Rounded.Place,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(24.dp)
                    )
                },
                trailingIcon = if (selected) {
                    { Icon(Icons.Filled.Check, contentDescription = "Đang chọn", tint = colors.primary, modifier = Modifier.size(24.dp)) }
                } else null,
                enabled = level != LocationLevel.WARD || menu.wardAvailable,
                onClick = { menu.onSelect(level) },
                modifier = Modifier.heightIn(min = 48.dp)
            )
        }
    }
}

/** Mức Địa điểm: chạm để tìm / đổi địa điểm cụ thể. */
@Composable
private fun PlaceChip(enabled: Boolean, onClick: () -> Unit) {
    ComposerChip(
        icon = Icons.Rounded.Search,
        iconDescription = null,
        label = "Địa điểm",
        onClickLabel = "Tìm địa điểm",
        enabled = enabled,
        onClick = onClick
    )
}

/** Chip tròn viền mảnh trên màn soạn; [iconDescription] là tên chip cho trình đọc màn hình. */
@Composable
private fun ComposerChip(
    icon: ImageVector,
    iconDescription: String?,
    label: String,
    onClickLabel: String,
    enabled: Boolean,
    onClick: () -> Unit,
    selected: Boolean = false
) {
    val colors = LokapTheme.colors
    Row(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .background(colors.surfaceHigh)
            .border(1.dp, if (selected) colors.primary else colors.outline, CircleShape)
            .clickable(enabled = enabled, onClickLabel = onClickLabel, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(icon, contentDescription = iconDescription, tint = colors.primary, modifier = Modifier.size(24.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun PublishDelay.chipLabel(): String = if (this == PublishDelay.NOW) "Bây giờ" else "$days ngày"

/**
 * Dưới Bạn bè / Công khai (mục 14): "Gửi riêng" chọn một bạn; "Hẹn giờ" chỉ hiện khi Công khai
 * (bạn bè vẫn thấy ngay, người lạ thấy sau số ngày chọn).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AudienceExtras(
    state: ComposerUiState,
    onAction: (ComposerAction) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LokapTheme.colors
    var showFriends by rememberSaveable { mutableStateOf(false) }
    var showDelays by remember { mutableStateOf(false) }
    val enabled = !state.isSubmitting
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Ảnh địa danh luôn công khai: không gửi riêng
        if (!state.isLandmarkMode) {
            ComposerChip(
                icon = Icons.Rounded.Lock,
                iconDescription = null,
                label = "Gửi riêng",
                onClickLabel = "Chọn bạn để gửi riêng",
                enabled = enabled,
                onClick = { showFriends = true }
            )
        }
        if (state.audience == Audience.PUBLIC) {
            Box {
                ComposerChip(
                    icon = Icons.Rounded.Schedule,
                    iconDescription = "Hẹn giờ",
                    label = state.publishDelay.chipLabel(),
                    onClickLabel = "Chọn lúc công khai",
                    enabled = enabled,
                    selected = state.publishDelay != PublishDelay.NOW,
                    onClick = { showDelays = true }
                )
                DropdownMenu(
                    expanded = showDelays,
                    onDismissRequest = { showDelays = false },
                    containerColor = colors.surfaceHigh
                ) {
                    PublishDelay.entries.forEach { delay ->
                        val selected = delay == state.publishDelay
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = delay.chipLabel(),
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    color = colors.textPrimary
                                )
                            },
                            trailingIcon = if (selected) {
                                { Icon(Icons.Filled.Check, contentDescription = "Đang chọn", tint = colors.primary, modifier = Modifier.size(24.dp)) }
                            } else null,
                            onClick = {
                                showDelays = false
                                onAction(ComposerAction.OnSelectPublishDelay(delay))
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
            }
        }
    }

    if (showFriends) {
        ModalBottomSheet(
            onDismissRequest = { showFriends = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.surface
        ) {
            Text(
                text = "Gửi riêng",
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
            )
            if (state.friendOptions.isEmpty()) {
                Text(
                    text = "Chưa có bạn bè",
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp)
                )
            } else {
                LazyColumn(modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
                    items(state.friendOptions, key = { it.id }) { friend ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clickable(onClickLabel = "Gửi riêng cho ${friend.name}", role = Role.Button) {
                                    showFriends = false
                                    onAction(ComposerAction.OnSelectDirectRecipient(friend))
                                }
                                .padding(horizontal = 24.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Icon(Icons.Rounded.Person, contentDescription = null, tint = colors.primary, modifier = Modifier.size(24.dp))
                            Text(
                                text = friend.name,
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Tiêu đề giữa + vị trí sẽ gắn vào bài ở góc phải (chỗ nút tải ảnh của màn mẫu).
 * Thiếu chỗ (máy hẹp, chữ lớn): tiêu đề dịch sang trái chip; vẫn thiếu thì chip xuống dòng dưới.
 */
@Composable
private fun ComposerTopBar(
    locationLabel: String,
    isLandmark: Boolean,
    screenWidth: Dp,
    modifier: Modifier = Modifier,
    onLocationClick: (() -> Unit)? = null,
    levelMenu: LevelMenuState? = null
) {
    val colors = LokapTheme.colors
    // Chưa có vị trí vì quyền/GPS: chạm để bật; còn lại chạm để chọn mức vị trí
    val chipClick: (() -> Unit)? = onLocationClick ?: levelMenu?.onOpen
    val chipClickLabel = if (onLocationClick != null) "Bật vị trí" else "Chọn mức vị trí"
    // Chip không quá 35% bề ngang màn để chừa chỗ cho tiêu đề
    val chipMaxWidth = (screenWidth * 0.35f).coerceAtMost(136.dp)
    Layout(
        content = {
            Text(
                text = "Gửi đến…",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
                textAlign = TextAlign.Center
            )
            Box {
                Row(
                    modifier = Modifier
                        // Chạm để xin lại quyền vị trí hoặc chọn mức: vùng chạm tối thiểu 48dp
                        .then(if (chipClick != null) Modifier.minimumInteractiveComponentSize() else Modifier)
                        .widthIn(max = chipMaxWidth)
                        .clip(CircleShape)
                        .background(colors.surfaceHigh)
                        .border(1.dp, if (isLandmark) colors.accentYellow else colors.outline, CircleShape)
                        .then(
                            if (chipClick != null) {
                                Modifier.clickable(onClickLabel = chipClickLabel, role = Role.Button, onClick = chipClick)
                            } else Modifier
                        )
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .semantics(mergeDescendants = true) {},
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = when {
                            isLandmark -> Icons.Rounded.Star
                            onLocationClick != null -> Icons.Rounded.LocationOff
                            else -> Icons.Rounded.LocationOn
                        },
                        contentDescription = when {
                            isLandmark -> "Địa danh"
                            onLocationClick != null -> "Chưa có vị trí, chạm để bật"
                            else -> "Vị trí"
                        },
                        tint = if (isLandmark) colors.accentYellowStrong else colors.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = locationLabel,
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (levelMenu != null) LocationLevelMenu(levelMenu)
            }
        },
        modifier = modifier.heightIn(min = 52.dp)
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val title = measurables[0].measure(loose)
        val chip = measurables[1].measure(loose)
        val gap = 8.dp.roundToPx()
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else title.width + gap + chip.width
        val chipX = width - chip.width
        val centeredX = (width - title.width) / 2
        if (title.width + gap + chip.width <= width) {
            // Cùng hàng: tiêu đề giữa màn; đụng chip thì căn giữa phần bên trái chip
            val titleX = if (centeredX + title.width + gap <= chipX) centeredX else (chipX - gap - title.width) / 2
            val height = constraints.constrainHeight(maxOf(title.height, chip.height))
            layout(width, height) {
                title.placeRelative(titleX, (height - title.height) / 2)
                chip.placeRelative(chipX, (height - chip.height) / 2)
            }
        } else {
            // Hai hàng: tiêu đề trên, chip dưới, cùng căn giữa
            val rowGap = 4.dp.roundToPx()
            val height = constraints.constrainHeight(title.height + rowGap + chip.height)
            layout(width, height) {
                title.placeRelative(centeredX, 0)
                chip.placeRelative((width - chip.width) / 2, title.height + rowGap)
            }
        }
    }
}

/** Chấm trang dưới ảnh: mỗi chấm là một khung/dấu chìm. */
@Composable
private fun PageDots(count: Int, current: Int) {
    val colors = LokapTheme.colors
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.height(12.dp)
    ) {
        repeat(count) { i ->
            val active = i == current
            val dotSize by animateDpAsState(if (active) 9.dp else 6.dp, label = "dot_size")
            Box(
                modifier = Modifier
                    .size(dotSize)
                    .clip(CircleShape)
                    .background(if (active) colors.primary else colors.textTertiary.copy(alpha = 0.6f))
            )
        }
    }
}

/**
 * Popup chọn khung/dấu chìm: lưới 3×3 nổi ngay trên hàng nút, chạm ra ngoài hoặc Back để đóng.
 * Màu hồng chủ đạo như vòng bộ lọc: icon hồng, đang chọn thì nền hồng.
 */
@Composable
private fun StampPickerPopup(
    selected: PhotoWatermarkStamp,
    screenWidth: Dp,
    onSelect: (PhotoWatermarkStamp) -> Unit,
    onDismiss: () -> Unit,
    voiceContent: @Composable () -> Unit
) {
    val colors = LokapTheme.colors
    val density = LocalDensity.current
    // Đáy popup cách mép trên hàng nút (cao bằng nút Gửi) 12dp
    val offsetY = with(density) { -(SendButtonSize + 12.dp).roundToPx() }
    // 3 ô + đệm 2×12 + khe 2×4 = bề ngang màn − 16dp: popup không chạm mép máy hẹp
    val cellWidth = ((screenWidth - 48.dp) / 3).coerceAtMost(92.dp)
    val visibleState = remember { MutableTransitionState(false).apply { targetState = true } }

    Popup(
        alignment = Alignment.BottomCenter,
        offset = IntOffset(0, offsetY),
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true)
    ) {
        AnimatedVisibility(
            visibleState = visibleState,
            enter = fadeIn(tween(140)) + scaleIn(
                initialScale = 0.9f,
                transformOrigin = TransformOrigin(0.5f, 1f)
            )
        ) {
            Column(
                modifier = Modifier
                    .shadow(elevation = 12.dp, shape = LokapTheme.shapes.cameraFrame)
                    .clip(LokapTheme.shapes.cameraFrame)
                    .background(colors.surface)
                    .border(1.dp, colors.outline, LokapTheme.shapes.cameraFrame)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Nhóm chọn một chỉ gồm các khung; dòng ghi âm bên dưới là nút riêng
                Column(
                    modifier = Modifier.selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    PhotoWatermarkStamp.entries.chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            row.forEach { stamp ->
                                StampPickerCell(
                                    stamp = stamp,
                                    selected = stamp == selected,
                                    cellWidth = cellWidth,
                                    onClick = { onSelect(stamp) }
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(
                    modifier = Modifier
                        .width(cellWidth * 3 + 8.dp)
                        .padding(vertical = 4.dp),
                    color = colors.outline
                )
                Box(
                    modifier = Modifier.width(cellWidth * 3 + 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    voiceContent()
                }
            }
        }
    }
}

@Composable
private fun StampPickerCell(
    stamp: PhotoWatermarkStamp,
    selected: Boolean,
    cellWidth: Dp,
    onClick: () -> Unit
) {
    val colors = LokapTheme.colors
    Column(
        modifier = Modifier
            .width(cellWidth)
            .clip(LokapTheme.shapes.card)
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(if (selected) colors.primary else colors.surfaceHigh)
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) colors.primary else colors.primary.copy(alpha = 0.35f),
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = stamp.icon,
                contentDescription = null,
                tint = if (selected) colors.onPrimary else colors.primary,
                modifier = Modifier.size(26.dp)
            )
        }
        Text(
            text = stamp.labelVi,
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            ),
            color = if (selected) colors.primary else colors.textSecondary,
            textAlign = TextAlign.Center,
            maxLines = 2,
            minLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Nút vuông bo góc 68dp, cùng cỡ và vị trí với nút flash / lật camera. */
@Composable
private fun ComposerSideButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    badgeIcon: ImageVector? = null
) {
    val colors = LokapTheme.colors
    val pill = LokapTheme.shapes.pill
    Box(
        modifier = Modifier
            .size(68.dp)
            .clip(pill)
            .background(colors.surfaceHigh)
            .border(1.dp, colors.outline, pill)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = colors.textPrimary,
            modifier = Modifier.size(34.dp)
        )
        if (badgeIcon != null) {
            // Ảnh đã kèm ghi âm: chấm hồng góc trên phải
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(colors.primary),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = badgeIcon,
                    contentDescription = null,
                    tint = colors.onPrimary,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}

/** Nút gửi tròn 96dp, cùng hình với nút chụp để chuyển màn liền mạch. */
@Composable
private fun SendButton(
    enabled: Boolean,
    loading: Boolean,
    description: String,
    onClick: () -> Unit
) {
    val colors = LokapTheme.colors
    Box(
        modifier = Modifier
            .size(SendButtonSize)
            .alpha(if (enabled || loading) 1f else 0.45f)
            .clip(CircleShape)
            .border(4.8.dp, colors.textPrimary, CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(77.dp)
                .clip(CircleShape)
                .background(colors.primary),
            contentAlignment = Alignment.Center
        ) {
            if (loading) {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 3.dp,
                    modifier = Modifier.size(32.dp)
                )
            } else {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Send,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier
                        .size(36.dp)
                        .offset(x = 2.dp)
                )
            }
        }
    }
}

/** Chọn người xem như hàng người nhận của màn mẫu: vòng tròn + tên, đang chọn có viền hồng. */
@Composable
private fun AudiencePicker(
    audience: Audience,
    onSelectAudience: (Audience) -> Unit,
    modifier: Modifier = Modifier,
    /** Ảnh địa danh luôn công khai: mục Bạn bè mờ đi. */
    lockedPublic: Boolean = false,
    /** Khác null thì thêm mục Chuyến đi: không phải đối tượng xem, bấm là mở màn chọn chuyến đi. */
    onAddToTrip: (() -> Unit)? = null
) {
    Row(
        modifier = modifier.selectableGroup(),
        // Ba mục thì khít lại để vẫn vừa màn hẹp
        horizontalArrangement = Arrangement.spacedBy(
            if (onAddToTrip != null) 20.dp else 32.dp,
            Alignment.CenterHorizontally
        )
    ) {
        AudienceOption(
            icon = Icons.Rounded.Group,
            label = "Bạn bè",
            selected = audience == Audience.FRIENDS,
            onClick = { onSelectAudience(Audience.FRIENDS) },
            modifier = if (lockedPublic) Modifier.alpha(0.35f) else Modifier
        )
        AudienceOption(
            icon = Icons.Default.Public,
            label = "Công khai",
            selected = audience == Audience.PUBLIC,
            onClick = { onSelectAudience(Audience.PUBLIC) }
        )
        if (onAddToTrip != null) {
            AudienceOption(
                icon = Icons.Rounded.AddPhotoAlternate,
                label = "Chuyến đi",
                selected = false,
                onClick = onAddToTrip,
                role = Role.Button,
                clickLabel = "Thêm vào chuyến đi"
            )
        }
    }
}

@Composable
private fun AudienceOption(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** Role.Button cho mục không phải lựa chọn (Chuyến đi): bấm là chuyển màn, không giữ trạng thái chọn. */
    role: Role = Role.RadioButton,
    clickLabel: String? = null
) {
    val colors = LokapTheme.colors
    Column(
        modifier = modifier
            .clip(LokapTheme.shapes.card)
            .then(
                if (role == Role.RadioButton) {
                    Modifier.selectable(selected = selected, onClick = onClick, role = role)
                } else {
                    Modifier.clickable(onClickLabel = clickLabel, role = role, onClick = onClick)
                }
            )
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .border(
                    width = if (selected) 3.dp else 1.5.dp,
                    color = if (selected) colors.primary else colors.outline,
                    shape = CircleShape
                )
                .padding(5.dp)
                .clip(CircleShape)
                .background(colors.surfaceHigh),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) colors.primary else colors.textPrimary,
                modifier = Modifier.size(28.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
            color = if (selected) colors.primary else colors.textSecondary
        )
    }
}

private data class StampSource(val bitmap: Bitmap, val takenAt: Instant)

/** Mỗi ảnh chỉ giải mã một lần. Đổi dấu không đọc lại file hay chạy Canvas trên luồng giao diện. */
@Composable
private fun rememberStampSource(path: String, fallback: Instant): StampSource? = key(path, fallback) {
    val source by produceState<StampSource?>(null) {
        if (path.isEmpty() || path.startsWith("http")) return@produceState
        value = withContext(Dispatchers.IO) {
            val processor = ImageProcessor()
            val file = File(path)
            try {
                val time = processor.capturedAt(file)?.let(Instant::ofEpochMilli) ?: fallback
                StampSource(processor.decodeSquare(file), time)
            } catch (_: Exception) {
                null // Ảnh bị xoá hoặc hỏng, luồng gửi sẽ báo lỗi.
            }
        }
    }
    source
}

@Composable
private fun FramedPhoto(source: StampSource?, style: PhotoDecoration, path: String) {
    if (source == null) {
        if (path.startsWith("http")) AsyncImage(
            model = path, contentDescription = "Ảnh xem trước",
            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
        )
        return
    }
    key(source, style) {
        val bitmap by produceState(initialValue = source.bitmap) {
            if (style.enabled) value = withContext(Dispatchers.Default) {
                StampRenderer().render(
                    source.bitmap, style.template, style.stamp, source.takenAt, style.placeLabel, style.visaStamp
                )
            }
        }
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "Ảnh xem trước · ${style.stamp.labelVi}",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
    }
}

/**
 * Ô chú thích trên ảnh: viên thuốc nền tối mờ, chữ trắng căn giữa, co giãn theo chữ,
 * tối đa 45 ký tự, 2 dòng.
 */
@Composable
private fun PhotoCaptionField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    val textStyle = MaterialTheme.typography.bodyMedium.copy(
        color = Color.White,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center
    )

    BasicTextField(
        value = value,
        onValueChange = { onValueChange(it.limitPostCaption()) },
        textStyle = textStyle,
        cursorBrush = SolidColor(Color.White),
        maxLines = 2,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            imeAction = ImeAction.Done
        ),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        modifier = modifier,
        decorationBox = { innerTextField ->
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(Color.Black.copy(alpha = 0.45f))
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = "Thêm chú thích",
                        style = textStyle.copy(color = Color.White.copy(alpha = 0.8f)),
                        maxLines = 1
                    )
                }
                innerTextField()
            }
        }
    )
}

val PhotoWatermarkStamp.icon: ImageVector
    get() = when (this) {
        PhotoWatermarkStamp.NONE -> Icons.Rounded.Close
        PhotoWatermarkStamp.LOKAP_MINIMAL -> Icons.Rounded.Place
        PhotoWatermarkStamp.RETRO_LED_DATE -> Icons.Rounded.Schedule
        PhotoWatermarkStamp.TRAVEL_PASSPORT -> Icons.Rounded.FlightTakeoff
        PhotoWatermarkStamp.ART_POLAROID -> Icons.Rounded.CropPortrait
        PhotoWatermarkStamp.KODAK_FILM_35MM -> Icons.Rounded.MovieFilter
        PhotoWatermarkStamp.VHS_CAMCORDER -> Icons.Rounded.Videocam
        PhotoWatermarkStamp.MEMORY_RECEIPT -> Icons.AutoMirrored.Rounded.ReceiptLong
        PhotoWatermarkStamp.VIETNAM_PRIDE -> Icons.Rounded.Star
    }

/** Cỡ chữ cố định theo dp cho lớp phủ trang trí trên ảnh: không phình theo cỡ chữ hệ thống. */
@Composable
@ReadOnlyComposable
private fun Float.fixedSp(): TextUnit = with(LocalDensity.current) { this@fixedSp.dp.toSp() }

@LokapAdaptivePreviews
@Composable
private fun ComposerAdaptivePreview() {
    LokapTheme {
        ComposerScreen(
            state = ComposerUiState(
                caption = "Hoàng hôn",
                currentProvinceName = "Đà Nẵng",
                selectedStamp = PhotoWatermarkStamp.TRAVEL_PASSPORT
            ),
            onAction = {}
        )
    }
}

/** Quyền vị trí xin cùng lúc: máy cho "Vị trí gần đúng" thì vẫn đủ biết tỉnh/phường. */
private val LocationPermissions = arrayOf(
    Manifest.permission.ACCESS_FINE_LOCATION,
    Manifest.permission.ACCESS_COARSE_LOCATION
)

private fun Context.hasLocationPermission(): Boolean = LocationPermissions.any {
    ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun Context.openAppSettings() {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { startActivity(intent) }
}
