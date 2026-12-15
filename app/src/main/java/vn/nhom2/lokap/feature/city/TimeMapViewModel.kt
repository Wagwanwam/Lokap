package vn.nhom2.lokap.feature.city

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Year
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import vn.nhom2.lokap.domain.city.ApprovedHistory
import vn.nhom2.lokap.domain.city.CityRepository
import vn.nhom2.lokap.domain.city.TimeMap
import vn.nhom2.lokap.domain.city.YearSpan

/** Thanh năm, so sánh và chuỗi thay đổi. Chỉ dùng tư liệu đã duyệt (repository đã lọc). */
@HiltViewModel
class TimeMapViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repository: CityRepository
) : ViewModel() {

    // Đọc theo tên tham số của CityTimeMapRoute (toRoute cần Bundle, không chạy trong unit test)
    private val landmarkId: String = savedState.get<String>("landmarkId").orEmpty()
    private val landmarkName: String = savedState.get<String>("landmarkName").orEmpty()
    private val thisYear: Int = Year.now().value

    private data class Selection(
        val mode: TimeMapMode = TimeMapMode.YEAR,
        /** null = chưa chọn: mở màn ở năm có ảnh gần nhất với năm nay. */
        val year: Int? = null,
        val compare: Pair<Int, Int>? = null
    )

    private val selection = MutableStateFlow(Selection())
    private val reviewer = MutableStateFlow(false)
    private val loaded = MutableStateFlow<ApprovedHistory?>(null)

    val uiState: StateFlow<TimeMapUiState> = combine(loaded, selection, reviewer) { approved, sel, isReviewer ->
        build(approved, sel, isReviewer)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TimeMapUiState(landmarkName = landmarkName))

    init {
        viewModelScope.launch { repository.observeApproved(landmarkId).collect { loaded.value = it } }
        viewModelScope.launch { reviewer.value = repository.isReviewer() }
    }

    fun onAction(action: TimeMapAction) {
        when (action) {
            is TimeMapAction.SelectMode -> selection.value = selection.value.copy(mode = action.mode)
            is TimeMapAction.SelectYear -> selection.value = selection.value.copy(year = action.year)
            is TimeMapAction.SelectCompare -> selection.value = selection.value.copy(compare = action.from to action.to)
        }
    }

    private fun build(approved: ApprovedHistory?, sel: Selection, isReviewer: Boolean): TimeMapUiState {
        if (approved == null) return TimeMapUiState(landmarkName = landmarkName, isReviewer = isReviewer)
        val items = approved.items
        val withPhotos = TimeMap.yearsWithPhotos(items)
        val photoBounds = TimeMap.bounds(items, thisYear)
        // Năm đã chọn giữ nguyên khi ảnh sớm nhất bị rút: năm đó hiện "Chưa có ảnh", không nhảy sang năm khác
        val chosen = listOfNotNull(sel.year, sel.compare?.first, sel.compare?.second).filter { it >= YearSpan.MIN_YEAR }
        val bounds = minOf(photoBounds.first, chosen.minOrNull() ?: photoBounds.first)..thisYear
        val year = (sel.year ?: TimeMap.nearestYear(items, thisYear) ?: thisYear).coerceIn(bounds)
        val view = TimeMap.view(items, year)
        val (from, to) = sel.compare ?: ((withPhotos.firstOrNull() ?: bounds.first) to (withPhotos.lastOrNull() ?: thisYear))
        return TimeMapUiState(
            landmarkName = landmarkName,
            isLoading = false,
            countLabel = TimeMap.countLabel(approved),
            mode = sel.mode,
            bounds = bounds,
            yearsWithPhotos = withPhotos,
            year = year,
            view = view,
            cover = TimeMap.cover(items, year),
            compareFrom = from.coerceIn(bounds),
            compareTo = to.coerceIn(bounds),
            comparison = TimeMap.compare(items, from.coerceIn(bounds), to.coerceIn(bounds)),
            chain = TimeMap.chain(items),
            unknownYear = TimeMap.unknown(items),
            isReviewer = isReviewer
        )
    }
}
