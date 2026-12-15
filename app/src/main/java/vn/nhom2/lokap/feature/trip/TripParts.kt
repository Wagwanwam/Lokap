package vn.nhom2.lokap.feature.trip

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PendingActions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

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

@Composable
internal fun DraftButton(size: Int, open: () -> Unit) {
    IconButton(open) {
        BadgedBox(badge = { if (size > 0) Badge { Text(size.toString()) } }) {
            Icon(Icons.Rounded.PendingActions, "Ảnh chờ gửi")
        }
    }
}

