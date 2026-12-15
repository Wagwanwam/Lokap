package vn.nhom2.lokap.feature.twinshot.session

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import kotlinx.coroutines.delay
import vn.nhom2.lokap.core.designsystem.adaptive.LokapAdaptivePreviews
import vn.nhom2.lokap.core.designsystem.adaptive.centeredMaxWidth
import vn.nhom2.lokap.core.designsystem.component.EmptyState
import vn.nhom2.lokap.core.designsystem.component.GhostButton
import vn.nhom2.lokap.core.designsystem.component.GlassChip
import vn.nhom2.lokap.core.designsystem.component.LokapPulseLoader
import vn.nhom2.lokap.core.designsystem.component.OfflineBanner
import vn.nhom2.lokap.core.designsystem.component.PinkButton
import vn.nhom2.lokap.core.designsystem.component.ShutterButton
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.core.network.ConnectivityObserver
import vn.nhom2.lokap.core.network.NetworkConnectivityObserver
import vn.nhom2.lokap.domain.twinshot.TwinActivity
import vn.nhom2.lokap.domain.twinshot.TwinConst
import vn.nhom2.lokap.domain.twinshot.TwinMode
import vn.nhom2.lokap.domain.twinshot.TwinPendingState
import vn.nhom2.lokap.feature.twinshot.TwinCard
import vn.nhom2.lokap.feature.twinshot.TwinConfirmDialog
import vn.nhom2.lokap.feature.twinshot.TwinTopBar
import vn.nhom2.lokap.feature.twinshot.icon

/**
 * Lối vào của TwinShotSessionRoute (CONTRACT §5.6). ViewModel đọc `sessionId` từ route; cặp lấy từ khoá `twinActive/{me}`.
 * Nhịp "sẵn sàng" chỉ chạy khi màn resumed (LifecycleResumeEffect), dừng khi tạm dừng; rời phòng thì xoá `ready.<me>`.
 */
@Composable
fun TwinShotSessionDestination(
    onBack: () -> Unit, vm: TwinShotSessionViewModel = hiltViewModel(), onRetry: () -> Unit = onBack
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    fun cameraGranted() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        vm.onAction(TwinSessionAction.CameraPermission(ok))
        if (!ok) vm.onAction(TwinSessionAction.CaptureFailed("Cần quyền máy ảnh"))
    }
    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) vm.onAction(TwinSessionAction.Save)
    }
    LifecycleResumeEffect(vm) {
        vm.onAction(TwinSessionAction.CameraPermission(cameraGranted()))
        vm.onResume()
        onPauseOrDispose { vm.onPause() }
    }
    LaunchedEffect(vm, context) {
        NetworkConnectivityObserver(context.applicationContext).observe().collect {
            vm.onAction(TwinSessionAction.Network(it == ConnectivityObserver.Status.AVAILABLE))
        }
    }
    TwinShotSessionScreen(
        state = state,
        onAction = vm::onAction,
        onBack = onBack,
        onRetry = onRetry,
        requestCamera = { cameraLauncher.launch(Manifest.permission.CAMERA) },
        save = {
            if (vm.needsGalleryPermission()) galleryLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            else vm.onAction(TwinSessionAction.Save)
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TwinShotSessionScreen(
    state: TwinSessionUiState,
    onAction: (TwinSessionAction) -> Unit,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    requestCamera: () -> Unit,
    save: () -> Unit
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    val snackbar = remember { SnackbarHostState() }
    val view = LocalView.current

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbar.showSnackbar(message)
        onAction(TwinSessionAction.MessageShown)
    }
    // Đếm ngược và giai đoạn đổi theo giờ: làm mới mỗi giây khi màn đang hiện.
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            onAction(TwinSessionAction.Tick)
        }
    }
    DisposableEffect(state.keepScreenOn) {
        view.keepScreenOn = state.keepScreenOn
        onDispose { view.keepScreenOn = false }
    }

    Box(Modifier.fillMaxSize().background(colors.background)) {
        Column(Modifier.fillMaxSize().imePadding()) {
            TwinTopBar(title = state.title.ifBlank { "Buổi hẹn" }, onBack = onBack)
            if (state.isOffline) OfflineBanner(Modifier.padding(horizontal = spacing.lg, vertical = spacing.xs))
            when (state.stage) {
                RoomStage.LOADING -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LokapPulseLoader() }
                RoomStage.ENDED -> EmptyState(
                    "Liên kết đã kết thúc", actionLabel = "Quay lại", onActionClick = onBack, modifier = Modifier.padding(spacing.lg)
                )
                RoomStage.UNAVAILABLE -> EmptyState(
                    state.unavailable ?: "Buổi hẹn không còn mở", actionLabel = "Thử lại",
                    onActionClick = { onAction(TwinSessionAction.RetryOpen) }, modifier = Modifier.padding(spacing.lg)
                )
                else -> Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).centeredMaxWidth(640.dp)
                        .padding(horizontal = spacing.lg).navigationBarsPadding(),
                    verticalArrangement = Arrangement.spacedBy(spacing.md)
                ) {
                    Header(state)
                    ClockLine(state, onAction)
                    StageContent(state, onAction, onRetry, requestCamera, save)
                    if (state.askRelay) RelayPrompt(state, onAction)
                    if (state.voteChoices.isNotEmpty() && state.stage != RoomStage.REVIEW) {
                        Text("Đổi kiểu chụp", style = MaterialTheme.typography.labelLarge, color = colors.textPrimary)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                            state.voteChoices.forEach { mode ->
                                GlassChip(
                                    label = mode.label, selected = state.myVote == mode,
                                    onClick = { if (state.myVote == mode) onAction(TwinSessionAction.RetractVote) else onAction(TwinSessionAction.AskVote(mode)) }
                                )
                            }
                        }
                        state.partnerVote?.takeIf { it in state.voteChoices }?.let {
                            Text("${state.partnerName} muốn đổi sang ${it.label}", color = colors.textSecondary)
                        }
                    }
                    Box(Modifier.padding(bottom = spacing.xl))
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }

    when (val dialog = state.dialog) {
        SessionDialog.Withdraw -> TwinConfirmDialog(
            "Rút ảnh?", "Ảnh sẽ bị gỡ khỏi buổi hẹn và nhật ký. Ảnh đã lưu ra ngoài không thu hồi được.", "Rút ảnh",
            state.isBusy, { onAction(TwinSessionAction.ConfirmDialog) }, { onAction(TwinSessionAction.DismissDialog) }
        )
        is SessionDialog.Vote -> TwinConfirmDialog(
            "Đổi sang ${dialog.mode.label}?",
            if (dialog.reveal) "Ảnh bạn đã gửi sẽ hiện cho ${state.partnerName} ngay khi đổi" else null,
            "Đổi", state.isBusy, { onAction(TwinSessionAction.ConfirmDialog) }, { onAction(TwinSessionAction.DismissDialog) }
        )
        SessionDialog.Discard -> TwinConfirmDialog(
            "Huỷ ảnh này?", "Ảnh chưa gửi sẽ bị xoá khỏi máy.", "Huỷ ảnh",
            state.isBusy, { onAction(TwinSessionAction.ConfirmDialog) }, { onAction(TwinSessionAction.DismissDialog) }
        )
        null -> Unit
    }
}

@Composable
private fun Header(state: TwinSessionUiState) {
    val colors = LokapTheme.colors
    TwinCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LokapTheme.spacing.md)) {
            state.activity?.let { Icon(it.icon, contentDescription = it.title, tint = colors.primary, modifier = Modifier.size(32.dp)) }
            Column(Modifier.weight(1f)) {
                Text(state.prompt, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                state.activity?.let { Text(it.howTo, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary) }
            }
        }
        Text(
            listOfNotNull(state.mode?.label, state.startText.takeIf { it.isNotEmpty() }, state.phaseLabel.takeIf { it.isNotEmpty() })
                .joinToString(" · "),
            style = MaterialTheme.typography.labelLarge, color = colors.textSecondary
        )
    }
}

@Composable
private fun ClockLine(state: TwinSessionUiState, onAction: (TwinSessionAction) -> Unit) {
    val colors = LokapTheme.colors
    when (state.clock) {
        ClockState.OK -> Unit
        ClockState.MEASURING -> IconText(Icons.Rounded.Schedule, "Đang đo giờ…")
        ClockState.NONE -> Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { IconText(Icons.Rounded.CloudOff, "Đang chờ kết nối") }
            TextButton(onClick = { onAction(TwinSessionAction.RetryClock) }) { Text("Đo lại", color = colors.primary) }
        }
    }
}

@Composable
private fun IconText(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    val colors = LokapTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LokapTheme.spacing.sm)) {
        Icon(icon, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(24.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary)
    }
}

@Composable
private fun StageContent(
    state: TwinSessionUiState,
    onAction: (TwinSessionAction) -> Unit,
    onRetry: () -> Unit,
    requestCamera: () -> Unit,
    save: () -> Unit
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    when (state.stage) {
        RoomStage.WAITING -> {
            Presence(state)
            when {
                !state.cameraGranted -> PinkButton("Cần quyền máy ảnh", requestCamera, Modifier.fillMaxWidth(), leadingIcon = Icons.Rounded.PhotoCamera)
                !state.readyOpen -> IconText(Icons.Rounded.Schedule, "Mở lúc ${state.opensText}")
                state.mode == TwinMode.SIMULTANEOUS && state.readyPressed -> IconText(Icons.Rounded.Check, "Đang chờ ${state.partnerName}")
                state.mode == TwinMode.SIMULTANEOUS -> PinkButton(
                    "Sẵn sàng", { onAction(TwinSessionAction.Ready) }, Modifier.fillMaxWidth(), enabled = state.canReady && !state.isBusy
                )
                !state.readyPressed && state.canReady -> GhostButton("Sẵn sàng", { onAction(TwinSessionAction.Ready) }, Modifier.fillMaxWidth())
            }
            PartnerShot(state)
        }
        RoomStage.COUNTDOWN -> {
            val n = (state.countdown as? TwinCountdown.Starting)?.seconds ?: 0
            Text(
                "Bắt đầu sau $n", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold,
                color = colors.primary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
            )
        }
        RoomStage.CAPTURE -> {
            when (val c = state.countdown) {
                is TwinCountdown.Window -> IconText(Icons.Rounded.HourglassTop, "Còn ${c.seconds} giây")
                else -> if (state.mode == TwinMode.RELAY) IconText(Icons.Rounded.Schedule, "Hạn ${state.deadlineText}")
            }
            PartnerShot(state)
            TwinCamera(
                shutter = state.shutter,
                onCaptured = { onAction(TwinSessionAction.Captured(it)) },
                onError = { onAction(TwinSessionAction.CaptureFailed(it)) },
                modifier = Modifier.fillMaxWidth().aspectRatio(3f / 4f).clip(LokapTheme.shapes.cameraFrame)
            )
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                ShutterButton(
                    onClick = { onAction(TwinSessionAction.Shoot) }, enabled = state.canCapture,
                    modifier = Modifier.semantics { contentDescription = "Chụp" }
                )
            }
        }
        RoomStage.REVIEW -> {
            state.capturePath?.let { TwinPrivateImage(it, "Ảnh vừa chụp", Modifier.fillMaxWidth().aspectRatio(3f / 4f)) }
            OutlinedTextField(
                value = state.note, onValueChange = { onAction(TwinSessionAction.SetNote(it)) },
                label = { Text("Lời nhắn") }, minLines = 2, modifier = Modifier.fillMaxWidth(),
                supportingText = { Text("${state.note.length}/${TwinConst.MESSAGE_MAX}") }
            )
            OutlinedTextField(
                value = state.city, onValueChange = { onAction(TwinSessionAction.SetCity(it)) },
                label = { Text("Thành phố (tuỳ chọn)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
            )
            PinkButton("Gửi", { onAction(TwinSessionAction.Send) }, Modifier.fillMaxWidth(), loading = state.isBusy)
            GhostButton("Chụp lại", { onAction(TwinSessionAction.Retake) }, Modifier.fillMaxWidth(), enabled = !state.isBusy)
        }
        RoomStage.PENDING -> {
            state.myImage?.let { TwinPrivateImage(it, "Ảnh của bạn", Modifier.fillMaxWidth().aspectRatio(3f / 4f)) }
            val text = when (state.pendingState) {
                TwinPendingState.BLOCKED -> "Buổi hẹn đã đóng. Ảnh của bạn vẫn ở trên máy."
                TwinPendingState.FAILED -> "Chưa gửi được. Ảnh của bạn vẫn ở trên máy."
                else -> if (state.isOffline) "Đang chờ kết nối" else "Sẽ gửi khi có mạng"
            }
            IconText(Icons.Rounded.CloudOff, text)
            GhostButton("Huỷ ảnh này", { onAction(TwinSessionAction.AskDiscard) }, Modifier.fillMaxWidth(), enabled = !state.isBusy)
        }
        RoomStage.SENT -> {
            state.myImage?.let { TwinPrivateImage(it, "Ảnh của bạn", Modifier.fillMaxWidth().aspectRatio(3f / 4f)) }
            val text = if (state.mode == TwinMode.RELAY) "Đến lượt ${state.partnerName} · hạn ${state.deadlineText}"
            else "Đã gửi. Chờ ${state.partnerName}."
            IconText(Icons.Rounded.Check, text)
            if (state.canWithdraw) GhostButton("Rút ảnh", { onAction(TwinSessionAction.AskWithdraw) }, Modifier.fillMaxWidth())
        }
        RoomStage.DONE -> {
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                CompositeLayout.entries.forEach { layout ->
                    GlassChip(label = layout.label, selected = state.layout == layout, onClick = { onAction(TwinSessionAction.SetLayout(layout)) })
                }
            }
            val path = state.compositePath
            if (path == null) Box(Modifier.fillMaxWidth().padding(spacing.xl), contentAlignment = Alignment.Center) { LokapPulseLoader() }
            else TwinPrivateImage(
                path, if (state.simultaneous) "Ảnh ghép, chụp đồng thời" else "Ảnh ghép", Modifier.fillMaxWidth(),
                crop = false
            )
            if (state.mode == TwinMode.RELAY) Text("Tiếp nối", color = colors.textSecondary)
            PinkButton("Lưu vào máy", save, Modifier.fillMaxWidth(), enabled = path != null, loading = state.isBusy)
            if (state.canWithdraw) GhostButton("Rút ảnh", { onAction(TwinSessionAction.AskWithdraw) }, Modifier.fillMaxWidth())
        }
        RoomStage.WITHDRAWN -> IconText(Icons.Rounded.Check, "Đã rút ảnh")
        RoomStage.EXPIRED -> {
            Text(
                if (state.keptOnDevice) "Đã hết hạn. Ảnh của bạn vẫn ở trên máy." else "Đã hết hạn.",
                style = MaterialTheme.typography.titleMedium, color = colors.textPrimary
            )
            PinkButton("Hẹn lần khác", onRetry, Modifier.fillMaxWidth())
            if (state.pendingState != null) {
                GhostButton("Huỷ ảnh này", { onAction(TwinSessionAction.AskDiscard) }, Modifier.fillMaxWidth(), enabled = !state.isBusy)
            }
        }
        RoomStage.LOADING, RoomStage.ENDED, RoomStage.UNAVAILABLE -> Unit
    }
}

@Composable
private fun Presence(state: TwinSessionUiState) {
    IconText(
        Icons.Rounded.Check.takeIf { state.partnerReady } ?: Icons.Rounded.HourglassTop,
        if (state.partnerReady) "${state.partnerName} đã sẵn sàng" else "Đang chờ bạn cùng hẹn"
    )
}

/** Bí mật: chỉ báo "đã gửi" từ `submitted`, không đọc ảnh (C05). Kiểu khác: hiện ảnh bạn kia nếu đã có. */
@Composable
private fun PartnerShot(state: TwinSessionUiState) {
    if (!state.partnerSubmitted) return
    val image = state.partnerImage
    if (image == null) {
        IconText(Icons.Rounded.Check, "${state.partnerName} đã gửi ảnh. Ảnh sẽ hiện khi bạn gửi.")
    } else {
        TwinPrivateImage(image, "Ảnh của ${state.partnerName}", Modifier.fillMaxWidth().aspectRatio(3f / 4f))
        if (state.mode == TwinMode.RELAY) IconText(Icons.Rounded.Schedule, "Đến lượt bạn · hạn ${state.deadlineText}")
    }
}

@Composable
private fun RelayPrompt(state: TwinSessionUiState, onAction: (TwinSessionAction) -> Unit) {
    TwinCard {
        Text("Không xác nhận được chụp đồng thời. Đổi sang Tiếp nối?", style = MaterialTheme.typography.bodyLarge, color = LokapTheme.colors.textPrimary)
        when {
            state.myVote == TwinMode.RELAY -> {
                Text("Đã chọn. Chờ ${state.partnerName}.", color = LokapTheme.colors.textSecondary)
                GhostButton("Bỏ chọn", { onAction(TwinSessionAction.RetractVote) }, Modifier.fillMaxWidth(), enabled = !state.isBusy)
            }
            else -> {
                if (state.partnerVote == TwinMode.RELAY) Text("${state.partnerName} muốn đổi sang Tiếp nối", color = LokapTheme.colors.textSecondary)
                PinkButton("Đổi sang Tiếp nối", { onAction(TwinSessionAction.AskVote(TwinMode.RELAY)) }, Modifier.fillMaxWidth(), loading = state.isBusy)
            }
        }
    }
}

/** Ảnh không cache đĩa (ảnh của bạn kia không ở lại máy sau khi rút ảnh / ngừng liên kết), chỉ cache bộ nhớ. */
@Composable
private fun TwinPrivateImage(path: String, description: String, modifier: Modifier, crop: Boolean = true) {
    val model: Any = if (path.startsWith("/")) java.io.File(path) else path
    AsyncImage(
        model = ImageRequest.Builder(LocalContext.current).data(model)
            .diskCachePolicy(CachePolicy.DISABLED).memoryCachePolicy(CachePolicy.ENABLED).build(),
        contentDescription = description,
        contentScale = if (crop) ContentScale.Crop else ContentScale.FillWidth,
        modifier = modifier.clip(LokapTheme.shapes.card)
    )
}

@LokapAdaptivePreviews
@Composable
private fun TwinSessionPreview() = LokapTheme {
    TwinShotSessionScreen(
        TwinSessionUiState(
            stage = RoomStage.WAITING, title = "Cùng ăn tối", prompt = "Hôm nay bạn ăn món gì?", activity = TwinActivity.DINNER,
            mode = TwinMode.SIMULTANEOUS, startText = "19:00", phaseLabel = "Đang chờ bạn cùng hẹn", clock = ClockState.OK,
            cameraGranted = true, readyOpen = true, canReady = true, partnerName = "Bình"
        ),
        {}, {}, {}, {}, {}
    )
}
