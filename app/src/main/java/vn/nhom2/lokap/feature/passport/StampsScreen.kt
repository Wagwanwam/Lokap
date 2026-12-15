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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Approval
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import coil3.compose.AsyncImage
import java.time.Instant
import vn.nhom2.lokap.core.designsystem.adaptive.ListMaxWidth
import vn.nhom2.lokap.core.designsystem.adaptive.LokapAdaptivePreviews
import vn.nhom2.lokap.core.designsystem.adaptive.centeredMaxWidth
import vn.nhom2.lokap.core.designsystem.component.EmptyState
import vn.nhom2.lokap.core.designsystem.component.OfflineBanner
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.core.navigation.Route
import vn.nhom2.lokap.core.navigation.navigateSingleTop
import vn.nhom2.lokap.core.navigation.popBackStackSafely

fun NavGraphBuilder.stampsScreen(navController: NavController) {
    composable<Route.Stamps> {
        StampsRoute(
            onNavigateBack = { navController.popBackStackSafely() },
            onOpenLandmark = { id -> navController.navigateSingleTop(Route.Landmark(id)) }
        )
    }
}

@Composable
fun StampsRoute(
    onNavigateBack: () -> Unit,
    onOpenLandmark: (String) -> Unit,
    viewModel: PassportViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    StampsScreen(state = state, onBack = onNavigateBack, onOpenLandmark = onOpenLandmark, onRetry = viewModel::retry)
}

/** Dấu mộc: mỗi địa danh mình từng chụp là một con dấu. Chạm dấu mở trang địa danh. */
@Composable
fun StampsScreen(
    state: PassportUiState,
    onBack: () -> Unit,
    onOpenLandmark: (String) -> Unit,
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
        topBar = {
            PassportTopBar(
                title = "Dấu mộc",
                countLabel = if (state.isLoading) null else "${state.stamps.size}",
                onBack = onBack
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .centeredMaxWidth(ListMaxWidth)
        ) {
            if (state.isOffline) OfflineBanner(modifier = Modifier.fillMaxWidth())
            if (PassportLoadOrError(state, onRetry)) return@Column

            if (state.stamps.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(title = "Chưa có dấu mộc")
                }
                return@Column
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 108.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(spacing.md),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                verticalArrangement = Arrangement.spacedBy(spacing.lg)
            ) {
                items(state.stamps, key = { it.landmarkId }) { stamp ->
                    StampCell(stamp = stamp, onClick = { onOpenLandmark(stamp.landmarkId) })
                }
            }
        }
    }
}

@Composable
private fun StampCell(stamp: DiscoveryStampUi, onClick: () -> Unit) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(LokapTheme.shapes.card)
            .clickable(role = Role.Button, onClickLabel = "Mở ${stamp.name}", onClick = onClick)
            .padding(vertical = spacing.sm, horizontal = spacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(spacing.xs)
    ) {
        Box {
            // Con dấu tròn viền kép, nghiêng nhẹ như dấu đóng tay
            Box(
                modifier = Modifier
                    .size(92.dp)
                    .rotate(-6f)
                    .border(3.dp, colors.primary, CircleShape)
                    .padding(5.dp)
                    .border(1.5.dp, colors.primary.copy(alpha = 0.6f), CircleShape)
                    .padding(4.dp)
                    .clip(CircleShape)
                    .background(colors.primarySoft),
                contentAlignment = Alignment.Center
            ) {
                if (stamp.coverUrl != null) {
                    AsyncImage(
                        model = stamp.coverUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Approval,
                        contentDescription = null,
                        tint = colors.onPrimarySoft,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
            // Số ảnh đã chụp ở địa danh này
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .clip(LokapTheme.shapes.pill)
                    .background(colors.primary)
                    .semantics(mergeDescendants = true) { contentDescription = "${stamp.postCount} ảnh" }
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.PhotoCamera,
                    contentDescription = null,
                    tint = colors.onPrimary,
                    modifier = Modifier.size(12.dp)
                )
                Text(
                    text = "${stamp.postCount}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = colors.onPrimary
                )
            }
        }
        Text(
            text = stamp.name,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = listOfNotNull(stamp.provinceName, stamp.firstVisit.toVnDay()).joinToString(" · "),
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@LokapAdaptivePreviews
@Composable
private fun StampsPreview() {
    val stamps = listOf("Cầu Rồng", "Chợ Hàn", "Bà Nà Hills", "Hội An", "Đại Nội").mapIndexed { i, name ->
        DiscoveryStampUi(
            landmarkId = "lm$i",
            name = name,
            provinceName = if (i < 3) "Đà Nẵng" else "Huế",
            postCount = i + 1,
            coverUrl = null,
            firstVisit = Instant.parse("2026-11-1${i}T08:00:00Z")
        )
    }
    LokapTheme {
        StampsScreen(state = PassportUiState(isLoading = false, stamps = stamps), onBack = {}, onOpenLandmark = {}, onRetry = {})
    }
}
