package vn.nhom2.lokap.feature.twinshot

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import vn.nhom2.lokap.core.designsystem.adaptive.FormMaxWidth
import vn.nhom2.lokap.core.designsystem.adaptive.centeredMaxWidth
import vn.nhom2.lokap.core.designsystem.component.GlassChip
import vn.nhom2.lokap.core.designsystem.component.PinkButton
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.twinshot.TwinActivity
import vn.nhom2.lokap.domain.twinshot.TwinMode
import vn.nhom2.lokap.domain.twinshot.TwinRepeat

private val DATE_TEXT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")
private val TIME_TEXT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/**
 * Trình sửa lịch (CONTRACT §5.6 EDITOR): 5 thẻ hoạt động + các ô. Ngày giờ nhập theo đồng hồ của máy;
 * "Chỉ lần này" chỉ đổi ngày giờ.
 */
@Composable
internal fun TwinScheduleEditor(
    editor: TwinEditorState,
    isBusy: Boolean,
    onAction: (TwinShotHomeAction) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    var pickDate by rememberSaveable { mutableStateOf(false) }
    var pickTime by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .centeredMaxWidth(FormMaxWidth)
            .padding(horizontal = spacing.lg)
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(spacing.md)
    ) {
        if (!editor.timeOnly) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm)
            ) {
                TwinActivity.entries.forEach { activity ->
                    ActivityCard(activity, selected = activity == editor.activity) { onAction(TwinShotHomeAction.PickActivity(activity)) }
                }
            }
            Text(editor.activity.howTo, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
            OutlinedTextField(
                value = editor.title, onValueChange = { onAction(TwinShotHomeAction.SetTitle(it)) },
                label = { Text("Tên hoạt động") }, singleLine = true, modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = editor.prompt, onValueChange = { onAction(TwinShotHomeAction.SetPrompt(it)) },
                label = { Text("Câu hỏi") }, minLines = 2, modifier = Modifier.fillMaxWidth()
            )
        } else {
            Text(editor.title, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
            GlassChip(
                label = "Ngày ${editor.date.format(DATE_TEXT)}", leadingIcon = Icons.Rounded.Event,
                onClick = { pickDate = true }
            )
            GlassChip(
                label = "Giờ ${editor.time.format(TIME_TEXT)}", leadingIcon = Icons.Rounded.Schedule,
                onClick = { pickTime = true }
            )
        }
        Text(
            "Theo giờ máy: ${ZoneId.systemDefault().id}",
            style = MaterialTheme.typography.labelMedium, color = colors.textSecondary
        )

        if (!editor.timeOnly) {
            OutlinedTextField(
                value = editor.durationText, onValueChange = { onAction(TwinShotHomeAction.SetDuration(it)) },
                label = { Text("Thời lượng (phút)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth()
            )
            Text("Kiểu chụp", style = MaterialTheme.typography.labelLarge, color = colors.textPrimary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                TwinMode.entries.forEach { mode ->
                    GlassChip(label = mode.label, selected = mode == editor.mode, onClick = { onAction(TwinShotHomeAction.SetMode(mode)) })
                }
            }
            if (editor.mode == TwinMode.RELAY) {
                OutlinedTextField(
                    value = editor.relayHoursText, onValueChange = { onAction(TwinShotHomeAction.SetRelayHours(it)) },
                    label = { Text("Hạn Tiếp nối (giờ)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth()
                )
            }
            Text("Lặp lại", style = MaterialTheme.typography.labelLarge, color = colors.textPrimary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                TwinRepeat.entries.forEach { repeat ->
                    GlassChip(
                        label = repeat.label, selected = repeat == editor.repeat,
                        onClick = { onAction(TwinShotHomeAction.SetRepeat(repeat)) }
                    )
                }
            }
        }

        editor.error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.error) }
        PinkButton(
            text = "Gửi đề xuất", onClick = { onAction(TwinShotHomeAction.SubmitEditor) },
            loading = isBusy, enabled = !isBusy, modifier = Modifier.fillMaxWidth().padding(bottom = spacing.lg)
        )
    }

    if (pickDate) {
        TwinDateDialog(editor.date, onPick = { onAction(TwinShotHomeAction.SetDate(it)); pickDate = false }, onDismiss = { pickDate = false })
    }
    if (pickTime) {
        TwinTimeDialog(editor.time, onPick = { onAction(TwinShotHomeAction.SetTime(it)); pickTime = false }, onDismiss = { pickTime = false })
    }
}

@Composable
private fun ActivityCard(activity: TwinActivity, selected: Boolean, onClick: () -> Unit) {
    val colors = LokapTheme.colors
    val shape = LokapTheme.shapes.card
    Column(
        modifier = Modifier
            .widthIn(min = 104.dp, max = 132.dp)
            .clip(shape)
            .background(if (selected) colors.primarySoft else colors.surfaceHigh)
            .border(if (selected) 1.5.dp else 1.dp, if (selected) colors.primary else colors.outline, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = activity.title
                this.selected = selected
            }
            .padding(LokapTheme.spacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(LokapTheme.spacing.xs)
    ) {
        Icon(
            activity.icon, contentDescription = null, modifier = Modifier.size(28.dp),
            tint = if (selected) colors.onPrimarySoft else colors.primary
        )
        Text(
            activity.title, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
            color = if (selected) colors.onPrimarySoft else colors.textPrimary, maxLines = 2
        )
        Text(
            "${activity.durationMin} phút", style = MaterialTheme.typography.labelSmall,
            color = if (selected) colors.onPrimarySoft else colors.textSecondary
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TwinDateDialog(date: LocalDate, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    // DatePicker làm việc với mốc 00:00 UTC của mỗi ngày.
    val todayUtc = LocalDate.now().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val state = rememberDatePickerState(
        initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis >= todayUtc
        }
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) } ?: onDismiss()
            }) { Text("Chọn") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Huỷ") } }
    ) {
        DatePicker(state = state, title = { Text("Ngày", modifier = Modifier.padding(start = 24.dp, top = 16.dp)) })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TwinTimeDialog(time: LocalTime, onPick: (LocalTime) -> Unit, onDismiss: () -> Unit) {
    val state = rememberTimePickerState(initialHour = time.hour, initialMinute = time.minute, is24Hour = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Giờ") },
        text = { TimePicker(state = state) },
        confirmButton = { TextButton(onClick = { onPick(LocalTime.of(state.hour, state.minute)) }) { Text("Chọn") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Huỷ") } }
    )
}
