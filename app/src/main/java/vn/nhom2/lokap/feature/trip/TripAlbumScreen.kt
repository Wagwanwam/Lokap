package vn.nhom2.lokap.feature.trip

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import vn.nhom2.lokap.core.designsystem.adaptive.*
import vn.nhom2.lokap.core.designsystem.component.PinkButton
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.collab.*

@Composable
internal fun AlbumContent(
    group: TripAlbum, ui: TripUi, choosing: Boolean, camera: () -> Unit, pick: () -> Unit, action: (TripAction) -> Unit
) {
    var people by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var stage by rememberSaveable { mutableStateOf<String?>(null) }
    var photo by rememberSaveable { mutableStateOf<String?>(null) }
    if (people) {
        BackHandler { people=false }
        Members(group,ui,{ people=false },action)
        return
    }
    LazyVerticalGrid(columns=PhotoGridCells,contentPadding=PaddingValues(16.dp),
        horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        item(span={ GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement=Arrangement.spacedBy(16.dp)) {
                if (choosing) Text(group.info.title,style=MaterialTheme.typography.titleLarge.copy(fontWeight=FontWeight.Bold))
                else AlbumHeader(group,pick,camera,{ people=true },{ editing=true },{ stage="" },ui.selection.isEmpty())
                // 15/12: ai trong nhóm cũng góp; chưa có chặng thì ảnh vào chặng "Chung".
                if (ui.selection.isNotEmpty()) Contribution(group,ui,action)
            }
        }
        if (!choosing && group.photos.isEmpty()) item(span={ GridItemSpan(maxLineSpan) }) {
            TripEmpty(Icons.Rounded.PhotoLibrary,"Chưa có ảnh")
        }
        if (!choosing) for (leg in group.stages) {
            item(key="stage-${leg.id}",span={ GridItemSpan(maxLineSpan) }) {
                StageHeader(leg,group.me.canEdit) { stage=leg.id }
            }
            items(group.photos.filter { it.stage == leg.id },key={ it.id }) { item ->
                PhotoTile(item,group.author(item)) { photo=item.id }
            }
        }
        if (group.more && !choosing) item(span={ GridItemSpan(maxLineSpan) }) {
            Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
                OutlinedButton(onClick={ action(TripAction.More) },shape=LokapTheme.shapes.button) {
                    Icon(Icons.Rounded.ExpandMore,null); Spacer(Modifier.width(6.dp)); Text("Xem thêm")
                }
            }
        }
    }
    if (editing) AlbumForm(group.info,{ editing=false },action,group.stages)
    stage?.let { key -> StageForm(group,group.stages.find { it.id==key },{ stage=null },action) }
    group.photos.find { it.id==photo }?.let { PhotoDialog(group,it,{ photo=null },action) }
}

/**
 * 15/12: ảnh bìa lớn (ảnh mới nhất), nhãn trạng thái và nút Sửa (chủ album) trên ảnh; thẻ ngày + vai trò + số ảnh,
 * người, chặng; hàng ô thao tác. Thêm chặng chỉ cho chủ album và chủ biên.
 */
@Composable
internal fun AlbumHeader(
    group: TripAlbum, onPick: () -> Unit, onCamera: () -> Unit, onPeople: () -> Unit, onEdit: () -> Unit,
    onStage: () -> Unit, canAdd: Boolean = true
) {
    val colors = LokapTheme.colors
    val status = remember(group.info) { TripDateRules.status(group.info,group.info.today()) }
    Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Box(Modifier.fillMaxWidth().clip(LokapTheme.shapes.card)) {
            CoverImage(group.photos.firstOrNull()?.url,Modifier.fillMaxWidth().aspectRatio(16f / 9f),thumbnail=false)
            StatusPill(status,Modifier.align(Alignment.TopStart).padding(12.dp))
            if (group.me.canApprove) IconButton(onClick=onEdit,modifier=Modifier.align(Alignment.TopEnd).padding(6.dp),
                colors=IconButtonDefaults.iconButtonColors(containerColor=Color.Black.copy(alpha=0.45f),
                    contentColor=Color.White)) { Icon(Icons.Rounded.Edit,"Sửa album") }
        }
        Surface(shape=LokapTheme.shapes.card,color=colors.surface,border=BorderStroke(0.7.dp,colors.outline.copy(alpha=0.6f))) {
            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    IconText(Icons.Rounded.CalendarMonth,TripDates.range(group.info.start,group.info.end),
                        Modifier.weight(1f),color=colors.textPrimary,maxLines=2)
                    RoleChip(group.me.role)
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceAround) {
                    Stat(Icons.Rounded.PhotoLibrary,group.photos.size,"ảnh")
                    Stat(Icons.Rounded.Group,group.members.size,"người")
                    Stat(Icons.Rounded.Flag,group.stages.size,"chặng")
                }
            }
        }
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            // Đang có ảnh chờ gửi thì chọn/chụp lại sẽ thay cả lô (TripAction.Choose), nên tạm khoá.
            ActionTile(Icons.Rounded.AddPhotoAlternate,"Góp ảnh",onPick,Modifier.weight(1f),primary=true,enabled=canAdd)
            ActionTile(Icons.Rounded.PhotoCamera,"Chụp",onCamera,Modifier.weight(1f),enabled=canAdd)
            ActionTile(Icons.Rounded.Group,"Thành viên",onPeople,Modifier.weight(1f))
            if (group.me.canEdit) ActionTile(Icons.Rounded.AddLocationAlt,"Thêm chặng",onStage,Modifier.weight(1f))
        }
    }
}

@Composable
private fun Stat(icon: ImageVector, count: Int, unit: String) {
    val colors = LokapTheme.colors
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        Icon(icon,null,Modifier.size(24.dp),tint=colors.primary)
        Text("$count",style=MaterialTheme.typography.titleMedium.copy(fontWeight=FontWeight.Bold),color=colors.textPrimary)
        Text(unit,style=MaterialTheme.typography.bodyMedium,color=colors.textSecondary)
    }
}

@Composable
private fun StageHeader(leg: TripStage, canEdit: Boolean, edit: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top=12.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        IconBadge(Icons.Rounded.Flag)
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
            Text(leg.name,style=MaterialTheme.typography.titleMedium.copy(fontWeight=FontWeight.Bold),
                maxLines=1,overflow=TextOverflow.Ellipsis)
            Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                IconText(Icons.Rounded.CalendarMonth,TripDates.show(leg.day))
                if (leg.place.isNotEmpty()) IconText(Icons.Rounded.Place,leg.place,Modifier.weight(1f,fill=false))
            }
        }
        if (canEdit) IconButton(onClick=edit) { Icon(Icons.Rounded.Edit,"Sửa chặng") }
    }
}

/** Ô ảnh bo góc; tên người gửi căn giữa trên nền tối ở đáy ảnh để luôn đọc được. */
@Composable
private fun PhotoTile(photo: TripPhoto, author: String, open: () -> Unit) {
    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp))
        .clickable(role=Role.Button,onClickLabel="Xem ảnh",onClick=open)) {
        PrivateImage(photo.url,Modifier.fillMaxSize(),thumbnail=true)
        Text(author,Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent,Color.Black.copy(alpha=0.7f))))
            .padding(start=6.dp,end=6.dp,top=14.dp,bottom=6.dp),
            style=MaterialTheme.typography.labelMedium.copy(fontWeight=FontWeight.SemiBold),color=Color.White,
            textAlign=TextAlign.Center,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
}

private fun TripAlbum.author(photo: TripPhoto) = members.find { it.uid==photo.author }?.name ?: "Đã rời nhóm"

@Composable
private fun Contribution(group: TripAlbum, ui: TripUi, action: (TripAction) -> Unit) {
    val colors = LokapTheme.colors
    // Chưa có chặng thì chỉ có "Chung"; có đúng một chặng thì chọn sẵn.
    val options = group.stages.ifEmpty { listOf(group.info.defaultStage) }
    var selected by rememberSaveable { mutableStateOf(options.singleOrNull()?.id.orEmpty()) }
    var expanded by remember { mutableStateOf(false) }
    // 15/12: ngày chụp chọn bằng lịch, trong ngày của album và không quá hôm nay; trống = giữ ngày chụp gốc.
    var day by rememberSaveable { mutableStateOf("") }
    val leg = options.find { it.id == selected }
    val taken = day.takeIf { it.isNotEmpty() }?.let(LocalDate::parse)
    val range = remember(group.info) { TripDateRules.takenRange(group.info,group.info.today()) }
    Surface(shape=LokapTheme.shapes.card,color=colors.surface,border=BorderStroke(1.dp,colors.primary.copy(alpha=0.5f))) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                IconBadge(Icons.Rounded.AddPhotoAlternate)
                Text("Ảnh đã chọn",style=MaterialTheme.typography.titleMedium.copy(fontWeight=FontWeight.Bold))
            }
            ui.selection.forEachIndexed { index, img ->
                Row(verticalAlignment=Alignment.CenterVertically) {
                    PrivateImage(img.path,Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)))
                    Text("Ảnh ${index+1}",Modifier.weight(1f).padding(horizontal=12.dp))
                    if (index > 0) IconButton(enabled=!ui.busy,onClick={
                        val files = ui.selection.toMutableList()
                        files.add(index-1,files.removeAt(index))
                        action(TripAction.Choose(files))
                    }) { Icon(Icons.Rounded.ArrowUpward,"Đưa lên") }
                    IconButton(enabled=!ui.busy,onClick={ action(TripAction.Choose(ui.selection-img)) }) {
                        Icon(Icons.Rounded.Close,"Bỏ ảnh")
                    }
                }
            }
            Box {
                OutlinedButton(onClick={ expanded=true },enabled=!ui.busy,shape=LokapTheme.shapes.button,
                    modifier=Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.Flag,null)
                    Text(leg?.name ?: "Chọn chặng",Modifier.weight(1f).padding(horizontal=8.dp),maxLines=1,
                        overflow=TextOverflow.Ellipsis)
                    Icon(Icons.Rounded.ArrowDropDown,null)
                }
                DropdownMenu(expanded,{ expanded=false }) {
                    options.forEach { row ->
                        DropdownMenuItem(text={ Text(row.name+" · "+TripDates.show(row.day)) },
                            leadingIcon={ Icon(Icons.Rounded.Flag,null) },onClick={ selected=row.id; expanded=false })
                    }
                }
            }
            if (range != null) DatePickField("Ngày chụp",taken,{ it in range },taken ?: range.endInclusive,
                { day=it.toString() },onClear={ day="" },earliest=range.start)
            PinkButton("Gửi ${ui.selection.size} ảnh · ${group.members.size} người",{ action(TripAction.Send(selected,day)) },
                Modifier.fillMaxWidth(),enabled=leg!=null && !ui.busy,loading=ui.busy,
                leadingIcon=Icons.AutoMirrored.Rounded.Send)
        }
    }
}

@Composable
private fun PhotoDialog(group: TripAlbum, photo: TripPhoto, close: () -> Unit, action: (TripAction) -> Unit) {
    val colors = LokapTheme.colors
    var confirm by remember { mutableStateOf<TripAction?>(null) }
    val author = group.author(photo)
    AlertDialog(onDismissRequest=close,confirmButton={ TextButton(onClick=close) { Text("Đóng") } },
        title={
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                InitialAvatar(author)
                Text(author,style=MaterialTheme.typography.titleMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
        },
        text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                PrivateImage(photo.url,Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp)))
                IconText(Icons.Rounded.Schedule,"Gửi ${photo.submittedAt.label()}")
                photo.takenAt?.let { IconText(Icons.Rounded.PhotoCamera,"Chụp ${it.label()}") }
                if (photo.authorJoin == group.me.joinId) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Checkbox(checked=photo.keep,onCheckedChange={ action(TripAction.Photo(photo,it)) })
                        Text("Giữ ảnh khi rời nhóm")
                    }
                    TextButton(onClick={ confirm=TripAction.Photo(photo,null) },
                        colors=ButtonDefaults.textButtonColors(contentColor=colors.error)) {
                        Icon(Icons.Rounded.DeleteOutline,null); Spacer(Modifier.width(6.dp)); Text("Rút ảnh")
                    }
                }
            }
        })
    confirm?.let { command ->
        Form("Rút ảnh khỏi album?",{ confirm=null },{ action(command); close() },true) {
            Text("Bản đã lưu ngoài ứng dụng vẫn có thể được xem.")
        }
    }
}

@LokapAdaptivePreviews
@Composable
private fun AlbumHeaderPreview() {
    val today = LocalDate.now()
    val me = TripMember("me","j1","owner",java.time.Instant.EPOCH,name="Thuận")
    LokapTheme {
        AlbumHeader(TripAlbum(TripInfo("t","Đà Lạt",today.toString(),today.plusDays(2).toString(),"Asia/Ho_Chi_Minh"),
            me,listOf(me),listOf(TripStage("s","Hồ Xuân Hương",today.toString(),1)),emptyList()),{},{},{},{},{})
    }
}
