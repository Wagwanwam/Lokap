package vn.nhom2.lokap.feature.trip

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import vn.nhom2.lokap.core.designsystem.adaptive.LokapAdaptivePreviews
import vn.nhom2.lokap.core.designsystem.adaptive.isLargeFont
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.collab.*

/** [makeBook] false: người này chỉ xem được sách nhóm (xem [canMakeBook]), nút không mời "Làm sách". */
@Composable
internal fun BookActions(canSend: Boolean, pick: () -> Unit, camera: () -> Unit, studio: () -> Unit, makeBook: Boolean = true) {
    val colors = LokapTheme.colors
    val compact = LokapTheme.windowClass.isShort || isLargeFont()
    val bookLabel = bookActionLabel(makeBook)
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center) {
        if (canSend) {
            TextButton(pick, Modifier.weight(1f), colors = ButtonDefaults.textButtonColors(contentColor = colors.primaryText)) {
                Icon(Icons.Rounded.AddPhotoAlternate, if (compact) "Góp ảnh" else null)
                if (!compact) { Spacer(Modifier.width(8.dp)); Text("Góp ảnh") }
            }
            FilledIconButton(camera, Modifier.size(if (compact) 48.dp else 58.dp),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = colors.primary, contentColor = colors.onPrimary)) {
                Icon(Icons.Rounded.CameraAlt, "Chụp ảnh", Modifier.size(30.dp))
            }
        }
        TextButton(studio, Modifier.weight(1f), colors = ButtonDefaults.textButtonColors(contentColor = colors.primaryText)) {
            Icon(Icons.Rounded.AutoStories, if (compact) bookLabel else null)
            if (!compact) { Spacer(Modifier.width(8.dp)); Text(bookLabel) }
        }
    }
}

internal fun bookActionLabel(makeBook: Boolean) = if (makeBook) "Làm sách" else "Xem sách"

@Composable
internal fun AlbumBook(
    group: TripAlbum, savedPage: MutableState<String>, modifier: Modifier, edit: (String) -> Unit, open: (String) -> Unit,
    contribute: (() -> Unit)?, more: () -> Unit
) {
    val pages = remember(group) { group.bookPages() }
    val window = LokapTheme.windowClass
    val spread = if (!window.isShort && window.isExpanded) 2 else 1
    var anchor by savedPage
    val keys = pages.map { it.key }
    // Tạo lại vị trí từ khoá khi phân trang thay đổi. Không ghi đè khoá trang phải khi mở hai trang.
    val pager = remember(keys, spread) {
        PagerState(currentPage = pages.positionOf(anchor) / spread) { (keys.size + spread - 1) / spread }
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { index ->
            if (pages.indexOfFirst { it.key == anchor }.let { it < 0 || it / spread != index }) {
                anchor = pages[index * spread].key
            }
        }
    }
    val motion = rememberCoroutineScope().coroutineContext[MotionDurationScale]
    val colors = LokapTheme.colors
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp), pageSpacing = 16.dp,
            key = { keys[it * spread] }) { index ->
            Row(Modifier.fillMaxSize().graphicsLayer {
                val distance = ((pager.currentPage - index) + pager.currentPageOffsetFraction).coerceIn(0f, 1f)
                transformOrigin = TransformOrigin(0f, .5f)
                rotationY = if (motion?.scaleFactor == 0f) 0f else -60f * distance
                cameraDistance = 16f * density
            }) {
                repeat(spread) { column ->
                    val position = index * spread + column
                    val page = pages.getOrNull(position)
                    if (page == null) Spacer(Modifier.weight(1f))
                    else key(page.key) {
                        val title = when (page) {
                            AlbumPage.Cover -> group.info.title
                            AlbumPage.AddLeg -> "Thêm chặng"
                            is AlbumPage.Leg -> page.stage.name
                        }
                        val leftGutter = spread == 1 || column == 1
                        Box(Modifier.weight(1f).fillMaxHeight().shadow(3.dp, RoundedCornerShape(10.dp))
                            .background(AlbumPaper).semantics {
                                contentDescription = "Trang ${position + 1} trên ${pages.size}, $title"
                            }) {
                            CompositionLocalProvider(LocalContentColor provides AlbumInk) {
                                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
                                    when (page) {
                                        AlbumPage.Cover -> AlbumFront(group, window.isShort, pages.size > spread)
                                        AlbumPage.AddLeg -> OutlinedButton({ edit("") },
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = AlbumStamp)) {
                                            Icon(Icons.Rounded.Add, null, Modifier.size(28.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text("Thêm chặng")
                                        }
                                        is AlbumPage.Leg -> LegPage(page, window.isShort,
                                            group.me.canEdit && !group.info.locked, edit, open, contribute)
                                    }
                                    if (position == pages.lastIndex && group.more) {
                                        TextButton(more) { Text("Xem thêm ảnh", color = AlbumStamp) }
                                    }
                                }
                            }
                            val shading = listOf(AlbumInk.copy(alpha = .10f), Color.Transparent)
                            Box(Modifier.align(if (leftGutter) Alignment.CenterStart else Alignment.CenterEnd)
                                .fillMaxHeight().width(12.dp)
                                .background(Brush.horizontalGradient(if (leftGutter) shading else shading.reversed())))
                        }
                    }
                }
            }
        }
        val first = pager.currentPage * spread
        Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (pages.size > 8) {
                val numbers = if (spread == 2 && first + 1 < pages.size) "${first + 1}–${first + 2}" else "${first + 1}"
                Text("$numbers/${pages.size}", style = MaterialTheme.typography.labelMedium)
            } else repeat(pages.size) {
                Box(Modifier.size(7.dp).background(if (it in first until first + spread) colors.primaryText else colors.outline, CircleShape))
            }
        }
    }
}

@Composable
private fun AlbumFront(group: TripAlbum, horizontal: Boolean, swipe: Boolean) {
    val cover = group.coverPhoto()
    val image: @Composable () -> Unit = {
        val frame = Modifier.fillMaxWidth().aspectRatio(if (horizontal) 1.7f else 1.12f)
            .clip(RoundedCornerShape(6.dp))
        CoverImage(cover?.url, frame)
    }
    val heading: @Composable () -> Unit = {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(group.info.title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center)
            Text(tripDates(group.info.start, group.info.end), color = AlbumStamp, fontWeight = FontWeight.SemiBold)
            Text("${group.photos.size} ảnh đã tải", style = MaterialTheme.typography.bodyMedium)
            if (swipe) Text("Vuốt để lật trang", color = AlbumInk.copy(alpha = .68f),
                style = MaterialTheme.typography.bodySmall)
        }
    }
    if (horizontal) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Box(Modifier.weight(1f)) { image() }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { heading() }
    } else {
        image()
        heading()
    }
}

@Composable
private fun LegPage(
    page: AlbumPage.Leg, horizontal: Boolean, editable: Boolean, edit: (String) -> Unit,
    open: (String) -> Unit, contribute: (() -> Unit)?
) {
    val stage = page.stage
    val heading: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stage.name, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (editable) IconButton({ edit(stage.id) }) { Icon(Icons.Rounded.Edit, "Sửa chặng", tint = AlbumStamp) }
            }
            if (stage.place.isNotBlank()) Text(stage.place, style = MaterialTheme.typography.bodyMedium)
            Text(tripDates(stage.day), Modifier.padding(vertical = 6.dp).rotate(-5f)
                .border(1.5.dp, AlbumStamp, RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
                color = AlbumStamp, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
        }
    }
    val photos: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (page.photos.isEmpty()) {
                Box(Modifier.fillMaxWidth().aspectRatio(1.55f)
                    .drawBehind {
                        drawRoundRect(AlbumStamp.copy(alpha = .5f), cornerRadius = CornerRadius(12.dp.toPx()),
                            style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 9f))))
                    }.then(if (contribute == null) Modifier else Modifier.clickable(onClick = contribute)),
                    contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(10.dp)) {
                        Icon(Icons.Rounded.AddPhotoAlternate, null, Modifier.size(32.dp), tint = AlbumStamp)
                        Text("Chưa có ảnh")
                        if (contribute != null) Text("Chạm để góp ảnh", color = AlbumStamp, textAlign = TextAlign.Center)
                    }
                }
            } else {
                val first = page.part == 0
                if (first) PrintPhoto(page.photos.first(), Modifier.fillMaxWidth()
                    .aspectRatio(if (page.photos.size == 1) .98f else 1.38f), open)
                val rest = if (first) page.photos.drop(1) else page.photos
                val columns = if (first || rest.size == 3) 3 else 2
                for (row in rest.chunked(columns)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (item in row) PrintPhoto(item, Modifier.weight(1f)
                            .aspectRatio(if (row.size == 1 && page.photos.size > 1) 2.1f else 1f), open)
                    }
                }
            }
        }
    }
    if (horizontal) Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(.8f)) { heading() }
        Box(Modifier.weight(1.2f)) { photos() }
    } else {
        heading()
        photos()
    }
}

@Composable
private fun PrintPhoto(item: TripPhoto, modifier: Modifier, open: (String) -> Unit) {
    Box(modifier.shadow(2.dp, RoundedCornerShape(3.dp)).background(Color.White)
        .clickable(onClickLabel = "Mở ảnh") { open(item.id) }.padding(4.dp)) {
        PrivateImage(tripThumbnail(item.url), Modifier.fillMaxSize())
    }
}

@LokapAdaptivePreviews
@Composable
private fun AlbumBookPreview() {
    LokapTheme {
        AlbumBook(sampleAlbum().copy(photos = emptyList()), rememberSaveable { mutableStateOf("cover") }, Modifier.fillMaxSize(), {}, {}, {}, {})
    }
}

