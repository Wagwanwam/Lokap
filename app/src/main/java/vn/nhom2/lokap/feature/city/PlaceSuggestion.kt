package vn.nhom2.lokap.feature.city

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import vn.nhom2.lokap.core.designsystem.component.GlassChip
import vn.nhom2.lokap.core.designsystem.component.LokapCircleIconButton
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.data.city.CityPrefs
import vn.nhom2.lokap.data.city.SuggestionSession
import vn.nhom2.lokap.domain.city.CityRepository
import vn.nhom2.lokap.domain.city.ElapsedClock
import vn.nhom2.lokap.domain.city.PlaceSuggest
import vn.nhom2.lokap.domain.repository.DeviceLocation
import vn.nhom2.lokap.domain.repository.LandmarkRepository
import vn.nhom2.lokap.domain.repository.LocationRepository

/**
 * Thẻ gợi ý địa danh sau khi chụp (Đợt 4b, ca A02). Không gọi GPS: dùng vị trí màn soạn vừa lấy
 * ([LocationRepository.lastFix]) và chỉ khi màn soạn đã có vị trí ở mức khác "Việt Nam".
 */
@HiltViewModel
class PlaceSuggestionViewModel @Inject constructor(
    private val location: LocationRepository,
    private val landmarks: LandmarkRepository,
    city: CityRepository,
    private val prefs: CityPrefs,
    private val session: SuggestionSession,
    private val clock: ElapsedClock
) : ViewModel() {

    /** Vị trí và giờ lúc màn soạn có vị trí; null = không gợi ý. */
    private val snapshot = MutableStateFlow<Pair<DeviceLocation, Long>?>(null)

    val candidates: StateFlow<List<PlaceSuggest.Candidate>> = combine(
        snapshot, landmarks.landmarks, city.observeProfiles(), prefs.suggestPlaces, session.dismissed
    ) { snap, all, profiles, enabled, dismissed ->
        if (!enabled || snap == null) emptyList()
        else PlaceSuggest.candidates(snap.first, snap.second, all, profiles, dismissed)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** [allowed]: màn soạn đã có vị trí, không ở mức "Việt Nam", không phải ảnh gắn sẵn địa danh hay gửi riêng. */
    fun evaluate(allowed: Boolean) {
        if (!allowed || !prefs.suggestPlaces.value) {
            snapshot.value = null
            return
        }
        val fix = location.lastFix() ?: return
        snapshot.value = fix to clock.now()
        viewModelScope.launch { landmarks.refresh(force = false) }
    }

    fun dismiss() {
        session.dismiss(candidates.value.map { it.landmark.id })
    }

    fun picked() {
        snapshot.value = null
    }
}

@Composable
fun CityPlaceSuggestion(allowed: Boolean, onPick: (landmarkId: String) -> Unit, modifier: Modifier = Modifier) {
    if (LocalInspectionMode.current) return
    val vm: PlaceSuggestionViewModel = hiltViewModel()
    LaunchedEffect(allowed) { vm.evaluate(allowed) }
    val candidates by vm.candidates.collectAsStateWithLifecycle()
    if (candidates.isEmpty()) return
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    Column(
        modifier
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .padding(horizontal = spacing.lg)
            .clip(LokapTheme.shapes.card)
            .background(colors.surfaceHigh)
            .border(1.dp, colors.outline, LokapTheme.shapes.card)
            .padding(start = spacing.md, top = spacing.xs, bottom = spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.xs)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (candidates.size == 1) "Chụp ở ${candidates.single().landmark.name}?" else "Bạn chụp ở đâu?",
                style = MaterialTheme.typography.titleSmall, color = colors.textPrimary, modifier = Modifier.weight(1f)
            )
            LokapCircleIconButton(Icons.Rounded.Close, "Bỏ qua gợi ý", onClick = vm::dismiss, size = 40.dp,
                containerColor = colors.surfaceHigh)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
            candidates.forEach { c ->
                GlassChip(c.landmark.name, leadingIcon = Icons.Rounded.Place, onClick = {
                    vm.picked()
                    onPick(c.landmark.id)
                })
            }
        }
        Text("Gắn vào địa danh thì ảnh công khai", style = MaterialTheme.typography.labelSmall, color = colors.textTertiary)
    }
}

// ---------- Công tắc trong Cài đặt ----------

@HiltViewModel
class CitySettingsViewModel @Inject constructor(private val prefs: CityPrefs) : ViewModel() {
    val suggestPlaces: StateFlow<Boolean> = prefs.suggestPlaces
    fun set(enabled: Boolean) = prefs.setSuggestPlaces(enabled)
}

/** Công tắc "Gợi ý địa danh" đặt trong một dòng Cài đặt của nhóm. */
@Composable
fun CityPlaceSuggestionSwitch() {
    if (LocalInspectionMode.current) {
        Switch(checked = true, onCheckedChange = null)
        return
    }
    val vm: CitySettingsViewModel = hiltViewModel()
    val enabled by vm.suggestPlaces.collectAsStateWithLifecycle()
    Switch(checked = enabled, onCheckedChange = vm::set)
}
