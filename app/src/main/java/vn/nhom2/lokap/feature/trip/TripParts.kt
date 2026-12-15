package vn.nhom2.lokap.feature.trip

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.PendingActions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme

internal fun tripDates(start: String, end: String = start): String {
    val first = runCatching { LocalDate.parse(start) }.getOrNull()
    val last = runCatching { LocalDate.parse(end) }.getOrNull()
    if (first == null || last == null) return if (start == end) start else "$start – $end"
    fun LocalDate.label(pattern: String = "dd/MM/yyyy") = format(DateTimeFormatter.ofPattern(pattern, Locale.ROOT))
    return when {
        first == last -> first.label()
        first.year != last.year -> first.label() + " – " + last.label()
        first.month != last.month -> first.label("dd/MM") + " – " + last.label()
        else -> first.label("dd") + "–" + last.label()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateField(
    label: String, value: String, min: String? = null, max: String? = null,
    onChange: (String) -> Unit
) {
    var show by rememberSaveable { mutableStateOf(false) }
    OutlinedCard(onClick = { show = true }, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = LokapTheme.colors.textSecondary)
                Text(if (value.isBlank()) "Theo ảnh" else tripDates(value))
            }
            Icon(Icons.Rounded.CalendarMonth, null, tint = LokapTheme.colors.primaryText)
        }
    }
    if (show) {
        fun utc(day: String?) = runCatching { LocalDate.parse(day).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrNull()
        val dates = remember(min, max) {
            val from = utc(min) ?: Long.MIN_VALUE
            val until = utc(max) ?: Long.MAX_VALUE
            object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis in from..until
            }
        }
        val state = rememberDatePickerState(initialSelectedDateMillis = utc(value), selectableDates = dates)
        DatePickerDialog(onDismissRequest = { show = false }, confirmButton = {
            TextButton(enabled = state.selectedDateMillis?.let(dates::isSelectableDate) == true, onClick = {
                state.selectedDateMillis?.let {
                    onChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString())
                }
                show = false
            }) { Text("Chọn") }
        }, dismissButton = { TextButton(onClick = { show = false }) { Text("Huỷ") } }) {
            DatePicker(state, showModeToggle = false, title = null, headline = null)
        }
    }
}

@Composable
internal fun DraftButton(size: Int, open: () -> Unit) {
    IconButton(open) {
        BadgedBox(badge = { if (size > 0) Badge { Text(size.toString()) } }) {
            Icon(Icons.Rounded.PendingActions, "Ảnh chờ gửi")
        }
    }
}

