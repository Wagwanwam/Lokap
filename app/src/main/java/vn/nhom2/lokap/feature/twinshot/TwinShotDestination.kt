package vn.nhom2.lokap.feature.twinshot

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import vn.nhom2.lokap.core.designsystem.component.OfflineBanner
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.feature.twinshot.journal.TwinJournalRoute

internal const val TWIN_RETRY_SESSION = "twinRetrySession"

/**
 * Lối vào của TwinShotRoute (CONTRACT §5.6). Màn con HOME / SCOPE / EDITOR / JOURNAL nằm trong ViewModel (sống qua xoay màn),
 * nút Back hệ thống quay về HOME trước khi rời màn.
 */
@Composable
fun TwinShotDestination(
    onBack: () -> Unit,
    openSession: (String) -> Unit,
    openStudio: () -> Unit,
    vm: TwinShotHomeViewModel = hiltViewModel(),
    results: SavedStateHandle? = null
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    if (results != null) {
        val retry by results.getStateFlow<String?>(TWIN_RETRY_SESSION, null).collectAsStateWithLifecycle()
        LaunchedEffect(retry, state.isLoading) {
            if (!state.isLoading) retry?.let {
                results[TWIN_RETRY_SESSION] = null
                vm.retrySession(it)
            }
        }
    }
    TwinShotScreen(state, vm::onAction, onBack, openSession) { TwinJournalRoute(openStudio = openStudio) }
}

@Composable
internal fun TwinShotScreen(
    state: TwinShotHomeUiState,
    onAction: (TwinShotHomeAction) -> Unit,
    onBack: () -> Unit,
    openSession: (String) -> Unit,
    /** Màn con "Nhật ký đôi" (ViewModel riêng, nút "Làm sách Yêu xa" → openStudio). */
    journal: @Composable () -> Unit = {}
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    val snackbar = remember { SnackbarHostState() }

    BackHandler(enabled = state.panel != TwinPanel.HOME) { onAction(TwinShotHomeAction.Back) }
    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbar.showSnackbar(message)
        onAction(TwinShotHomeAction.MessageShown)
    }
    // Giai đoạn của lần hẹn (Sắp tới → Mở phòng) đổi theo giờ: làm mới mỗi 30 giây khi màn đang mở.
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            onAction(TwinShotHomeAction.Tick)
        }
    }

    Box(Modifier.fillMaxSize().background(colors.background)) {
        Column(Modifier.fillMaxSize()) {
            val title = when (state.panel) {
                TwinPanel.HOME -> "TwinShot"
                TwinPanel.SCOPE -> "Thông tin sẽ dùng chung"
                TwinPanel.EDITOR -> state.editor?.heading ?: "Lên lịch"
                TwinPanel.JOURNAL -> "Nhật ký đôi"
            }
            TwinTopBar(title = title, onBack = { if (state.panel == TwinPanel.HOME) onBack() else onAction(TwinShotHomeAction.Back) })
            if (state.isOffline) OfflineBanner(Modifier.padding(horizontal = spacing.lg, vertical = spacing.xs))
            when (state.panel) {
                TwinPanel.HOME -> TwinHomeContent(state, onAction, openSession)
                TwinPanel.SCOPE -> state.scope?.let { TwinScopePanel(it, state.isBusy, onAction) }
                TwinPanel.EDITOR -> state.editor?.let { TwinScheduleEditor(it, state.isBusy, onAction) }
                TwinPanel.JOURNAL -> journal()
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }

    if (state.isPickerOpen) TwinFriendPicker(state, onAction)
    state.dialog?.let { dialog ->
        val (title, text, confirm) = when (dialog.kind) {
            TwinDialogKind.STOP -> Triple(
                "Ngừng liên kết?", "Dừng mọi lịch nhắc và đóng nhật ký chung. Ảnh bạn đã gửi vẫn là của bạn.", "Ngừng liên kết"
            )
            TwinDialogKind.CANCEL_SCHEDULE -> Triple("Huỷ lịch?", "Các lần hẹn sắp tới của lịch này sẽ dừng.", "Huỷ lịch")
            TwinDialogKind.CANCEL_OCCURRENCE -> Triple(
                "Huỷ lần này?", dialog.day?.let { "Chỉ huỷ lần hẹn ngày ${TwinClockText.day(it)}." }, "Huỷ lần này"
            )
        }
        TwinConfirmDialog(
            title = title, text = text, confirm = confirm, busy = state.isBusy,
            onConfirm = { onAction(TwinShotHomeAction.ConfirmDialog) },
            onDismiss = { onAction(TwinShotHomeAction.DismissDialog) }
        )
    }
}
