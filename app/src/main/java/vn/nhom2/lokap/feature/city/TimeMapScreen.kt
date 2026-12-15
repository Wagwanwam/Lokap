package vn.nhom2.lokap.feature.city

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.EditLocationAlt
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.RateReview
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt
import vn.nhom2.lokap.core.designsystem.adaptive.centeredMaxWidth
import vn.nhom2.lokap.core.designsystem.component.EmptyState
import vn.nhom2.lokap.core.designsystem.component.GhostButton
import vn.nhom2.lokap.core.designsystem.component.GlassChip
import vn.nhom2.lokap.core.designsystem.component.LokapCircleIconButton
import vn.nhom2.lokap.core.designsystem.component.LokapPulseLoader
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.city.HistoryItem

private val ContentMax = 640.dp

@Composable
fun TimeMapRoute(
    onBack: () -> Unit,
    onContribute: () -> Unit,
    onOpenItem: (HistoryItem) -> Unit,
    onMine: () -> Unit,
    onReview: () -> Unit,
    onEditPlace: () -> Unit = {},
    vm: TimeMapViewModel = hiltViewModel()
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    TimeMapScreen(state, vm::onAction, onBack, onContribute, onOpenItem, onMine, onReview, onEditPlace)
}

@Composable
internal fun TimeMapScreen(
    state: TimeMapUiState,
    onAction: (TimeMapAction) -> Unit,
    onBack: () -> Unit,
    onContribute: () -> Unit,
    onOpenItem: (HistoryItem) -> Unit,
    onMine: () -> Unit,
    onReview: () -> Unit,
    onEditPlace: () -> Unit = {}
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    Column(Modifier.fillMaxSize().background(colors.background)) {
        CityTopBar(title = state.landmarkName, subtitle = state.countLabel.takeIf { !state.isEmpty }, onBack = onBack) {
            if (state.isReviewer) {
                LokapCircleIconButton(Icons.Rounded.EditLocationAlt, "Sửa hồ sơ nơi", onEditPlace)
                LokapCircleIconButton(Icons.Rounded.RateReview, "Duyệt tư liệu", onReview)
            }
            LokapCircleIconButton(Icons.Rounded.Inventory2, "Tư liệu của tôi", onMine)
            LokapCircleIconButton(Icons.Rounded.AddPhotoAlternate, "Góp tư liệu", onContribute,
                containerColor = colors.primary, contentColor = colors.onPrimary)
        }
        when {
            state.isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LokapPulseLoader() }
            state.isEmpty -> EmptyState(title = "Chưa có tư liệu", actionLabel = "Góp tư liệu", onActionClick = onContribute,
                modifier = Modifier.padding(spacing.lg))
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = spacing.xxl),
                verticalArrangement = Arrangement.spacedBy(spacing.md)
            ) {
                item("modes") {
                    Row(Modifier.centeredMaxWidth(ContentMax).padding(horizontal = spacing.lg),
                        horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                        TimeMapMode.entries.forEach { mode ->
                            GlassChip(mode.label, selected = state.mode == mode, onClick = { onAction(TimeMapAction.SelectMode(mode)) })
                        }
                    }
                }
                when (state.mode) {
                    TimeMapMode.YEAR -> item("year") { YearPane(state, onAction, onOpenItem) }
                    TimeMapMode.COMPARE -> item("compare") { ComparePane(state, onAction, onOpenItem) }
                    TimeMapMode.CHAIN -> items(state.chain, key = { "chain-" + it.id }) { item ->
                        ChainRow(item) { onOpenItem(item) }
                    }
                }
                if (state.unknownYear.isNotEmpty()) {
                    item("unknown") {
                        Column(Modifier.centeredMaxWidth(ContentMax).padding(horizontal = spacing.lg),
                            verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                            Text("Chưa rõ năm", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                                items(state.unknownYear, key = { it.id }) { HistoryThumb(it) { onOpenItem(it) } }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun YearPane(state: TimeMapUiState, onAction: (TimeMapAction) -> Unit, onOpenItem: (HistoryItem) -> Unit) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    Column(Modifier.centeredMaxWidth(ContentMax).padding(horizontal = spacing.lg),
        verticalArrangement = Arrangement.spacedBy(spacing.md)) {
        val cover = state.cover
        if (cover != null) {
            HistoryPhoto(cover.imageUrl, contentDescription = "Ảnh ${cover.years.label}",
                modifier = Modifier.fillMaxWidth().aspectRatio(4f / 3f).clickable(role = Role.Button) { onOpenItem(cover) })
            HistoryLabels(cover)
            HistoryCredits(cover)
        } else {
            // Năm trống: không lấy ảnh năm khác bù vào, chỉ gợi ý năm gần nhất (A04)
            Column(
                Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(LokapTheme.shapes.card).background(colors.surfaceHigh)
                    .padding(spacing.lg),
                verticalArrangement = Arrangement.spacedBy(spacing.md, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(state.view.emptyMessage, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary,
                    textAlign = TextAlign.Center)
                state.view.nearestYear?.let { near ->
                    GhostButton(text = "Xem năm $near", onClick = { onAction(TimeMapAction.SelectYear(near)) })
                }
            }
        }
        YearBar(
            label = "Năm",
            year = state.year,
            bounds = state.bounds,
            onYear = { onAction(TimeMapAction.SelectYear(it)) }
        )
        val others = state.view.items.filter { it.id != cover?.id }
        if (others.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                items(others, key = { it.id }) { HistoryThumb(it) { onOpenItem(it) } }
            }
        }
        if (state.yearsWithPhotos.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
                items(state.yearsWithPhotos, key = { "y$it" }) { y ->
                    GlassChip("$y", selected = y == state.year, onClick = { onAction(TimeMapAction.SelectYear(y)) })
                }
            }
        }
    }
}

/** Thanh năm: kéo hoặc bấm ‹ › từng năm (dễ dùng với TalkBack). */
@Composable
private fun YearBar(label: String, year: Int, bounds: IntRange, onYear: (Int) -> Unit) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
        LokapCircleIconButton(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "$label trước",
            onClick = { onYear((year - 1).coerceAtLeast(bounds.first)) }, enabled = year > bounds.first, size = 40.dp)
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$year", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
            if (bounds.last > bounds.first) {
                Slider(
                    value = year.toFloat(),
                    onValueChange = { onYear(it.roundToInt()) },
                    valueRange = bounds.first.toFloat()..bounds.last.toFloat(),
                    modifier = Modifier.semantics { contentDescription = "$label $year" }
                )
            }
        }
        LokapCircleIconButton(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "$label sau",
            onClick = { onYear((year + 1).coerceAtMost(bounds.last)) }, enabled = year < bounds.last, size = 40.dp)
    }
}

@Composable
private fun ComparePane(state: TimeMapUiState, onAction: (TimeMapAction) -> Unit, onOpenItem: (HistoryItem) -> Unit) {
    val spacing = LokapTheme.spacing
    val cmp = state.comparison
    Column(Modifier.centeredMaxWidth(ContentMax).padding(horizontal = spacing.lg),
        verticalArrangement = Arrangement.spacedBy(spacing.md)) {
        val older = cmp.older
        val newer = cmp.newer
        if (cmp.sameAngle && older != null && newer != null) {
            BeforeAfter(older, newer)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                CompareSide(state.compareFrom, older, Modifier.weight(1f), onOpenItem)
                CompareSide(state.compareTo, newer, Modifier.weight(1f), onOpenItem)
            }
        }
        YearBar("Năm trước", state.compareFrom, state.bounds) { onAction(TimeMapAction.SelectCompare(it, state.compareTo)) }
        YearBar("Năm sau", state.compareTo, state.bounds) { onAction(TimeMapAction.SelectCompare(state.compareFrom, it)) }
    }
}

@Composable
private fun CompareSide(year: Int, item: HistoryItem?, modifier: Modifier, onOpenItem: (HistoryItem) -> Unit) {
    val colors = LokapTheme.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(LokapTheme.spacing.xs)) {
        if (item != null) {
            HistoryPhoto(item.imageUrl, "Ảnh ${item.years.label}",
                Modifier.fillMaxWidth().aspectRatio(3f / 4f).clickable(role = Role.Button) { onOpenItem(item) }, crop = true)
            HistoryLabels(item)
        } else {
            Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f).clip(LokapTheme.shapes.card).background(colors.surfaceHigh)
                .padding(LokapTheme.spacing.md), contentAlignment = Alignment.Center) {
                Text("Chưa có ảnh năm $year", style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary,
                    textAlign = TextAlign.Center)
            }
        }
    }
}

/** Hai ảnh cùng góc chồng lên nhau; kéo thanh để lộ ảnh mới. */
@Composable
private fun BeforeAfter(older: HistoryItem, newer: HistoryItem) {
    val spacing = LokapTheme.spacing
    var split by remember(older.id, newer.id) { mutableFloatStateOf(0.5f) }
    Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f)) {
            HistoryPhoto(newer.imageUrl, "Ảnh ${newer.years.label}", Modifier.fillMaxSize(), crop = true)
            HistoryPhoto(older.imageUrl, "Ảnh ${older.years.label}",
                Modifier.fillMaxSize().drawWithContent { clipRect(right = size.width * split) { this@drawWithContent.drawContent() } },
                crop = true)
        }
        Slider(value = split, onValueChange = { split = it },
            modifier = Modifier.semantics { contentDescription = "Kéo để so sánh ${older.years.label} với ${newer.years.label}" })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            HistoryLabels(older)
            HistoryLabels(newer)
        }
    }
}

@Composable
private fun ChainRow(item: HistoryItem, onClick: () -> Unit) {
    val spacing = LokapTheme.spacing
    Row(
        Modifier.centeredMaxWidth(ContentMax).padding(horizontal = spacing.lg).clip(LokapTheme.shapes.card)
            .clickable(role = Role.Button, onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HistoryPhoto(item.imageUrl, "Ảnh ${item.years.label}", Modifier.weight(0.4f).aspectRatio(1f), crop = true)
        Column(Modifier.weight(0.6f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
            HistoryLabels(item)
            if (item.content.story.isNotBlank()) {
                Text(item.content.story, style = MaterialTheme.typography.bodySmall, color = LokapTheme.colors.textSecondary,
                    maxLines = 3)
            }
        }
    }
}
