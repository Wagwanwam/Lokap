package vn.nhom2.lokap.feature.passport

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import coil3.compose.AsyncImage
import vn.nhom2.lokap.core.designsystem.adaptive.ListMaxWidth
import vn.nhom2.lokap.core.designsystem.adaptive.LokapAdaptivePreviews
import vn.nhom2.lokap.core.designsystem.adaptive.centeredMaxWidth
import vn.nhom2.lokap.core.designsystem.component.OfflineBanner
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.core.navigation.Route
import vn.nhom2.lokap.core.navigation.navigateSingleTop
import vn.nhom2.lokap.core.navigation.popBackStackSafely
import vn.nhom2.lokap.data.location.ProvinceCatalog
import vn.nhom2.lokap.domain.model.RegionLevel

fun NavGraphBuilder.footprintsScreen(navController: NavController) {
    composable<Route.Footprints> {
        FootprintsRoute(
            onNavigateBack = { navController.popBackStackSafely() },
            onOpenProvince = { code ->
                navController.navigateSingleTop(Route.RegionAlbum(level = RegionLevel.PROVINCE.name, code = code))
            }
        )
    }
}

@Composable
fun FootprintsRoute(
    onNavigateBack: () -> Unit,
    onOpenProvince: (String) -> Unit,
    viewModel: PassportViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    FootprintsScreen(state = state, onBack = onNavigateBack, onOpenProvince = onOpenProvince, onRetry = viewModel::retry)
}

/** Dấu chân: đủ 34 tỉnh thành, đã đến ở trên, chưa đến để mờ. Chạm tỉnh nào cũng mở album tỉnh đó. */
@Composable
fun FootprintsScreen(
    state: PassportUiState,
    onBack: () -> Unit,
    onOpenProvince: (String) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)),
        containerColor = colors.background,
        topBar = { PassportTopBar(title = "Dấu chân", countLabel = null, onBack = onBack) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .centeredMaxWidth(ListMaxWidth)
        ) {
            if (state.isOffline) OfflineBanner(modifier = Modifier.fillMaxWidth())
            if (PassportLoadOrError(state, onRetry)) return@Column

            val (visited, notVisited) = state.footprints.partition { it.visited }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = spacing.md, vertical = spacing.sm)
            ) {
                item(key = "progress") {
                    FootprintProgress(visited = state.visitedCount, total = state.totalCount)
                }
                if (visited.isNotEmpty()) {
                    item(key = "h_visited") { SectionTitle("Đã đến · ${visited.size}") }
                    items(visited, key = { it.code }) { province ->
                        ProvinceRow(province = province, onClick = { onOpenProvince(province.code) })
                    }
                }
                if (notVisited.isNotEmpty()) {
                    item(key = "h_not_visited") { SectionTitle("Chưa đến · ${notVisited.size}") }
                    items(notVisited, key = { it.code }) { province ->
                        ProvinceRow(province = province, onClick = { onOpenProvince(province.code) })
                    }
                }
            }
        }
    }
}

@Composable
private fun FootprintProgress(visited: Int, total: Int) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = spacing.sm),
        verticalArrangement = Arrangement.spacedBy(spacing.sm)
    ) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
            Text(
                text = "$visited",
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = colors.primary
            )
            Text(
                text = "/$total tỉnh thành",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.textSecondary,
                modifier = Modifier.padding(bottom = 6.dp)
            )
        }
        LinearProgressIndicator(
            progress = { if (total == 0) 0f else visited.toFloat() / total },
            modifier = Modifier
                .fillMaxWidth()
                .clip(CircleShape),
            color = colors.primary,
            trackColor = colors.surfaceHigh,
            strokeCap = StrokeCap.Round,
            drawStopIndicator = {}
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = LokapTheme.colors.textPrimary,
        modifier = Modifier.padding(top = LokapTheme.spacing.lg, bottom = LokapTheme.spacing.xs)
    )
}

@Composable
private fun ProvinceRow(province: ProvinceFootprintUi, onClick: () -> Unit) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(LokapTheme.shapes.card)
            .clickable(role = Role.Button, onClickLabel = "Mở album ${province.name}", onClick = onClick)
            .padding(vertical = spacing.xs, horizontal = spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.md)
    ) {
        if (province.visited) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(LokapTheme.shapes.card)
                    .background(colors.surfaceHigh)
            ) {
                AsyncImage(
                    model = province.coverUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(LokapTheme.shapes.card)
                    .border(1.dp, colors.outline, LokapTheme.shapes.card),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.LocationOn,
                    contentDescription = null,
                    tint = colors.textTertiary,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = province.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (province.visited) FontWeight.SemiBold else FontWeight.Normal,
                color = if (province.visited) colors.textPrimary else colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (province.visited) {
                val since = province.firstVisit?.let { " · từ ${it.toVnDay()}" }.orEmpty()
                Text(
                    text = "${province.postCount} ảnh$since",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = colors.textTertiary,
            modifier = Modifier.size(24.dp)
        )
    }
}

@LokapAdaptivePreviews
@Composable
private fun FootprintsPreview() {
    val provinces = ProvinceCatalog.allProvinces
    val footprints = provinces.mapIndexed { i, p ->
        ProvinceFootprintUi(
            code = p.code,
            name = p.name,
            postCount = if (i < 3) 3 - i else 0,
            coverUrl = null,
            firstVisit = if (i < 3) java.time.Instant.parse("2026-11-0${i + 1}T08:00:00Z") else null,
            lastVisit = null
        )
    }
    LokapTheme {
        FootprintsScreen(
            state = PassportUiState(isLoading = false, footprints = footprints),
            onBack = {},
            onOpenProvince = {},
            onRetry = {}
        )
    }
}
