package vn.nhom2.lokap.feature.trip

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import vn.nhom2.lokap.core.designsystem.component.AvatarRing
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import vn.nhom2.lokap.core.designsystem.adaptive.*
import vn.nhom2.lokap.domain.collab.*
import vn.nhom2.lokap.feature.addfriend.FriendQrCode

internal enum class TripPage(val title: String?) { ALBUM(null), PEOPLE("Thành viên"), COVER("Bìa"), BOOK("Xem trước bản in") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AlbumContent(
    group: TripAlbum, ui: TripUi, choosing: Boolean, camera: () -> Unit, pick: () -> Unit, action: (TripAction) -> Unit,
    page: TripPage, show: (TripPage) -> Unit, studio: () -> Unit,
    back: () -> Unit, drafts: () -> Unit, reload: () -> Unit
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var stage by rememberSaveable { mutableStateOf<String?>(null) }
    var photo by rememberSaveable { mutableStateOf<String?>(null) }
    var tasks by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var intake by remember { mutableStateOf(false) }
    val anchor = rememberSaveable(group.info.id) { mutableStateOf("cover") }
    val info = group.info
    val canSend = group.me.canSend && !info.closed && !info.locked
    val canEdit = group.me.canEdit && !info.locked
    val canManage = group.me.canApprove && !info.closed
    val pending = group.history.size + listOf(
        !info.closed && group.offer?.to == group.me.uid,
        !ui.busy && ui.cover?.against(info.cover, group.cover)?.let { it != CoverState.SAVED } == true,
        group.cover != null && ((group.cover.photo.author == group.me.uid && group.consent != null) ||
            (group.me.canEdit && (group.consent != null || !info.closed)))
    ).count { it }
    LaunchedEffect(pending) { if (pending == 0) tasks = false }
    when (page) {
        TripPage.PEOPLE -> return Members(group,ui,action)
        TripPage.COVER -> return CoverChooser(group,ui,{ show(TripPage.ALBUM) },action)
        TripPage.BOOK -> return PassportBook(group)
        TripPage.ALBUM -> Unit
    }
    if (ui.selection.isNotEmpty() && canSend) return Contribution(group, ui, anchor.value, action)
    val colors = LokapTheme.colors
    Column(Modifier.fillMaxSize()) {
        if (!choosing && ui.selection.isEmpty()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Quay lại", Modifier.size(28.dp)) }
                Spacer(Modifier.weight(1f))
                IconButton({ show(TripPage.PEOPLE) }) {
                    BadgedBox(badge = {
                        if (canManage && group.requests.isNotEmpty()) Badge { Text(group.requests.size.toString()) }
                    }) { Icon(Icons.Rounded.Group, "Thành viên") }
                }
                DraftButton(ui.drafts.size, drafts)
                Box {
                    IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, "Tuỳ chọn album") }
                    DropdownMenu(menu, { menu = false }) {
                        Text(roleLabel(group.me.role), Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
                        if (!info.locked && group.me.canApprove) DropdownMenuItem(
                            text = { Text("Sửa album") }, onClick = { menu = false; editing = true })
                        if (group.me.canSend && !info.closed && group.photos.isNotEmpty()) DropdownMenuItem(
                            text = { Text(if (group.me.canEdit) "Chọn bìa" else "Bầu bìa") },
                            onClick = { menu = false; show(TripPage.COVER) })
                        DropdownMenuItem(text = { Text("Xem trước bản in") },
                            onClick = { menu = false; show(TripPage.BOOK) })
                        if (canManage) DropdownMenuItem(enabled = !ui.busy,
                            text = { Text(if (info.locked) "Mở lại" else "Dừng nhận ảnh") },
                            onClick = { menu = false; intake = true })
                        DropdownMenuItem(text = { Text("Tải lại") }, enabled = !ui.busy,
                            onClick = { menu = false; reload() })
                    }
                }
            }
            if (pending > 0) TextButton(onClick = { tasks = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Notifications, null, tint = colors.primaryText)
                Spacer(Modifier.width(8.dp))
                Text("$pending việc trong album", color = colors.primaryText)
            }
        }
        if (choosing || ui.selection.isNotEmpty()) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(info.title, style = MaterialTheme.typography.titleLarge)
                Text(tripDates(info.start, info.end))
                when {
                    info.closed -> Text("Album đã đóng")
                    info.locked -> Text("Đã dừng nhận ảnh")
                    group.stages.isEmpty() -> {
                        Text("Chưa có chặng")
                        if (canEdit && !choosing) TextButton({ stage = "" }) { Text("Thêm chặng") }
                    }
                }
            }
        } else {
            AlbumBook(group, anchor, Modifier.weight(1f), { stage = it }, { photo = it },
                if (canSend) pick else null, { action(TripAction.More) })
            if (info.locked) Text(if (info.closed) "Album đã đóng" else "Đã dừng nhận ảnh",
                Modifier.align(Alignment.CenterHorizontally), color = colors.textSecondary)
            BookActions(canSend, pick, camera, studio, group.canMakeBook)
        }
    }
    if (tasks && pending > 0 && !choosing) ModalBottomSheet(onDismissRequest = { tasks = false }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CoverHeader(group, ui, action)
            OfferToMe(group,ui,action)
            for (request in group.history) {
                val recipient = group.members.find { it.joinId == request.recipientJoin }
                val label = group.stages.find { it.id == request.stageId }?.name
                Text("Xin ảnh cũ · $label · ${recipient?.name ?: "Đã rời nhóm"}")
                Text("Mở từng ảnh để cấp quyền xem.", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { action(TripAction.History(request,"",true)) }) { Text("Đóng yêu cầu") }
            }
        }
    }
    if (intake && canManage) IntakeControl(group, ui, action) { intake = false }
    if (editing && group.me.canApprove && !info.locked) AlbumForm(info,{ editing=false },action,group.stages)
    if (canEdit) stage?.let { key ->
        val leg = group.stages.find { it.id == key }
        if (key.isEmpty() || leg != null) StageForm(group,leg,{ stage=null },action)
    }
    group.photos.find { it.id==photo }?.let { PhotoDialog(group,it,ui.busy,{ photo=null },action) }
}

@Composable
internal fun PrivateImage(
    path: String, modifier: Modifier, label: String = "Ảnh chuyến đi", contentScale: ContentScale = ContentScale.Crop,
    onLoaded: () -> Unit = {}
) {
    val model = if (path.startsWith("/")) java.io.File(path) else path
    AsyncImage(model=ImageRequest.Builder(LocalContext.current).data(model)
        .diskCachePolicy(CachePolicy.DISABLED).memoryCachePolicy(CachePolicy.ENABLED).build(),
        contentDescription=label, contentScale=contentScale, modifier=modifier, onSuccess = { onLoaded() })
}

private fun TripAlbum.author(photo: TripPhoto) = members.find { it.uid==photo.author }?.name ?: "Đã rời nhóm"

internal fun TripAlbum.initialStage(anchor: String): String? {
    val pages = bookPages()
    return (pages[pages.positionOf(anchor)] as? AlbumPage.Leg)?.stage?.id ?: stages.singleOrNull()?.id
}

internal fun List<SelectedImage>.moveFirst(index: Int) = toMutableList().apply {
    add(0, removeAt(index))
}

@Composable
private fun Contribution(group: TripAlbum, ui: TripUi, anchor: String, action: (TripAction) -> Unit) {
    var selected by rememberSaveable { mutableStateOf(group.initialStage(anchor)) }
    var day by rememberSaveable { mutableStateOf("") }
    var editDay by rememberSaveable { mutableStateOf(false) }
    val stages = group.stages.ifEmpty { listOf(group.info.defaultStage) }
    val leg = stages.find { it.id == selected } ?: stages.singleOrNull()
    val range = remember(group.info) { runCatching { TripDateRules.takenRange(group.info, group.info.today()) }.getOrNull() }
    val colors = LokapTheme.colors
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        LazyVerticalGrid(GridCells.Fixed(3), Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    Text(group.info.title, style = MaterialTheme.typography.titleMedium)
                    val chips = rememberLazyListState()
                    LaunchedEffect(leg?.id) {
                        val index = stages.indexOfFirst { it.id == leg?.id }
                        if (index >= 0) chips.scrollToItem(index)
                    }
                    LazyRow(state = chips, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(stages, key = { it.id }) { stage ->
                            FilterChip(selected = stage == leg, enabled = !ui.busy,
                                onClick = { selected = stage.id },
                                label = { Text("${stage.name} · ${tripDates(stage.day)}") })
                        }
                    }
                }
            }
            itemsIndexed(ui.selection, key = { _, image -> image.id }) { index, image ->
                var menu by remember { mutableStateOf(false) }
                val remove = { action(TripAction.Stop(image.id, true)) }
                Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp))
                    .background(colors.surfaceHigh).clickable(enabled = !ui.busy, onClickLabel = "Tuỳ chọn ảnh") { menu = true }) {
                    PrivateImage(image.path, Modifier.fillMaxSize())
                    Text("${index + 1}", Modifier.padding(6.dp).background(colors.primarySoft, CircleShape)
                        .padding(horizontal = 8.dp, vertical = 4.dp), color = colors.onPrimarySoft,
                        style = MaterialTheme.typography.labelMedium)
                    IconButton(remove, Modifier.align(Alignment.TopEnd), enabled = !ui.busy) {
                        Icon(Icons.Rounded.Close, "Bỏ ảnh", Modifier.background(colors.surface, CircleShape).padding(3.dp))
                    }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text("Đưa lên trước") }, enabled = !ui.busy && index > 0,
                            onClick = { menu = false; action(TripAction.Choose(ui.selection.moveFirst(index))) })
                        DropdownMenuItem(text = { Text("Bỏ ảnh") }, enabled = !ui.busy,
                            onClick = { menu = false; remove() })
                    }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                if (range != null) if (editDay) Column {
                    DatePickField("Ngày chụp", day.takeIf { it.isNotBlank() }?.let(LocalDate::parse), { it in range },
                        range.endInclusive, { day = it.toString(); editDay = false }, earliest = range.start)
                    TextButton({ day = ""; editDay = false }) { Text("Dùng ngày theo ảnh") }
                } else TextButton({ editDay = true }, enabled = !ui.busy) {
                    Text("Ngày chụp: " + if (day.isBlank()) "theo ảnh" else tripDates(day),
                        style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${group.members.size} thành viên" + if (group.info.openHistory) " · Người vào sau cũng xem được" else "",
                textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
            if (leg == null) Text("Chọn chặng để gửi", color = colors.primaryText)
            Button({ leg?.let { action(TripAction.Send(it.id, day)) } },
                Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = leg != null && !ui.busy) {
                Text("Gửi ${ui.selection.size} ảnh")
            }
        }
    }
}

@Composable
private fun MemberName(full: String, role: String? = null) {
    val name = full.substringBefore(" @")
    val color = LokapTheme.colors.textSecondary
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AvatarRing(avatarUrl = null, displayName = name)
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleMedium)
            if (name != full) Text(full.removePrefix(name).trim(), color = color, style = MaterialTheme.typography.bodySmall)
            if (role != null) Text(roleLabel(role), color = color, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Members(group: TripAlbum, ui: TripUi, action: (TripAction) -> Unit) {
    var inviting by remember { mutableStateOf(false) }
    var username by rememberSaveable { mutableStateOf("") }
    var term by rememberSaveable { mutableStateOf(InviteTerm.DAY) }
    var personId by remember { mutableStateOf<String?>(null) }
    var remove by remember { mutableStateOf<TripMember?>(null) }
    var heir by remember { mutableStateOf<TripMember?>(null) }
    var revoke by remember { mutableStateOf<String?>(null) }
    var closing by remember { mutableStateOf(false) }
    val owner = group.me.canApprove
    val manage = owner && !group.info.closed
    val colors = LokapTheme.colors
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(manage, group.requests, group.invites) {
        val tickets = group.invites + group.requests.mapNotNull { it.invite }
        while (manage) {
            now = Instant.now()
            val next = tickets.filter { it.validAt(now) }.minOfOrNull { it.expires } ?: break
            kotlinx.coroutines.delay(java.time.Duration.between(now, next).toMillis().coerceAtLeast(1))
        }
    }
    // Người được mời đã vào nhóm thì lời mời không còn để thu hồi.
    val invites = group.openInvites(now)
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (manage) {
            if (group.requests.isNotEmpty()) item { Text("Xin vào nhóm", style = MaterialTheme.typography.titleMedium) }
            items(group.requests) { req ->
                val valid = req.invite?.validAt(now) == true
                OutlinedCard {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        MemberName(req.name)
                        if (!valid) Text("Mã đã hết hạn", color = colors.error)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton({
                                if (req.invite?.validAt(Instant.now()) == true) action(TripAction.Decide(req, true))
                                else now = Instant.now()
                            }, enabled = valid && !ui.busy) { Text("Duyệt") }
                            TextButton({ action(TripAction.Decide(req, false)) }, enabled = !ui.busy) { Text("Từ chối") }
                        }
                    }
                }
            }
            item {
                Button({ inviting = true }, Modifier.fillMaxWidth(), enabled = !ui.busy) {
                    Icon(Icons.Rounded.PersonAdd, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Mời bạn")
                }
            }
            group.offer?.let { offer ->
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val name = group.members.find { it.uid == offer.to }?.name ?: "thành viên"
                        Text("Chờ $name nhận quyền chủ", Modifier.weight(1f))
                        TextButton({ action(TripAction.Offer(null)) }, enabled = !ui.busy) { Text("Rút lại") }
                    }
                }
            }
        }
        item { Text("Thành viên (${group.members.size})", style = MaterialTheme.typography.titleMedium) }
        items(group.members, key = { it.joinId }) { person ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { MemberName(person.name, person.role) }
                if (owner && !person.canApprove) IconButton({ personId = person.joinId }, enabled = !ui.busy) {
                    Icon(Icons.Rounded.MoreVert, "Vai trò của ${person.name}")
                }
            }
        }
        if (manage) {
            item { HistoryMenu(group, ui.busy, action) }
            if (invites.isNotEmpty()) item { Text("Lời mời đang mở", style = MaterialTheme.typography.titleMedium) }
            items(invites) { invite ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(invite.targetName.ifBlank { "Mã QR" })
                        Text("Hết hạn ${invite.expires.label()}",
                            style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                    }
                    TextButton({ revoke = invite.key }, enabled = !ui.busy) { Text("Thu hồi") }
                }
            }
        }
        if (manage || !owner) item {
            Spacer(Modifier.height(28.dp))
            HorizontalDivider()
            TextButton({ if (owner) closing = true else remove = group.me },
                Modifier.fillMaxWidth().padding(top = 12.dp), enabled = !ui.busy) {
                Text(if (owner) "Đóng album" else "Rời nhóm", color = colors.error)
            }
        }
    }
    // Mở hết ngay: mở nửa màn thì nút Tạo mã QR nằm dưới thanh điều hướng.
    if (manage && inviting) ModalBottomSheet(onDismissRequest = { inviting = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Mời bạn", style = MaterialTheme.typography.titleLarge)
            TermPicker(group.info, term) { term = it }
            Field("Tên tài khoản", username) { username = it }
            Button({
                inviting = false
                action(TripAction.Invite(username.trim(), term))
            }, Modifier.fillMaxWidth(), enabled = username.isNotBlank() && !ui.busy) { Text("Gửi lời mời") }
            OutlinedButton({
                inviting = false
                action(TripAction.Invite(null, term))
            }, Modifier.fillMaxWidth(), enabled = !ui.busy) {
                Icon(Icons.Rounded.QrCode, null)
                Spacer(Modifier.width(8.dp))
                Text("Tạo mã QR")
            }
        }
    }
    if (manage && !ui.busy) ui.qr?.let { raw ->
        val dismiss = { action(TripAction.HideQr) }
        ModalBottomSheet(onDismissRequest = dismiss, containerColor = Color.White, contentColor = Color.Black,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(ui.qrUntil?.let { "Dùng được tới ${it.label()}" }.orEmpty(), style = MaterialTheme.typography.titleMedium)
                FriendQrCode(raw, "Mã mời chuyến đi",
                    Modifier.widthIn(max = 300.dp).fillMaxWidth().background(Color.White).padding(20.dp))
                TextButton(dismiss) { Text("Đóng", color = Color.Black) }
            }
        }
    }
    if (owner) group.members.find { it.joinId == personId && !it.canApprove }?.let { person ->
        ModalBottomSheet(onDismissRequest = { personId = null }) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MemberName(person.name, person.role)
                if (manage) {
                    val descriptions = mapOf("editor" to "Sửa chặng, chọn bìa, làm sách.",
                        "contributor" to "Gửi ảnh.")
                    descriptions.forEach { (role, description) ->
                        ListItem(headlineContent = { Text(roles.getValue(role)) },
                            supportingContent = { Text(description) },
                            trailingContent = { RadioButton(selected = roleLabel(person.role) == roles.getValue(role), onClick = null) },
                            modifier = Modifier.clickable(enabled = !ui.busy) {
                                personId = null
                                if (person.role != role) action(TripAction.Role(person, role))
                            })
                    }
                    HorizontalDivider()
                    TextButton({ personId = null; heir = person }, enabled = !ui.busy) { Text("Chuyển quyền chủ") }
                }
                TextButton({ personId = null; remove = person }, enabled = !ui.busy) {
                    Text("Xoá khỏi nhóm", color = colors.error)
                }
            }
        }
    }
    if (manage) invites.find { it.key == revoke }?.let { invite ->
        Form("Thu hồi lời mời?", { revoke = null }, {
            revoke = null
            if (invite.validAt(Instant.now())) action(TripAction.Revoke(invite.key))
        }, !ui.busy, "Thu hồi", true) {
            Text("Lời mời này sẽ không còn dùng được để vào nhóm.")
        }
    }
    if (manage) group.members.find { it.joinId == heir?.joinId && !it.canApprove }?.let { person ->
        Form("Chuyển quyền chủ cho ${person.name}?",{ heir=null },
            { action(TripAction.Offer(person)); heir=null },!ui.busy, "Chuyển quyền") {
            Text("Bạn vẫn là chủ tới khi người này đồng ý. Sau đó bạn thành chủ biên và lời mời cũ hết hiệu lực.")
        }
    }
    if (manage && closing) Form("Đóng album vĩnh viễn?",{ closing=false },{ closing=false; action(TripAction.Close) },!ui.busy, "Đóng album", true) {
        Text("Không mở lại được. Mọi người vẫn xem được ảnh và tự rút ảnh của mình.")
    }
    group.members.find { it.joinId == remove?.joinId && !it.canApprove && (owner || it.joinId == group.me.joinId) }?.let { person ->
        Form(if (person.uid==group.me.uid) "Rời nhóm?" else "Xoá ${person.name} khỏi nhóm?",
            { remove=null },{ action(TripAction.Role(person,null)); remove=null },!ui.busy, if (person.uid == group.me.uid) "Rời nhóm" else "Xoá", true) {
            Text("Chỉ ảnh được tác giả chọn giữ lại mới còn trong nhóm.")
        }
    }
}

@Composable
private fun TermPicker(info: TripInfo, term: InviteTerm, pick: (InviteTerm) -> Unit) {
    val now = remember { Instant.now() }
    val zone = remember(info.zone) { runCatching { ZoneId.of(info.zone) }.getOrDefault(ZoneId.systemDefault()) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (option in InviteTerm.entries) {
            val until = info.inviteUntil(option, now) ?: continue
            val label = when (option) {
                InviteTerm.DAY -> "24 giờ"
                InviteTerm.WEEK -> "7 ngày"
                // Ngày cuối còn dùng được, đã tính mức trần 30 ngày.
                InviteTerm.TRIP -> "Hết chuyến · " + tripDates(until.minusSeconds(1).atZone(zone).toLocalDate().toString())
            }
            FilterChip(selected = term == option, onClick = { pick(option) }, label = { Text(label) })
        }
    }
}

@Composable
private fun OfferToMe(group: TripAlbum, ui: TripUi, action: (TripAction) -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    if (group.info.closed || group.offer?.to != group.me.uid) return
    Text("${group.members.find { it.canApprove }?.name} đề nghị bạn làm chủ album")
    Row {
        TextButton(enabled=!ui.busy,onClick={ confirm=true }) { Text("Nhận") }
        TextButton(enabled=!ui.busy,onClick={ action(TripAction.Answer(false)) }) { Text("Từ chối") }
    }
    if (confirm) Form("Nhận làm chủ album?",{ confirm=false },{
        confirm=false
        action(TripAction.Answer(true))
    },!ui.busy, "Nhận") { Text("Bạn sẽ quản lý thành viên, lời mời và việc nhận ảnh. Chủ không rời nhóm được, chỉ chuyển quyền hoặc đóng album.") }
}

internal fun TripAlbum.shareRecipients(photo: TripPhoto): List<TripMember> {
    // Album mở ảnh cũ thì ai trong nhóm cũng xem được, không có quyền riêng nào để cấp.
    if (photo.authorJoin != me.joinId || info.openHistory) return emptyList()
    return members.filter {
        it.active && it.approved > photo.submittedAt &&
            (!info.closed || TripGrant(it.joinId, photo.authorJoin, photo.id) in shared)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhotoDialog(group: TripAlbum, photo: TripPhoto, busy: Boolean, close: () -> Unit, action: (TripAction) -> Unit) {
    val mine = photo.authorJoin == group.me.joinId
    val colors = LokapTheme.colors
    var menu by remember(photo.id) { mutableStateOf(false) }
    var sharing by remember(photo.id) { mutableStateOf(false) }
    var withdraw by remember(photo.id) { mutableStateOf(false) }
    var change by remember(photo.id) { mutableStateOf<TripAction.Share?>(null) }
    Dialog(onDismissRequest = close, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false
    )) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            PrivateImage(photo.url, Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), contentScale = ContentScale.Fit)
            Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(
                WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).padding(8.dp)) {
                IconButton(close, Modifier.background(Color.Black.copy(alpha = .58f), CircleShape)) {
                    Icon(Icons.Rounded.Close, "Đóng ảnh", tint = Color.White)
                }
                Spacer(Modifier.weight(1f))
                if (mine) Box {
                    IconButton({ menu = true }, Modifier.background(Color.Black.copy(alpha = .58f), CircleShape)) {
                        Icon(Icons.Rounded.MoreVert, "Tuỳ chọn ảnh", tint = Color.White)
                    }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text("Giữ ảnh khi rời nhóm") }, enabled = !busy,
                            trailingIcon = { Switch(checked = photo.keep, onCheckedChange = null) },
                            onClick = { menu = false; action(TripAction.Photo(photo, !photo.keep)) })
                        DropdownMenuItem(text = { Text("Ai xem được ảnh này") },
                            onClick = { menu = false; sharing = true })
                        DropdownMenuItem(text = { Text("Rút ảnh", color = colors.error) }, enabled = !busy,
                            onClick = { menu = false; withdraw = true })
                    }
                }
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = .68f))
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .padding(16.dp)) {
                Text(group.author(photo), style = MaterialTheme.typography.titleMedium, color = Color.White,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                val date = (photo.takenAt ?: photo.submittedAt).label().replace(" ", " lúc ")
                Text(if (photo.takenAt != null) "Chụp $date" else "Gửi $date",
                    style = MaterialTheme.typography.bodyMedium, color = Color.White)
            }
        }
    }
    if (!mine) return
    if (sharing) {
        val recipients = group.shareRecipients(photo)
        fun allowed(person: TripMember) = TripGrant(person.joinId, photo.authorJoin, photo.id) in group.shared
        ModalBottomSheet(onDismissRequest = { sharing = false; change = null }) {
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Text("Ai xem được ảnh này", style = MaterialTheme.typography.titleLarge)
                    if (group.info.openHistory) Text("Mọi thành viên xem được, kể cả người vào sau.")
                    else {
                        Text("Thành viên đã ở trong nhóm khi ảnh được gửi có thể xem ảnh.")
                        if (group.info.closed) Text("Album đã đóng. Bạn chỉ có thể rút quyền đã cấp.")
                        if (recipients.isEmpty()) Text("Không có quyền xem nào cần điều chỉnh.")
                    }
                }
                items(recipients, key = { it.joinId }) { recipient ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { MemberName(recipient.name) }
                        Switch(checked = allowed(recipient), enabled = !busy,
                            modifier = Modifier.semantics { contentDescription = "Cho ${recipient.name} xem ảnh" },
                            onCheckedChange = { change = TripAction.Share(photo, recipient, it) })
                    }
                }
            }
        }
        change?.let { request ->
            val recipient = recipients.find { it.joinId == request.recipient.joinId }
            if (recipient != null && allowed(recipient) != request.allow) {
                val verb = if (request.allow) "Cho xem" else "Rút quyền xem"
                Form("$verb 1 ảnh · ${recipient.name}?", { change = null }, {
                    change = null
                    sharing = false
                    action(TripAction.Share(photo, recipient, request.allow))
                    close()
                }, !busy, verb, !request.allow) {
                    Text("Bản đã lưu ngoài ứng dụng vẫn có thể được xem.")
                }
            }
        }
    }
    if (withdraw) Form("Rút ảnh khỏi album?", { withdraw = false }, {
        withdraw = false
        action(TripAction.Photo(photo, null))
        close()
    }, !busy, "Rút ảnh", true) { Text("Bản đã lưu ngoài ứng dụng vẫn có thể được xem.") }
}

@Composable
private fun HistoryMenu(group: TripAlbum, busy: Boolean, action: (TripAction) -> Unit) {
    if (group.info.openHistory || group.members.size < 2 || group.stages.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    TextButton({ expanded = true }, enabled = !busy) { Text("Xin ảnh cũ theo chặng") }
    if (!expanded) return
    var recipient by remember { mutableStateOf("") }
    var author by remember { mutableStateOf("") }
    var stage by remember { mutableStateOf("") }
    val to = group.members.find { it.joinId == recipient && !it.canApprove }
    val authors = group.members.filter { to != null && it.approved < to.approved }
    val from = authors.find { it.joinId == author }
    val leg = group.stages.find { it.id == stage }
    val request = HistoryRequest(author, recipient, stage)
    val pending = request in group.asked
    Form("Xin ảnh cũ theo chặng", { expanded = false }, {
        action(TripAction.History(request, checkNotNull(to).uid, false))
        expanded = false
    }, !busy && !pending && to != null && from != null && leg != null, "Gửi yêu cầu") {
        Text("1. Ai cần xem?")
        group.members.filterNot { it.canApprove }.forEach { member ->
            FilterChip(selected = member == to, onClick = {
                recipient = member.joinId
                author = ""
                stage = ""
            }, label = { Text(member.name) })
        }
        if (to != null) {
            Text("2. Ảnh của ai?")
            if (authors.isEmpty()) Text("Không có thành viên nào vào nhóm trước người này.")
            authors.forEach { member ->
                FilterChip(selected = member == from, onClick = { author = member.joinId; stage = "" },
                    label = { Text(member.name) })
            }
        }
        if (from != null) {
            Text("3. Chặng nào?")
            group.stages.forEach { item ->
                FilterChip(selected = leg == item, onClick = { stage = item.id }, label = { Text(item.name) })
            }
        }
        if (pending) Text("Đã hỏi, đang chờ")
    }
}

@LokapAdaptivePreviews
@Composable
private fun ContributionPreview() {
    LokapTheme {
        Contribution(sampleAlbum(), TripUi(selection = List(4) { SelectedImage("", "sample$it") }), "leg:s:0") {}
    }
}

@LokapAdaptivePreviews
@Composable
private fun MembersPreview() {
    val group = sampleAlbum()
    val friend = TripMember("b", "j", "contributor", Instant.EPOCH, name = "Bình @binh")
    LokapTheme { Members(group.copy(members = group.members + friend), TripUi()) {} }
}

@LokapAdaptivePreviews
@Composable
private fun PhotoPreview() {
    val group = sampleAlbum()
    LokapTheme { PhotoDialog(group, group.photos.first(), false, {}, {}) }
}
