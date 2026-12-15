package vn.nhom2.lokap.feature.city

import androidx.compose.runtime.Immutable
import vn.nhom2.lokap.domain.city.HistoryItem
import vn.nhom2.lokap.domain.city.TimeMap

enum class TimeMapMode(val label: String) { YEAR("Theo năm"), COMPARE("So sánh"), CHAIN("Chuỗi") }

@Immutable
data class TimeMapUiState(
    val landmarkName: String = "",
    val isLoading: Boolean = true,
    val countLabel: String = "",
    val mode: TimeMapMode = TimeMapMode.YEAR,
    val bounds: IntRange = 1990..2026,
    val yearsWithPhotos: List<Int> = emptyList(),
    val year: Int = 2026,
    val view: TimeMap.YearView = TimeMap.YearView(2026, emptyList(), null),
    val cover: HistoryItem? = null,
    val compareFrom: Int = 1990,
    val compareTo: Int = 2026,
    val comparison: TimeMap.Comparison = TimeMap.Comparison(null, null, false),
    val chain: List<HistoryItem> = emptyList(),
    val unknownYear: List<HistoryItem> = emptyList(),
    val isReviewer: Boolean = false
) {
    val isEmpty: Boolean get() = !isLoading && chain.isEmpty() && unknownYear.isEmpty()
}

sealed interface TimeMapAction {
    data class SelectMode(val mode: TimeMapMode) : TimeMapAction
    data class SelectYear(val year: Int) : TimeMapAction
    data class SelectCompare(val from: Int, val to: Int) : TimeMapAction
}
