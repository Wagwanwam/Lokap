package vn.nhom2.lokap.feature.trip

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import vn.nhom2.lokap.core.designsystem.component.PinkButton
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.collab.*
import vn.nhom2.lokap.feature.addfriend.FriendQrCode

/**
 * 15/12: màn Thành viên làm lại. Chủ album có thẻ mời (tên tài khoản hoặc mã QR, có mã là vào thẳng) và duyệt yêu
 * cầu kiểu cũ còn chờ; mỗi người một thẻ có chữ cái đầu, vai trò và ngày vào. Chủ album đổi vai trò/xoá người,
 * người khác tự rời nhóm.
 */
@Composable
internal fun Members(group: TripAlbum, ui: TripUi, close: () -> Unit, action: (TripAction) -> Unit) {
    val colors = LokapTheme.colors
    var username by rememberSaveable { mutableStateOf("") }
    var remove by remember { mutableStateOf<TripMember?>(null) }
    LazyColumn(Modifier.fillMaxSize().imePadding(),contentPadding=PaddingValues(16.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        item {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                IconBadge(Icons.Rounded.Group)
                Text("Thành viên",style=MaterialTheme.typography.titleLarge.copy(fontWeight=FontWeight.Bold))
                Text("${group.members.size}",Modifier.clip(CircleShape).background(colors.primarySoft)
                    .padding(horizontal=10.dp,vertical=2.dp),style=MaterialTheme.typography.labelLarge.copy(
                    fontWeight=FontWeight.Bold),color=colors.onPrimarySoft)
                Spacer(Modifier.weight(1f))
                IconButton(onClick=close) { Icon(Icons.Rounded.Close,"Về album") }
            }
        }
        if (group.me.canApprove) {
            item { InviteCard(username,{ username=it },ui,action) }
            // Yêu cầu kiểu cũ (trước 15/12) còn chờ.
            items(group.requests) { req ->
                PersonCard(req.name,{ IconText(Icons.Rounded.HourglassTop,"Xin vào") }) {
                    IconButton(enabled=!ui.busy,onClick={ action(TripAction.Decide(req,true)) }) {
                        Icon(Icons.Rounded.Check,"Duyệt ${req.name}",tint=colors.primary)
                    }
                    IconButton(enabled=!ui.busy,onClick={ action(TripAction.Decide(req,false)) }) {
                        Icon(Icons.Rounded.Close,"Từ chối ${req.name}")
                    }
                }
            }
        }
        items(group.members,key={ it.joinId }) { person ->
            var menu by remember { mutableStateOf(false) }
            PersonCard(person.name,{
                IconText(roleIcon(person.role),"${roleLabel(person.role)} · vào ${TripDates.showDay(person.approved)}",
                    maxLines=2)
            }) {
                if (group.me.canApprove && !person.canApprove) Box {
                    IconButton(onClick={ menu=true }) { Icon(Icons.Rounded.MoreVert,"Vai trò của ${person.name}") }
                    DropdownMenu(menu,{ menu=false }) {
                        roles.filterKeys { it!="owner" }.forEach { (role,label) ->
                            DropdownMenuItem(text={ Text(label) },leadingIcon={ Icon(roleIcon(role),null) },
                                trailingIcon=if (person.role==role) {{ Icon(Icons.Rounded.Check,null) }} else null,
                                onClick={ menu=false; action(TripAction.Role(person,role)) })
                        }
                        HorizontalDivider()
                        DropdownMenuItem(text={ Text("Xoá khỏi nhóm",color=colors.error) },
                            leadingIcon={ Icon(Icons.Rounded.PersonRemove,null,tint=colors.error) },
                            onClick={ menu=false; remove=person })
                    }
                } else if (person.uid==group.me.uid && !person.canApprove) {
                    // 15/12: nút icon (48dp) thay nút chữ để dòng "vai trò · vào ngày" không bị cắt ở 370dp.
                    IconButton(onClick={ remove=person }) {
                        Icon(Icons.AutoMirrored.Rounded.Logout,"Rời nhóm",tint=colors.error)
                    }
                }
            }
        }
    }
    remove?.let { person ->
        Form(if (person.uid==group.me.uid) "Rời nhóm?" else "Xoá ${person.name} khỏi nhóm?",
            { remove=null },{ action(TripAction.Role(person,null)); remove=null },true) {
            Text("Chỉ ảnh được tác giả chọn giữ lại mới còn trong nhóm.")
        }
    }
}

@Composable
private fun InviteCard(username: String, change: (String) -> Unit, ui: TripUi, action: (TripAction) -> Unit) {
    val colors = LokapTheme.colors
    Surface(shape=LokapTheme.shapes.card,color=colors.surface,border=BorderStroke(0.7.dp,colors.outline.copy(alpha=0.6f))) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                IconBadge(Icons.Rounded.PersonAdd)
                Text("Mời vào album",style=MaterialTheme.typography.titleMedium.copy(fontWeight=FontWeight.Bold))
            }
            Field("Tên tài khoản",username,Icons.Rounded.AlternateEmail,change)
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                PinkButton("Mời",{ action(TripAction.Invite(username)) },Modifier.weight(1f),
                    enabled=username.isNotBlank() && !ui.busy,leadingIcon=Icons.AutoMirrored.Rounded.Send)
                OutlinedButton(onClick={ action(TripAction.Invite(null)) },enabled=!ui.busy,shape=LokapTheme.shapes.button,
                    contentPadding=PaddingValues(horizontal=12.dp,vertical=8.dp),modifier=Modifier.weight(1f).fillMaxHeight()) {
                    Icon(Icons.Rounded.QrCode,null); Spacer(Modifier.width(6.dp))
                    Text("Tạo QR",maxLines=1,overflow=TextOverflow.Ellipsis)
                }
            }
            IconText(Icons.Rounded.Bolt,"Có mã hoặc lời mời là vào thẳng")
            ui.qr?.let { raw ->
                Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally,
                    verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    FriendQrCode(raw,"Mã mời chuyến đi",Modifier.widthIn(max=300.dp).clip(RoundedCornerShape(16.dp))
                        .background(Color.White).padding(20.dp))
                    TextButton(onClick={ action(TripAction.HideQr) }) {
                        Icon(Icons.Rounded.VisibilityOff,null); Spacer(Modifier.width(6.dp)); Text("Ẩn mã")
                    }
                }
            }
        }
    }
}

/** Thẻ một người: chữ cái đầu, tên, một dòng phụ có icon, các nút ở cuối. */
@Composable
private fun PersonCard(name: String, detail: @Composable () -> Unit, actions: @Composable RowScope.() -> Unit) {
    val colors = LokapTheme.colors
    Surface(shape=LokapTheme.shapes.card,color=colors.surface,border=BorderStroke(0.7.dp,colors.outline.copy(alpha=0.6f))) {
        Row(Modifier.fillMaxWidth().padding(start=12.dp,end=4.dp,top=10.dp,bottom=10.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            InitialAvatar(name)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                Text(name,style=MaterialTheme.typography.titleMedium.copy(fontWeight=FontWeight.SemiBold),
                    maxLines=1,overflow=TextOverflow.Ellipsis)
                detail()
            }
            actions()
        }
    }
}
