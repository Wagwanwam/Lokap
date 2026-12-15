package vn.nhom2.lokap.feature.city

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import vn.nhom2.lokap.core.designsystem.component.LokapCircleIconButton
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.core.navigation.CityTimeMapRoute
import vn.nhom2.lokap.core.navigation.Route
import vn.nhom2.lokap.core.navigation.navigateSingleTop
import vn.nhom2.lokap.domain.city.ApprovedHistory
import vn.nhom2.lokap.domain.city.CityRepository
import vn.nhom2.lokap.domain.city.HistoryItem
import vn.nhom2.lokap.domain.city.HistoryStatus
import vn.nhom2.lokap.domain.city.TimeMap
import vn.nhom2.lokap.domain.city.PlaceProfile
import vn.nhom2.lokap.domain.city.PlaceStatus
import vn.nhom2.lokap.domain.model.Landmark
import vn.nhom2.lokap.domain.repository.LandmarkRepository

// ---------- Điểm vào từ màn của nhóm (một dòng gọi, không sửa ViewModel của màn đó) ----------

/** Màn của nhóm bọc nội dung bằng [ProvideCityNavigator] để nút tư liệu mở được màn Thành phố. */
val LocalCityNavigator = staticCompositionLocalOf<((Route) -> Unit)?> { null }

@Composable
fun ProvideCityNavigator(navController: NavController, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalCityNavigator provides { route -> navController.navigateCity(route) }, content = content)
}

/**
 * Mở địa danh khác từ màn địa danh ("Nay là", "Trước đây") không dùng singleTop: cùng loại route nên singleTop
 * giữ lại entry cũ (cùng ViewModel và savedState), màn vẫn hiện nơi cũ.
 */
internal fun NavController.navigateCity(route: Route) {
    if (route is Route.Landmark) navigate(route) else navigateSingleTop(route)
}

/** Tình trạng nơi hiện dưới nút "Qua năm tháng": nhãn đóng cửa, tên cũ, nơi trước và sau (A05). */
data class PlaceStatusView(
    val profile: PlaceProfile,
    val successor: Landmark?,
    val predecessor: Landmark?
) {
    /** Có gì để hiện: hồ sơ đang mở, không tên cũ, không nơi trước/sau thì không hiện gì. */
    val isVisible: Boolean get() = profile.status.isGone || profile.status == PlaceStatus.UNVERIFIED ||
        profile.names.isNotEmpty() || successor != null || predecessor != null
}

@HiltViewModel
class CityEntryViewModel @Inject constructor(
    repository: CityRepository,
    landmarks: LandmarkRepository
) : ViewModel() {
    private val landmarkId = MutableStateFlow<String?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val approved: StateFlow<ApprovedHistory?> = landmarkId.filterNotNull()
        .flatMapLatest { repository.observeApproved(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val place: StateFlow<PlaceStatusView?> = landmarkId.filterNotNull()
        .flatMapLatest { id -> repository.observeProfile(id) }
        .combine(landmarks.landmarks) { profile, all ->
            profile?.let { p ->
                PlaceStatusView(p, all.firstOrNull { it.id == p.successorId }, all.firstOrNull { it.id == p.predecessorId })
            }?.takeIf { it.isVisible }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun bind(id: String) {
        landmarkId.value = id
    }
}

/** Nút "Qua năm tháng · 12 tư liệu" trên màn địa danh. Số đếm chỉ tính tư liệu đã duyệt. */
@Composable
fun CityTimeMapEntry(landmarkId: String, landmarkName: String, modifier: Modifier = Modifier) {
    // Preview và màn không bọc ProvideCityNavigator thì không hiện, không tạo ViewModel
    val navigate = LocalCityNavigator.current ?: return
    CityTimeMapEntry(landmarkId, landmarkName, navigate, modifier, hiltViewModel(key = "city-entry-$landmarkId"))
}

@Composable
private fun CityTimeMapEntry(
    landmarkId: String,
    landmarkName: String,
    navigate: (Route) -> Unit,
    modifier: Modifier,
    vm: CityEntryViewModel
) {
    LaunchedEffect(landmarkId) { vm.bind(landmarkId) }
    val approved by vm.approved.collectAsStateWithLifecycle()
    val place by vm.place.collectAsStateWithLifecycle()
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    val count = approved?.let { if (it.items.isEmpty()) null else TimeMap.countLabel(it) }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        place?.let { PlaceStatusBlock(it, navigate) }
        EntryButton(count, modifier) { navigate(CityTimeMapRoute(landmarkId, landmarkName)) }
    }
}

/** Nơi đã đóng cửa chỉ có nhãn và liên kết, không có nút mời ghé hay dẫn đường. */
@Composable
private fun PlaceStatusBlock(view: PlaceStatusView, navigate: (Route) -> Unit) {
    val colors = LokapTheme.colors
    val p = view.profile
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (p.status != PlaceStatus.OPEN) {
            Text(p.statusLabel, style = MaterialTheme.typography.labelLarge,
                color = if (p.status.isGone) colors.accentYellowStrong else colors.textSecondary)
        }
        if (p.names.isNotEmpty()) {
            Text("Tên cũ: " + p.names.joinToString(" · ") { listOf(it.name, it.period).filter(String::isNotBlank).joinToString(" ") },
                style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
        }
        view.successor?.let { next ->
            Text("Nay là: ${next.name}", style = MaterialTheme.typography.labelLarge, color = colors.primary,
                modifier = Modifier.clip(LokapTheme.shapes.pill).clickable(role = Role.Button) { navigate(Route.Landmark(id = next.id)) }
                    .heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 12.dp))
        }
        view.predecessor?.let { prev ->
            Text("Trước đây: ${prev.name}", style = MaterialTheme.typography.labelLarge, color = colors.primary,
                modifier = Modifier.clip(LokapTheme.shapes.pill).clickable(role = Role.Button) { navigate(Route.Landmark(id = prev.id)) }
                    .heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 12.dp))
        }
    }
}

@Composable
private fun EntryButton(count: String?, modifier: Modifier, onClick: () -> Unit) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(LokapTheme.shapes.pill)
            .background(colors.surfaceHigh)
            .border(1.dp, colors.outline, LokapTheme.shapes.pill)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = spacing.lg, vertical = spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.sm)
    ) {
        Icon(Icons.Rounded.History, contentDescription = null, tint = colors.primary, modifier = Modifier.size(24.dp))
        Text("Qua năm tháng", style = MaterialTheme.typography.labelLarge, color = colors.textPrimary)
        if (count != null) Text(count, style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
    }
}

// ---------- Thành phần dùng chung trong feature/city ----------

@Composable
internal fun CityTopBar(
    title: String,
    onBack: () -> Unit,
    subtitle: String? = null,
    actions: @Composable () -> Unit = {}
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = spacing.md, vertical = spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.sm)
    ) {
        LokapCircleIconButton(icon = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại", onClick = onBack)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = colors.textPrimary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.labelMedium, color = colors.textSecondary, maxLines = 1)
            }
        }
        actions()
    }
}

/** Ảnh tư liệu giữ tỉ lệ gốc (không cắt). [image] là URL https hoặc đường dẫn nháp trên máy. */
@Composable
internal fun HistoryPhoto(
    image: String?,
    contentDescription: String,
    modifier: Modifier = Modifier,
    crop: Boolean = false
) {
    val colors = LokapTheme.colors
    Box(modifier.clip(LokapTheme.shapes.card).background(colors.surfaceHigh), contentAlignment = Alignment.Center) {
        if (image != null) {
            AsyncImage(
                model = if (image.startsWith("https://")) image else File(image),
                contentDescription = contentDescription,
                contentScale = if (crop) ContentScale.Crop else ContentScale.Fit,
                modifier = Modifier.matchParentSize()
            )
        }
    }
}

/** Nhãn bắt buộc: năm (ước lượng hay chính xác), bản phục hồi/tô màu, góc chụp. */
@Composable
internal fun HistoryLabels(item: HistoryItem, modifier: Modifier = Modifier, showStatus: Boolean = false) {
    val spacing = LokapTheme.spacing
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(spacing.xs), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        if (showStatus && item.status != HistoryStatus.APPROVED) StatusPill(item.status)
        LabelPill(item.years.label, strong = item.years.isEstimate)
        item.content.edition.label?.let { LabelPill(it, strong = true) }
        if (item.content.angle.isNotBlank()) LabelPill(item.content.angle)
    }
}

@Composable
internal fun LabelPill(text: String, strong: Boolean = false) {
    val colors = LokapTheme.colors
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = if (strong) colors.accentYellowStrong else colors.textSecondary,
        modifier = Modifier
            .clip(LokapTheme.shapes.pill)
            .background(colors.surfaceHigh)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    )
}

@Composable
internal fun StatusPill(status: HistoryStatus) {
    val colors = LokapTheme.colors
    val tint = when (status) {
        HistoryStatus.APPROVED -> colors.success
        HistoryStatus.NEEDS_INFO -> colors.accentYellowStrong
        HistoryStatus.WITHDRAWN -> colors.textTertiary
        HistoryStatus.PENDING -> colors.primary
    }
    Text(
        text = status.label,
        style = MaterialTheme.typography.labelMedium,
        color = tint,
        modifier = Modifier
            .clip(LokapTheme.shapes.pill)
            .border(1.dp, tint, LokapTheme.shapes.pill)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    )
}

/** Dòng nhỏ dưới ảnh: tác giả gốc, nguồn, người góp. */
@Composable
internal fun HistoryCredits(item: HistoryItem, modifier: Modifier = Modifier) {
    val colors = LokapTheme.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (item.content.originalAuthor.isNotBlank()) {
            Text("Tác giả: ${item.content.originalAuthor}", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
        }
        if (item.content.source.isNotBlank()) {
            Text("Nguồn: ${item.content.source}", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
        }
        Text("Góp bởi @${item.author.username}", style = MaterialTheme.typography.bodySmall, color = colors.textTertiary)
    }
}

/** Hàng ảnh nhỏ bấm được (các ảnh khác cùng năm, nhóm "Chưa rõ năm"). */
@Composable
internal fun HistoryThumb(item: HistoryItem, onClick: () -> Unit) {
    val spacing = LokapTheme.spacing
    Column(
        Modifier
            .width(112.dp)
            .clip(LokapTheme.shapes.card)
            .clickable(role = Role.Button, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(spacing.xs)
    ) {
        HistoryPhoto(item.imageUrl, contentDescription = "Ảnh ${item.years.label}", crop = true,
            modifier = Modifier.fillMaxWidth().size(112.dp))
        Text(item.years.label, style = MaterialTheme.typography.labelSmall, color = LokapTheme.colors.textSecondary, maxLines = 1)
        Spacer(Modifier.size(2.dp))
    }
}
