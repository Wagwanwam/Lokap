package vn.nhom2.lokap.feature.twinshot.journal

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import vn.nhom2.lokap.core.designsystem.adaptive.ListMaxWidth
import vn.nhom2.lokap.core.designsystem.adaptive.LokapAdaptivePreviews
import vn.nhom2.lokap.core.designsystem.adaptive.centeredMaxWidth
import vn.nhom2.lokap.core.designsystem.component.EmptyState
import vn.nhom2.lokap.core.designsystem.component.GhostButton
import vn.nhom2.lokap.core.designsystem.component.LokapPulseLoader
import vn.nhom2.lokap.core.designsystem.component.PinkButton
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.model.ConsentState
import vn.nhom2.lokap.domain.model.UsagePurpose
import vn.nhom2.lokap.domain.twinshot.TwinActivity
import vn.nhom2.lokap.feature.twinshot.TwinCard
import vn.nhom2.lokap.feature.twinshot.TwinConfirmDialog
import vn.nhom2.lokap.feature.twinshot.TwinSectionTitle
import vn.nhom2.lokap.feature.twinshot.icon

/** Màn con "Nhật ký đôi" trong TwinShotRoute (thanh trên cùng do TwinShotScreen vẽ). */
@Composable
fun TwinJournalRoute(openStudio: () -> Unit, vm: TwinJournalViewModel = hiltViewModel()) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    var pendingSave by rememberSaveable { mutableStateOf<String?>(null) }
    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val sid = pendingSave
        pendingSave = null
        if (ok && sid != null) vm.onAction(TwinJournalAction.Save(sid))
        if (!ok) vm.onAction(TwinJournalAction.SaveDenied)
    }
    TwinJournalScreen(
        state = state,
        onAction = vm::onAction,
        openStudio = openStudio,
        save = { sid ->
            if (vm.needsGalleryPermission()) {
                pendingSave = sid
                galleryLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            } else {
                vm.onAction(TwinJournalAction.Save(sid))
            }
        }
    )
}

@Composable
internal fun TwinJournalScreen(
    state: TwinJournalUiState,
    onAction: (TwinJournalAction) -> Unit,
    openStudio: () -> Unit,
    save: (String) -> Unit
) {
    val spacing = LokapTheme.spacing
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbar.showSnackbar(message)
        onAction(TwinJournalAction.MessageShown)
    }

    Box(Modifier.fillMaxSize()) {
        when (state.status) {
            JournalStatus.LOADING -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LokapPulseLoader() }
            JournalStatus.OPEN -> if (state.entries.isEmpty()) {
                EmptyState("Chưa có buổi nào", Modifier.padding(spacing.lg))
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().centeredMaxWidth(ListMaxWidth),
                    contentPadding = PaddingValues(start = spacing.lg, end = spacing.lg, bottom = spacing.xxl),
                    verticalArrangement = Arrangement.spacedBy(spacing.md)
                ) {
                    item {
                        PinkButton(
                            text = "Làm sách Yêu xa", onClick = openStudio, leadingIcon = Icons.AutoMirrored.Rounded.MenuBook,
                            enabled = state.canMakeBook, modifier = Modifier.fillMaxWidth()
                        )
                        if (!state.canMakeBook) Text(
                            "Cả hai cần đồng ý in hoặc xuất PDF cho cùng một buổi.",
                            style = MaterialTheme.typography.bodyMedium, color = LokapTheme.colors.textSecondary,
                            modifier = Modifier.padding(top = spacing.sm)
                        )
                    }
                    items(state.entries, key = { it.sessionId }) { entry ->
                        EntryCard(entry, state.isBusy, onAction)
                    }
                    item { Box(Modifier.navigationBarsPadding()) }
                }
            }
            JournalStatus.CLOSED -> ClosedContent(state, save)
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }

    when (val dialog = state.dialog) {
        is JournalDialog.Withdraw -> TwinConfirmDialog(
            title = "Rút ảnh?",
            text = "Ảnh sẽ bị gỡ khỏi buổi hẹn và nhật ký. Ảnh đã lưu ra ngoài không thu hồi được.",
            confirm = "Rút ảnh",
            busy = state.isBusy,
            onConfirm = { onAction(TwinJournalAction.ConfirmDialog) },
            onDismiss = { onAction(TwinJournalAction.DismissDialog) }
        )
        null -> Unit
    }
}

@Composable
private fun EntryCard(entry: TwinJournalEntry, isBusy: Boolean, onAction: (TwinJournalAction) -> Unit) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    TwinCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
            Icon(entry.activity.icon, contentDescription = entry.activity.title, tint = colors.primary, modifier = Modifier.size(24.dp))
            Text(entry.title, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary, modifier = Modifier.weight(1f))
            Text(entry.day.format(DAY), style = MaterialTheme.typography.labelLarge, color = colors.textSecondary)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
            PhotoSide("Bạn", entry.mine, entry.photosFailed, Modifier.weight(1f))
            PhotoSide("Bạn ấy", entry.theirs, entry.photosFailed, Modifier.weight(1f))
        }
        if (entry.photosFailed) {
            TextButton(
                onClick = { onAction(TwinJournalAction.RetryPhotos) },
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Thử lại") }
        }
        JOURNAL_PURPOSES.forEach { purpose ->
            ConsentRow(entry, purpose, onAction)
        }
        TextButton(
            onClick = { onAction(TwinJournalAction.AskWithdraw(entry.sessionId)) }, enabled = !isBusy,
            modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp)
        ) { Text("Rút ảnh", color = colors.error) }
    }
}

@Composable
private fun PhotoSide(who: String, photo: TwinJournalPhoto?, failed: Boolean, modifier: Modifier) {
    val colors = LokapTheme.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(LokapTheme.spacing.xs)) {
        val frame = Modifier.fillMaxWidth().aspectRatio(3f / 4f).clip(LokapTheme.shapes.card).background(colors.surfaceHigh)
        if (photo != null) {
            PrivateImage(photo.url, "Ảnh của $who", frame)
        } else {
            Box(frame, contentAlignment = Alignment.Center) {
                if (!failed) LokapPulseLoader()
            }
        }
        Text(who, style = MaterialTheme.typography.labelLarge, color = colors.textPrimary)
        if (photo != null) {
            Text(
                listOfNotNull(photo.localTime, photo.city).joinToString(" · "),
                style = MaterialTheme.typography.labelMedium, color = colors.textSecondary
            )
            if (photo.message.isNotBlank()) {
                Text(photo.message, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
            }
        }
    }
}

@Composable
private fun ConsentRow(entry: TwinJournalEntry, purpose: UsagePurpose, onAction: (TwinJournalAction) -> Unit) {
    val colors = LokapTheme.colors
    val label = purpose.journalLabel()
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary)
            Text(entry.partnerText(purpose), style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
        }
        Switch(
            checked = entry.allows(purpose),
            onCheckedChange = { onAction(TwinJournalAction.SetConsent(entry.sessionId, purpose, it)) },
            enabled = purpose !in entry.sending && (entry.allows(purpose) || (entry.mine != null && entry.theirs != null)),
            modifier = Modifier.semantics { contentDescription = label },
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = colors.primary,
                uncheckedThumbColor = colors.textSecondary,
                uncheckedTrackColor = colors.surfaceHigh
            )
        )
    }
}

@Composable
private fun ClosedContent(state: TwinJournalUiState, save: (String) -> Unit) {
    val spacing = LokapTheme.spacing
    val colors = LokapTheme.colors
    if (!state.ended) {
        EmptyState("Chưa có nhật ký", Modifier.padding(spacing.lg))
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize().centeredMaxWidth(ListMaxWidth),
        contentPadding = PaddingValues(start = spacing.lg, end = spacing.lg, bottom = spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(spacing.md)
    ) {
        item {
            Text("Liên kết đã kết thúc", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
        }
        item { TwinSectionTitle("Ảnh bạn đã gửi") }
        if (state.sent.isEmpty()) {
            item { Text("Chưa có ảnh", style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary) }
        }
        items(state.sent, key = { it.sessionId }) { item ->
            TwinCard {
                val file = remember(item.localPath) { item.localPath?.let(::File)?.takeIf { it.isFile } }
                PrivateImage(
                    file?.absolutePath ?: item.imageUrl, "Ảnh bạn đã gửi",
                    Modifier.fillMaxWidth().aspectRatio(3f / 4f).clip(LokapTheme.shapes.card).background(colors.surfaceHigh)
                )
                Text(item.timeText, style = MaterialTheme.typography.labelLarge, color = colors.textSecondary)
                GhostButton(
                    text = "Lưu vào máy", onClick = { save(item.sessionId) }, leadingIcon = Icons.Rounded.SaveAlt,
                    enabled = state.saving == null, loading = state.saving == item.sessionId, modifier = Modifier.fillMaxWidth()
                )
            }
        }
        item { Box(Modifier.navigationBarsPadding()) }
    }
}

/** Ảnh không cache đĩa (ảnh của bạn kia không ở lại máy sau khi rút ảnh / ngừng liên kết), chỉ cache bộ nhớ. */
@Composable
private fun PrivateImage(path: String, description: String, modifier: Modifier) {
    val model: Any = if (path.startsWith("/")) File(path) else path
    AsyncImage(
        model = ImageRequest.Builder(LocalContext.current).data(model)
            .diskCachePolicy(CachePolicy.DISABLED).memoryCachePolicy(CachePolicy.ENABLED).build(),
        contentDescription = description,
        contentScale = ContentScale.Crop,
        modifier = modifier
    )
}

private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")

@LokapAdaptivePreviews
@Composable
private fun TwinJournalPreview() = LokapTheme {
    val photo = TwinJournalPhoto("", "19:00 19/12 (UTC+7)", "Bún chả nè", "Đà Nẵng")
    TwinJournalScreen(
        TwinJournalUiState(
            status = JournalStatus.OPEN,
            entries = listOf(
                TwinJournalEntry(
                    "s_2026-12-19", LocalDate.of(2026, 12, 19), TwinActivity.DINNER, "Cùng ăn tối",
                    mine = photo, theirs = photo.copy(localTime = "21:00 19/12 (UTC+9)", message = "Ramen", city = "Tokyo"),
                    myConsent = mapOf(UsagePurpose.PRINT to true),
                    partnerConsent = mapOf(UsagePurpose.PRINT to ConsentState.GRANTED)
                )
            )
        ),
        {}, {}, {}
    )
}
