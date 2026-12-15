package vn.nhom2.lokap.feature.city

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import vn.nhom2.lokap.core.designsystem.adaptive.centeredMaxWidth
import vn.nhom2.lokap.core.designsystem.component.EmptyState
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.core.navigation.CityReshootInboxRoute
import vn.nhom2.lokap.domain.city.CityRepository
import vn.nhom2.lokap.domain.city.ReshootRequest
import vn.nhom2.lokap.domain.city.ReshootStatus
import vn.nhom2.lokap.domain.city.WallClock
import vn.nhom2.lokap.domain.repository.AuthRepository
import vn.nhom2.lokap.domain.repository.SocialRepository

@Immutable
data class ReshootRow(val request: ReshootRequest, val incoming: Boolean, val expired: Boolean, val otherName: String) {
    /** Lời nhờ gửi tới mình, còn hạn, chưa trả lời dứt khoát. */
    val needsMe: Boolean get() = incoming && !expired &&
        (request.status == ReshootStatus.PENDING || request.status == ReshootStatus.LATER)

    val title: String get() =
        if (incoming) "${otherName} nhờ bạn chụp ${request.landmarkName}" else "Bạn nhờ $otherName chụp ${request.landmarkName}"

    val statusLabel: String get() = if (expired && request.status != ReshootStatus.DECLINED) "Đã hết hạn" else request.status.label
}

@Immutable
data class ReshootInboxUiState(val isLoading: Boolean = true, val rows: List<ReshootRow> = emptyList()) {
    val needsMe: Int get() = rows.count { it.needsMe }
}

@HiltViewModel
class ReshootInboxViewModel @Inject constructor(
    repository: CityRepository,
    social: SocialRepository,
    auth: AuthRepository,
    clock: WallClock
) : ViewModel() {
    private val me: String? = auth.currentUser.value?.id

    val uiState: StateFlow<ReshootInboxUiState> = combine(repository.observeReshootInbox(), social.graph) { list, graph ->
        val now = clock.now()
        ReshootInboxUiState(
            isLoading = false,
            rows = list.map { r ->
                val incoming = r.toId == me
                ReshootRow(r, incoming, r.isExpired(now),
                    if (incoming) r.fromName else graph.users[r.toId]?.displayName ?: "bạn")
            }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReshootInboxUiState())
}

/** Dòng "Nhờ chụp tiếp" trong Hộp thư; không có lời nhờ nào thì không hiện. */
@Composable
fun CityReshootInboxEntry(modifier: Modifier = Modifier) {
    if (LocalInspectionMode.current) return
    val navigate = LocalCityNavigator.current ?: return
    val vm: ReshootInboxViewModel = hiltViewModel(key = "city-reshoot-entry")
    val state by vm.uiState.collectAsStateWithLifecycle()
    if (state.rows.isEmpty()) return
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(LokapTheme.shapes.card)
            .background(colors.surfaceHigh)
            .border(1.dp, colors.outline, LokapTheme.shapes.card)
            .clickable(role = Role.Button) { navigate(CityReshootInboxRoute) }
            .padding(horizontal = spacing.md, vertical = spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.sm)
    ) {
        Icon(Icons.Rounded.CameraAlt, contentDescription = null, tint = colors.primary, modifier = Modifier.size(24.dp))
        Text("Nhờ chụp tiếp", style = MaterialTheme.typography.titleSmall, color = colors.textPrimary, modifier = Modifier.weight(1f))
        if (state.needsMe > 0) {
            Text("${state.needsMe}", style = MaterialTheme.typography.labelLarge, color = colors.onPrimary,
                modifier = Modifier.clip(LokapTheme.shapes.pill).background(colors.primary).padding(horizontal = 10.dp, vertical = 2.dp))
        }
    }
}

@Composable
fun ReshootInboxRoute(onBack: () -> Unit, onOpen: (requestId: String) -> Unit, vm: ReshootInboxViewModel = hiltViewModel()) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    Column(Modifier.fillMaxSize().background(colors.background)) {
        CityTopBar("Nhờ chụp tiếp", onBack = onBack)
        when {
            state.isLoading -> Unit
            state.rows.isEmpty() -> EmptyState("Chưa có lời nhờ nào", modifier = Modifier.padding(spacing.lg))
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = spacing.xxl),
                verticalArrangement = Arrangement.spacedBy(spacing.xs)
            ) {
                items(state.rows, key = { it.request.id }) { row ->
                    Column(
                        Modifier.centeredMaxWidth(640.dp).clickable(role = Role.Button) { onOpen(row.request.id) }
                            .padding(horizontal = spacing.lg, vertical = spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(row.title, style = MaterialTheme.typography.titleMedium,
                            color = if (row.needsMe) colors.textPrimary else colors.textSecondary)
                        if (row.request.message.isNotBlank()) {
                            Text("“${row.request.message}”", style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
                        }
                        Text(listOfNotNull(row.statusLabel, row.request.createdAt?.let(::shortTime)).joinToString(" · "),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (row.needsMe) colors.primary else colors.textTertiary)
                    }
                }
            }
        }
    }
}

private val TIME = DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy")

internal fun shortTime(instant: Instant): String = TIME.format(instant.atZone(ZoneId.systemDefault()))
