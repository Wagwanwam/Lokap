package vn.nhom2.lokap.feature.city

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Year
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.nhom2.lokap.domain.city.CityRepository
import vn.nhom2.lokap.domain.city.HistoryContent
import vn.nhom2.lokap.domain.city.HistoryItem
import vn.nhom2.lokap.domain.city.HistoryLoad
import vn.nhom2.lokap.domain.city.HistoryStatus
import vn.nhom2.lokap.domain.city.YearKind
import vn.nhom2.lokap.domain.city.YearSpan

/**
 * Góp tư liệu 3 bước: chọn ảnh → năm và nguồn → xác nhận quyền chia sẻ rồi gửi duyệt.
 * Nháp tự lưu trên máy sau mỗi thay đổi; không đọc EXIF làm năm chụp, người góp tự nhập.
 */
@HiltViewModel
class ContributeViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repository: CityRepository
) : ViewModel() {

    private val landmarkId: String = savedState.get<String>("landmarkId").orEmpty()
    private var draftId: String? = savedState.get<String>("draftId")
    private val historyId: String? = savedState.get<String>("historyId")
    private var editing: HistoryItem? = null
    private var saveJob: Job? = null
    private val thisYear = Year.now().value

    private val _uiState = MutableStateFlow(
        ContributeUiState(landmarkName = savedState.get<String>("landmarkName").orEmpty(), isResubmit = historyId != null)
    )
    val uiState: StateFlow<ContributeUiState> = _uiState.asStateFlow()

    private val _effects = Channel<ContributeEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    init {
        when {
            historyId != null -> loadForResubmit(historyId)
            draftId != null -> loadDraft(draftId!!)
        }
    }

    fun onAction(action: ContributeAction) {
        when (action) {
            is ContributeAction.PickImage -> action.uri?.let(::createDraft)
            is ContributeAction.Update -> setContent(action.content)
            is ContributeAction.YearFrom -> setYears(fromText = action.text.digits())
            is ContributeAction.YearTo -> setYears(toText = action.text.digits())
            ContributeAction.Next -> next()
            ContributeAction.Back -> back()
            is ContributeAction.Consent -> _uiState.update { it.copy(consent = action.value) }
            ContributeAction.Submit -> submit()
            ContributeAction.DeleteDraft -> deleteDraft()
            ContributeAction.DismissError -> _uiState.update { it.copy(error = null) }
        }
    }

    private fun loadDraft(id: String) = viewModelScope.launch {
        _uiState.update { it.copy(isLoading = true) }
        val draft = repository.draft(id)
        if (draft == null) {
            draftId = null
            _uiState.update { it.copy(isLoading = false, step = ContributeStep.PICK, error = "Nháp không còn trên máy") }
            return@launch
        }
        _uiState.update {
            it.copy(isLoading = false, step = ContributeStep.INFO, image = draft.imagePath, landmarkName = draft.landmarkName)
                .withContent(draft.content)
        }
    }

    private fun loadForResubmit(id: String) = viewModelScope.launch {
        _uiState.update { it.copy(isLoading = true) }
        val load = repository.observeItem(landmarkId, id).first { it !is HistoryLoad.Loading }
        val item = (load as? HistoryLoad.Loaded)?.item
        if (item == null || item.status != HistoryStatus.NEEDS_INFO) {
            _uiState.update { it.copy(isLoading = false, error = "Tư liệu này không còn chờ bổ sung") }
            _effects.send(ContributeEffect.Close)
            return@launch
        }
        editing = item
        _uiState.update {
            it.copy(isLoading = false, step = ContributeStep.INFO, image = item.imageUrl, reviewNote = item.reviewNote)
                .withContent(item.content)
        }
    }

    private fun createDraft(uri: String) = viewModelScope.launch {
        _uiState.update { it.copy(isBusy = true, error = null) }
        repository.createDraft(landmarkId, _uiState.value.landmarkName, uri)
            .onSuccess { draft ->
                draftId = draft.id
                _uiState.update { it.copy(isBusy = false, step = ContributeStep.INFO, image = draft.imagePath).withContent(draft.content) }
            }
            .onFailure { e -> _uiState.update { it.copy(isBusy = false, error = e.message ?: "Không đọc được ảnh này") } }
    }

    private fun setContent(content: HistoryContent) {
        // Đổi kiểu năm thì giữ số đã gõ, chỉ đổi cách hiểu
        _uiState.update { it.copy(content = content.copy(years = parseYears(content.years.kind, it.yearFromText, it.yearToText)), problem = null) }
        persist()
    }

    private fun setYears(fromText: String? = null, toText: String? = null) {
        _uiState.update {
            val from = fromText ?: it.yearFromText
            val to = toText ?: it.yearToText
            it.copy(yearFromText = from, yearToText = to, problem = null,
                content = it.content.copy(years = parseYears(it.content.years.kind, from, to)))
        }
        persist()
    }

    private fun next() {
        val state = _uiState.value
        if (state.step != ContributeStep.INFO) return
        val problem = state.content.problem(thisYear)
        _uiState.update { if (problem != null) it.copy(problem = problem) else it.copy(step = ContributeStep.CONFIRM, problem = null) }
    }

    private fun back() {
        val state = _uiState.value
        if (state.step == ContributeStep.CONFIRM) {
            _uiState.update { it.copy(step = ContributeStep.INFO, consent = false) }
        } else {
            // Nháp đã tự lưu: thoát không mất gì
            saveNow()
            viewModelScope.launch { _effects.send(ContributeEffect.Close) }
        }
    }

    private fun submit() {
        val state = _uiState.value
        if (state.isBusy || state.step != ContributeStep.CONFIRM) return
        if (!state.consent) {
            _uiState.update { it.copy(problem = "Xác nhận bạn có quyền chia sẻ ảnh này") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            saveJob?.cancel()
            val result = editing?.let { repository.resubmit(it, state.content) }
                ?: draftId?.let { id ->
                    repository.saveDraft(id, state.content)
                    repository.submit(id).map { }
                }
                ?: Result.failure(IllegalStateException("Chưa chọn ảnh"))
            result
                .onSuccess {
                    _uiState.update { it.copy(isBusy = false) }
                    _effects.send(ContributeEffect.Submitted)
                }
                .onFailure { e -> _uiState.update { it.copy(isBusy = false, error = e.message ?: "Chưa gửi được, thử lại sau") } }
        }
    }

    private fun deleteDraft() = viewModelScope.launch {
        saveJob?.cancel()
        draftId?.let { repository.deleteDraft(it) }
        _effects.send(ContributeEffect.Close)
    }

    private fun persist() {
        val id = draftId ?: return
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(SAVE_DELAY_MS)
            repository.saveDraft(id, _uiState.value.content)
        }
    }

    private fun saveNow() {
        val id = draftId ?: return
        saveJob?.cancel()
        val content = _uiState.value.content
        viewModelScope.launch { repository.saveDraft(id, content) }
    }

    private fun ContributeUiState.withContent(content: HistoryContent) = copy(
        content = content,
        yearFromText = content.years.from?.toString().orEmpty(),
        yearToText = content.years.to?.takeIf { content.years.kind == YearKind.RANGE }?.toString().orEmpty()
    )

    private fun String.digits() = filter(Char::isDigit).take(4)

    companion object {
        private const val SAVE_DELAY_MS = 400L

        internal fun parseYears(kind: YearKind, fromText: String, toText: String): YearSpan {
            val from = fromText.toIntOrNull()
            val to = toText.toIntOrNull()
            return when (kind) {
                YearKind.UNKNOWN -> YearSpan.Unknown
                YearKind.EXACT, YearKind.APPROX -> YearSpan(kind, from, from)
                YearKind.RANGE -> YearSpan(kind, from, to)
            }
        }
    }
}
