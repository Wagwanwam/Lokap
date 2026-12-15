package vn.nhom2.lokap.feature.city

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import vn.nhom2.lokap.core.designsystem.adaptive.centeredMaxWidth
import vn.nhom2.lokap.core.designsystem.component.GhostButton
import vn.nhom2.lokap.core.designsystem.component.GlassChip
import vn.nhom2.lokap.core.designsystem.component.LokapCircleIconButton
import vn.nhom2.lokap.core.designsystem.component.LokapPulseLoader
import vn.nhom2.lokap.core.designsystem.component.PinkButton
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.city.Edition
import vn.nhom2.lokap.domain.city.HistoryContent
import vn.nhom2.lokap.domain.city.YearKind

private val FormMax = 560.dp

@Composable
fun ContributeRoute(onClose: () -> Unit, onSubmitted: () -> Unit, vm: ContributeViewModel = hiltViewModel()) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(vm) {
        vm.effects.collect { effect ->
            when (effect) {
                ContributeEffect.Close -> onClose()
                ContributeEffect.Submitted -> onSubmitted()
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        vm.onAction(ContributeAction.PickImage(uri?.toString()))
    }
    BackHandler(enabled = state.step != ContributeStep.PICK) { vm.onAction(ContributeAction.Back) }
    ContributeScreen(
        state = state,
        onAction = vm::onAction,
        onPick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        onClose = onClose
    )
}

@Composable
internal fun ContributeScreen(
    state: ContributeUiState,
    onAction: (ContributeAction) -> Unit,
    onPick: () -> Unit,
    onClose: () -> Unit
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    val stepNumber = state.step.ordinal + 1
    Column(Modifier.fillMaxSize().background(colors.background).imePadding()) {
        CityTopBar(
            title = if (state.isResubmit) "Bổ sung tư liệu" else "Góp tư liệu",
            subtitle = "${state.landmarkName} · Bước $stepNumber/3",
            onBack = { if (state.step == ContributeStep.PICK) onClose() else onAction(ContributeAction.Back) }
        ) {
            if (!state.isResubmit && state.step != ContributeStep.PICK) {
                LokapCircleIconButton(Icons.Rounded.DeleteOutline, "Xoá nháp", { onAction(ContributeAction.DeleteDraft) })
            }
        }
        if (state.isLoading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LokapPulseLoader() }
            return@Column
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).centeredMaxWidth(FormMax).padding(horizontal = spacing.lg),
            verticalArrangement = Arrangement.spacedBy(spacing.md)
        ) {
            when (state.step) {
                ContributeStep.PICK -> PickStep(state.isBusy, onPick)
                ContributeStep.INFO -> InfoStep(state, onAction)
                ContributeStep.CONFIRM -> ConfirmStep(state, onAction)
            }
            val message = state.problem ?: state.error
            if (message != null) Text(message, style = MaterialTheme.typography.bodyMedium, color = colors.error)
        }
        if (state.step != ContributeStep.PICK) {
            Box(Modifier.centeredMaxWidth(FormMax).padding(spacing.lg).navigationBarsPadding()) {
                if (state.step == ContributeStep.INFO) {
                    PinkButton("Tiếp", onClick = { onAction(ContributeAction.Next) }, modifier = Modifier.fillMaxWidth())
                } else {
                    PinkButton("Gửi duyệt", onClick = { onAction(ContributeAction.Submit) }, loading = state.isBusy,
                        enabled = state.consent, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun PickStep(isBusy: Boolean, onPick: () -> Unit) {
    val colors = LokapTheme.colors
    Text("Ảnh cũ của nơi này: ảnh giấy đã quét, ảnh gia đình, ảnh bạn tự chụp.",
        style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
    Text("Ảnh được gửi dưới dạng bản sao riêng, đã bỏ vị trí GPS trong ảnh. Bài đăng gốc (nếu có) không bị đổi.",
        style = MaterialTheme.typography.bodySmall, color = colors.textTertiary)
    PinkButton("Chọn ảnh", onClick = onPick, loading = isBusy, leadingIcon = Icons.Rounded.PhotoLibrary,
        modifier = Modifier.fillMaxWidth())
}

@Composable
private fun InfoStep(state: ContributeUiState, onAction: (ContributeAction) -> Unit) {
    val spacing = LokapTheme.spacing
    val colors = LokapTheme.colors
    val c = state.content
    fun update(block: HistoryContent.() -> HistoryContent) = onAction(ContributeAction.Update(c.block()))
    HistoryPhoto(state.image, "Ảnh đang góp", Modifier.fillMaxWidth().aspectRatio(4f / 3f))
    state.reviewNote?.let { note ->
        Text("Người duyệt: $note", style = MaterialTheme.typography.bodyMedium, color = colors.accentYellowStrong)
    }
    Text("Năm chụp", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        listOf(YearKind.EXACT to "Đúng năm", YearKind.APPROX to "Khoảng", YearKind.RANGE to "Từ năm…đến", YearKind.UNKNOWN to "Chưa rõ")
            .forEach { (kind, label) ->
                GlassChip(label, selected = c.years.kind == kind,
                    onClick = { update { copy(years = c.years.copy(kind = kind)) } })
            }
    }
    if (c.years.kind != YearKind.UNKNOWN) {
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
            OutlinedTextField(
                value = state.yearFromText, onValueChange = { onAction(ContributeAction.YearFrom(it)) },
                label = { Text(if (c.years.kind == YearKind.RANGE) "Từ năm" else "Năm") },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f)
            )
            if (c.years.kind == YearKind.RANGE) {
                OutlinedTextField(
                    value = state.yearToText, onValueChange = { onAction(ContributeAction.YearTo(it)) },
                    label = { Text("Đến năm") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f)
                )
            }
        }
    }
    OutlinedTextField(c.source, { update { copy(source = it.take(HistoryContent.SOURCE_MAX)) } },
        label = { Text("Nguồn ảnh") }, placeholder = { Text("Album gia đình, ảnh tự chụp…") },
        modifier = Modifier.fillMaxWidth())
    OutlinedTextField(c.originalAuthor, { update { copy(originalAuthor = it.take(HistoryContent.AUTHOR_MAX)) } },
        label = { Text("Tác giả gốc (nếu biết)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(c.angle, { update { copy(angle = it.take(HistoryContent.ANGLE_MAX)) } },
        label = { Text("Góc chụp") }, placeholder = { Text("Bờ Đông, cổng chính…") }, singleLine = true,
        modifier = Modifier.fillMaxWidth())
    OutlinedTextField(c.story, { update { copy(story = it.take(HistoryContent.STORY_MAX)) } },
        label = { Text("Câu chuyện") }, minLines = 2, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(c.placeNote, { update { copy(placeNote = it.take(HistoryContent.PLACE_NOTE_MAX)) } },
        label = { Text("Nơi này đã đổi tên hoặc đóng cửa? (nếu biết)") }, modifier = Modifier.fillMaxWidth())
    Text("Ảnh đã chỉnh?", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        listOf(Edition.ORIGINAL to "Ảnh gốc", Edition.RESTORED to "Bản phục hồi", Edition.COLORIZED to "Bản tô màu")
            .forEach { (edition, label) ->
                GlassChip(label, selected = c.edition == edition, onClick = { update { copy(edition = edition) } })
            }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
        Text("Cho người khác chụp lại góc này", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary,
            modifier = Modifier.weight(1f))
        Switch(checked = c.allowReshoot, onCheckedChange = { update { copy(allowReshoot = it) } })
    }
}

@Composable
private fun ConfirmStep(state: ContributeUiState, onAction: (ContributeAction) -> Unit) {
    val colors = LokapTheme.colors
    val c = state.content
    HistoryPhoto(state.image, "Ảnh đang góp", Modifier.fillMaxWidth().aspectRatio(4f / 3f))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(LokapTheme.spacing.xs)) {
        LabelPill(c.years.normalized().label, strong = c.years.isEstimate)
        c.edition.label?.let { LabelPill(it, strong = true) }
        if (c.angle.isNotBlank()) LabelPill(c.angle)
    }
    Text("Nguồn: ${c.source}", style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
    Text("Người duyệt xem trước khi công khai. Chờ duyệt thì chỉ bạn thấy.",
        style = MaterialTheme.typography.bodySmall, color = colors.textTertiary)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = state.consent, onCheckedChange = { onAction(ContributeAction.Consent(it)) })
        Text("Tôi có quyền chia sẻ ảnh này và đồng ý công khai sau khi được duyệt",
            style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
    }
    if (!state.isResubmit) GhostButton("Sửa thông tin", onClick = { onAction(ContributeAction.Back) }, modifier = Modifier.fillMaxWidth())
}
