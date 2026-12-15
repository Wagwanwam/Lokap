package vn.nhom2.lokap.feature.trip

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.collab.TripDateRules
import vn.nhom2.lokap.domain.collab.TripDates

/**
 * 15/12: ô ngày của Album chung. Bấm vào mở cuốn lịch (chỉ dạng lịch, không chuyển sang gõ tay); ngày mà
 * [allowed] từ chối thì mờ và không bấm được. [onClear] khác null thì có nút xoá ngày (ô không bắt buộc).
 * [earliest]: ngày sớm nhất được chọn khi nó có thể trước cả [day] lẫn [opensAt], để lịch lùi tới được năm đó.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DatePickField(
    label: String, day: LocalDate?, allowed: (LocalDate) -> Boolean, opensAt: LocalDate,
    onPick: (LocalDate) -> Unit, modifier: Modifier = Modifier, onClear: (() -> Unit)? = null,
    earliest: LocalDate? = null
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val colors = LokapTheme.colors
    Surface(onClick={ open=true },modifier=modifier.fillMaxWidth(),shape=MaterialTheme.shapes.extraSmall,
        color=colors.surface,border=BorderStroke(1.dp,colors.outline)) {
        Row(Modifier.padding(start=12.dp,end=4.dp,top=8.dp,bottom=8.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Rounded.CalendarMonth,null,Modifier.size(24.dp),tint=colors.primaryText)
            Column(Modifier.weight(1f).padding(vertical=4.dp)) {
                Text(label,style=MaterialTheme.typography.bodySmall,color=colors.textSecondary)
                Text(day?.let { TripDates.show(it.toString()) } ?: "Chọn ngày",style=MaterialTheme.typography.bodyLarge,
                    color=if (day == null) colors.textTertiary else colors.textPrimary)
            }
            if (onClear != null && day != null) IconButton(onClick=onClear) { Icon(Icons.Rounded.Close,"Xoá ngày") }
        }
    }
    if (!open) return
    val years = TripDateRules.pickerYears(day,opensAt,earliest)
    val state = rememberDatePickerState(
        initialSelectedDateMillis=day?.let(TripDateRules::toPickerMillis),
        initialDisplayedMonthMillis=TripDateRules.toPickerMillis(day ?: opensAt),
        yearRange=years,
        selectableDates=object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = allowed(TripDateRules.fromPickerMillis(utcTimeMillis))
            override fun isSelectableYear(year: Int) = year in years
        }
    )
    DatePickerDialog(onDismissRequest={ open=false },
        confirmButton={
            TextButton(onClick={
                state.selectedDateMillis?.let { onPick(TripDateRules.fromPickerMillis(it)) }
                open=false
            },enabled=state.selectedDateMillis != null) { Text("Chọn") }
        },
        dismissButton={ TextButton(onClick={ open=false }) { Text("Huỷ") } }) {
        DatePicker(state=state,showModeToggle=false,
            title={ Text(label,Modifier.padding(start=24.dp,end=12.dp,top=16.dp)) })
    }
}
