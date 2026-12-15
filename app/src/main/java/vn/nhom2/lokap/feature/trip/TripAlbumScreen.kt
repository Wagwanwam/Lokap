package vn.nhom2.lokap.feature.trip

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import java.time.Instant
import vn.nhom2.lokap.core.designsystem.adaptive.*
import vn.nhom2.lokap.domain.collab.*
import vn.nhom2.lokap.feature.addfriend.FriendQrCode

internal enum class TripPage(val title: String?) { ALBUM(null), PEOPLE("Thành viên"), COVER("Bìa"), BOOK("Xem trước sách") }

@Composable
internal fun AlbumContent(
    group: TripAlbum, ui: TripUi, choosing: Boolean, camera: () -> Unit, pick: () -> Unit, action: (TripAction) -> Unit,
    page: TripPage, show: (TripPage) -> Unit, studio: () -> Unit = {}
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var stage by rememberSaveable { mutableStateOf<String?>(null) }
    var photo by rememberSaveable { mutableStateOf<String?>(null) }
    when (page) {
        TripPage.PEOPLE -> return Members(group,ui,{ show(TripPage.ALBUM) },action)
        TripPage.COVER -> return CoverChooser(group,ui,{ show(TripPage.ALBUM) },action)
        TripPage.BOOK -> return PassportBook(group)
        TripPage.ALBUM -> Unit
    }
    LazyVerticalGrid(columns=PhotoGridCells,contentPadding=PaddingValues(12.dp),
        horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        item(span={ GridItemSpan(maxLineSpan) }) {
            Column {
                Text(if (choosing) group.info.title else "${group.info.start} – ${group.info.end} · ${group.info.zone}")
                Text("${roles[group.me.role]} · ${group.photos.size} ảnh đã tải")
                if (!choosing) {
                    CoverHeader(group,ui,{ show(TripPage.COVER) },{ show(TripPage.BOOK) },action)
                    IntakeControl(group,ui,action)
                    OfferToMe(group,ui,action)
                    for (request in group.history) {
                        val recipient = group.members.find { it.joinId == request.recipientJoin }
                        val label = group.stages.find { it.id == request.stageId }?.name
                        Text("Xin ảnh cũ · $label · ${recipient?.name ?: "Đã rời nhóm"}")
                        Text("Mở từng ảnh để cấp quyền xem.",style=MaterialTheme.typography.bodySmall)
                        TextButton(onClick={ action(TripAction.History(request,"",true)) }) { Text("Đóng yêu cầu") }
                    }
                    FlowRow(verticalArrangement=Arrangement.Center) {
                        TextButton(onClick={ show(TripPage.PEOPLE) }) { Icon(Icons.Rounded.Group,null); Text("Thành viên") }
                        TextButton(onClick=studio) { Icon(Icons.Rounded.AutoStories,null); Text("Sách") }
                        if (!group.info.locked && group.me.canApprove) IconButton(onClick={ editing=true }) { Icon(Icons.Rounded.Edit,"Sửa album") }
                        if (!group.info.locked && group.me.canEdit) IconButton(onClick={ stage="" }) { Icon(Icons.Rounded.Add,"Thêm chặng") }
                    }
                }
                if (group.info.locked) {
                    if (choosing) Text(if (group.info.closed) "Album đã đóng" else "Đã dừng nhận ảnh")
                } else if (group.stages.isEmpty()) Text("Chưa có chặng")
                else if (!group.me.canSend) Text("Bạn chỉ có quyền xem")
                else if (ui.selection.isNotEmpty()) Contribution(group,ui,action)
                else if (!choosing) Row {
                    OutlinedButton(onClick=pick) {
                        Icon(Icons.Rounded.AddPhotoAlternate,null); Text("Góp ảnh")
                    }
                    IconButton(onClick=camera) { Icon(Icons.Rounded.CameraAlt,"Chụp ảnh",Modifier.size(28.dp)) }
                }
            }
        }
        if (!choosing) for (leg in group.stages) {
            item(span={ GridItemSpan(maxLineSpan) }) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(leg.name,style=MaterialTheme.typography.titleMedium)
                        Text(listOf(leg.day,leg.place).filter { it.isNotEmpty() }.joinToString(" · "))
                    }
                    if (!group.info.locked && group.me.canEdit) IconButton(onClick={ stage=leg.id }) { Icon(Icons.Rounded.Edit,"Sửa chặng") }
                }
            }
            items(group.photos.filter { it.stage == leg.id },key={ it.id }) { item ->
                Card(onClick={ photo=item.id }) {
                    PrivateImage(tripThumbnail(item.url),Modifier.fillMaxWidth().aspectRatio(1f))
                    Text(group.author(item),Modifier.padding(6.dp),maxLines=1,overflow=TextOverflow.Ellipsis)
                }
            }
        }
        if (group.more && !choosing) item(span={ GridItemSpan(maxLineSpan) }) {
            TextButton(onClick={ action(TripAction.More) }) { Text("Xem thêm") }
        }
    }
    if (editing) AlbumForm(group.info,{ editing=false },action,group.stages)
    stage?.let { key -> StageForm(group,group.stages.find { it.id==key },{ stage=null },action) }
    group.photos.find { it.id==photo }?.let { PhotoDialog(group,it,{ photo=null },action) }
}

@Composable
internal fun PrivateImage(path: String, modifier: Modifier, label: String = "Ảnh chuyến đi") {
    val model = if (path.startsWith("/")) java.io.File(path) else path
    AsyncImage(model=ImageRequest.Builder(LocalContext.current).data(model)
        .diskCachePolicy(CachePolicy.DISABLED).memoryCachePolicy(CachePolicy.ENABLED).build(),
        contentDescription=label,contentScale=ContentScale.Crop,modifier=modifier)
}

private fun TripAlbum.author(photo: TripPhoto) = members.find { it.uid==photo.author }?.name ?: "Đã rời nhóm"

@Composable
private fun Contribution(group: TripAlbum, ui: TripUi, action: (TripAction) -> Unit) {
    var selected by rememberSaveable { mutableStateOf("") }
    var expanded by remember { mutableStateOf(false) }
    var day by rememberSaveable { mutableStateOf("") }
    val leg = group.stages.find { it.id == selected }
    Box {
        OutlinedButton(onClick={ expanded=true },enabled=!ui.busy) { Text(leg?.name ?: "Chọn chặng") }
        DropdownMenu(expanded,{ expanded=false }) {
            group.stages.forEach { row ->
                DropdownMenuItem(text={ Text(row.name+" · "+row.day) },onClick={ selected=row.id; expanded=false })
            }
        }
    }
    ui.selection.forEachIndexed { index, img ->
        Row(verticalAlignment=Alignment.CenterVertically) {
            PrivateImage(img.path,Modifier.size(54.dp))
            Text("Ảnh ${index+1}",Modifier.weight(1f).padding(8.dp))
            if (index > 0) IconButton(enabled=!ui.busy,onClick={
                val files = ui.selection.toMutableList()
                files.add(index-1,files.removeAt(index))
                action(TripAction.Choose(files))
            }) { Icon(Icons.Rounded.ArrowUpward,"Đưa lên") }
            IconButton(enabled=!ui.busy,onClick={ action(TripAction.Stop(img.id,true)) }) {
                Icon(Icons.Rounded.Close,"Bỏ ảnh")
            }
        }
    }
    Field("Sửa ngày chụp cả lô · yyyy-MM-dd",day) { day=it }
    Button(onClick={ action(TripAction.Send(selected,day)) },enabled=leg!=null && !ui.busy) {
        Text("Gửi ${ui.selection.size} ảnh cho nhóm · ${group.members.size} người")
    }
}

@Composable
private fun Members(group: TripAlbum, ui: TripUi, close: () -> Unit, action: (TripAction) -> Unit) {
    var username by rememberSaveable { mutableStateOf("") }
    var remove by remember { mutableStateOf<TripMember?>(null) }
    var heir by remember { mutableStateOf<TripMember?>(null) }
    var closing by remember { mutableStateOf(false) }
    // Đóng rồi thì chỉ còn xem, rút ảnh và rời.
    val manage = group.me.canApprove && !group.info.closed
    LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        item { TextButton(onClick=close) { Text("Về album") } }
        if (manage) {
            item {
                Field("Tên tài khoản",username) { username=it }
                Row {
                    Button(enabled=username.isNotBlank() && !ui.busy,onClick={ action(TripAction.Invite(username)) }) {
                        Text("Mời")
                    }
                    TextButton(enabled=!ui.busy,onClick={ action(TripAction.Invite(null)) }) {
                        Icon(Icons.Rounded.QrCode,null); Text("Tạo QR · 24 giờ")
                    }
                }
                ui.qr?.let { raw ->
                    FriendQrCode(raw,"Mã mời chuyến đi",Modifier.widthIn(max=300.dp).background(Color.White).padding(20.dp))
                    TextButton(onClick={ action(TripAction.HideQr) }) { Text("Ẩn mã") }
                }
            }
            item { HistoryMenu(group,action) }
            items(group.requests) { req ->
                val valid = req.invite?.validAt(Instant.now()) == true
                Column {
                    Text(req.name + if (valid) " · Xin vào" else " · Mã hết hiệu lực")
                    Row {
                        TextButton(enabled=valid && !ui.busy,onClick={ action(TripAction.Decide(req,true)) }) { Text("Duyệt") }
                        TextButton(enabled=!ui.busy,onClick={ action(TripAction.Decide(req,false)) }) { Text("Từ chối") }
                    }
                }
            }
            items(group.invites.filter { it.validAt(Instant.now()) }.sortedByDescending { it.created }) { invite ->
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(invite.targetName.ifBlank { "QR" }+" · "+invite.created.label(),Modifier.weight(1f))
                    TextButton(enabled=!ui.busy,onClick={ action(TripAction.Revoke(invite.key)) }) { Text("Thu hồi") }
                }
            }
        }
        if (manage) group.offer?.let { offer ->
            item {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("Chờ ${group.members.find { it.uid == offer.to }?.name} nhận quyền chủ",Modifier.weight(1f))
                    TextButton(enabled=!ui.busy,onClick={ action(TripAction.Offer(null)) }) { Text("Rút lại") }
                }
            }
        }
        items(group.members,key={ it.joinId }) { person ->
            var menu by remember { mutableStateOf(false) }
            Row(verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(person.name,style=MaterialTheme.typography.titleMedium)
                    Text("${roles[person.role]} · ${person.approved.label()}")
                }
                if (group.me.canApprove && !person.canApprove) Box {
                    IconButton(onClick={ menu=true }) { Icon(Icons.Rounded.MoreVert,"Vai trò của ${person.name}") }
                    DropdownMenu(menu,{ menu=false }) {
                        if (manage) {
                            roles.filterKeys { it!="owner" }.forEach { (role,label) ->
                                DropdownMenuItem(text={ Text(label) },onClick={ menu=false; action(TripAction.Role(person,role)) })
                            }
                            DropdownMenuItem(text={ Text("Chuyển quyền chủ") },onClick={ menu=false; heir=person })
                        }
                        DropdownMenuItem(text={ Text("Xoá khỏi nhóm") },onClick={ menu=false; remove=person })
                    }
                } else if (person.uid==group.me.uid && !person.canApprove) {
                    TextButton(onClick={ remove=person }) { Text("Rời nhóm") }
                }
            }
        }
        if (manage) item {
            TextButton(enabled=!ui.busy,onClick={ closing=true }) { Text("Đóng album") }
        }
    }
    heir?.let { person ->
        Form("Chuyển quyền chủ cho ${person.name}?",{ heir=null },
            { action(TripAction.Offer(person)); heir=null },!ui.busy) {
            Text("Bạn vẫn là chủ tới khi người này đồng ý. Sau đó bạn thành chủ biên và lời mời cũ hết hiệu lực.")
        }
    }
    if (closing) Form("Đóng album vĩnh viễn?",{ closing=false },{ closing=false; action(TripAction.Close) },!ui.busy) {
        Text("Không mở lại được. Mọi người vẫn xem được ảnh và tự rút ảnh của mình.")
    }
    remove?.let { person ->
        Form(if (person.uid==group.me.uid) "Rời nhóm?" else "Xoá ${person.name} khỏi nhóm?",
            { remove=null },{ action(TripAction.Role(person,null)); remove=null },true) {
            Text("Chỉ ảnh được tác giả chọn giữ lại mới còn trong nhóm.")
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
    },!ui.busy) { Text("Bạn sẽ quản lý thành viên, lời mời và việc nhận ảnh. Chủ không rời nhóm được, chỉ chuyển quyền hoặc đóng album.") }
}

@Composable
private fun PhotoDialog(group: TripAlbum, photo: TripPhoto, close: () -> Unit, action: (TripAction) -> Unit) {
    var confirm by remember(photo.id) { mutableStateOf<TripAction?>(null) }
    AlertDialog(onDismissRequest=close,confirmButton={ TextButton(onClick=close) { Text("Đóng") } },
        title={ Text(group.author(photo)) }, text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                PrivateImage(photo.url,Modifier.fillMaxWidth().aspectRatio(1f))
                Text("Gửi ${photo.submittedAt.label()}")
                photo.takenAt?.let { Text("Chụp ${it.label()}") }
                if (photo.authorJoin == group.me.joinId) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Checkbox(checked=photo.keep,onCheckedChange={ action(TripAction.Photo(photo,it)) })
                        Text("Giữ ảnh khi rời nhóm")
                    }
                    TextButton(onClick={ confirm=TripAction.Photo(photo,null) }) { Text("Rút ảnh") }
                    val sharedWith = group.members.filter {
                        TripGrant(it.joinId,photo.authorJoin,photo.id) in group.shared
                    }
                    if (sharedWith.isNotEmpty()) Text("Đã cấp quyền xem ảnh cũ cho " +
                        sharedWith.joinToString { it.name })
                    group.members.filter { it.approved > photo.submittedAt }.forEach { recipient ->
                        val allowed = TripGrant(recipient.joinId,photo.authorJoin,photo.id) in group.shared
                        if (group.info.closed && !allowed) return@forEach
                        Text(recipient.name)
                        TextButton(onClick={ confirm=TripAction.Share(photo,recipient,!allowed) }) {
                            Text(if (allowed) "Rút quyền" else "Cho xem")
                        }
                    }
                }
            }
        })
    confirm?.let { command ->
        val question = if (command is TripAction.Share)
            (if (command.allow) "Cho xem 1 ảnh" else "Rút quyền xem 1 ảnh") + " · ${command.recipient.name}?"
            else "Rút ảnh khỏi album?"
        Form(question,{ confirm=null },{ action(command); close() },true) {
            Text("Bản đã lưu ngoài ứng dụng vẫn có thể được xem.")
        }
    }
}


@Composable
private fun HistoryMenu(group: TripAlbum, action: (TripAction) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    var recipient by remember { mutableStateOf("") }
    var author by remember { mutableStateOf("") }
    var stage by remember { mutableStateOf("") }
    val to = group.members.find { it.joinId == recipient }
    val from = group.members.find { it.joinId == author }
    val leg = group.stages.find { it.id == stage }
    val pending = HistoryRequest(author,recipient,stage) in group.asked
    if (group.members.size < 2 || group.stages.isEmpty()) return
    TextButton(onClick={ expanded=true }) { Text("Xin ảnh cũ theo chặng") }
    if (expanded) Form("Hỏi tác giả",{ expanded=false },{
        action(TripAction.History(HistoryRequest(author,recipient,stage),checkNotNull(to).uid,false))
        expanded=false
    },!pending && to != null && from != null && from.approved < to.approved && leg != null) {
        if (pending) Text("Đã hỏi, đang chờ")
        Text("Người nhận")
        group.members.filterNot { it.canApprove }.forEach { member ->
            FilterChip(selected=recipient==member.joinId,onClick={ recipient=member.joinId; author="" },
                label={ Text(member.name) })
        }
        if (to != null) {
            Text("Tác giả")
            group.members.filter { it.approved < to.approved }.forEach { member ->
                FilterChip(selected=author==member.joinId,onClick={ author=member.joinId },label={ Text(member.name) })
            }
            Text("Chặng")
            group.stages.forEach { item ->
                FilterChip(selected=stage==item.id,onClick={ stage=item.id },label={ Text(item.name) })
            }
        }
    }
}
