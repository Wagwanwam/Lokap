package vn.nhom2.lokap.feature.trip

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.Instant
import vn.nhom2.lokap.core.designsystem.adaptive.*
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.collab.*
import vn.nhom2.lokap.domain.model.ConsentState

/** Phần bìa ở đầu album. */
@Composable
internal fun CoverHeader(
    group: TripAlbum, ui: TripUi, choose: () -> Unit, preview: () -> Unit, action: (TripAction) -> Unit
) {
    group.coverPhoto()?.let {
        PrivateImage(it.url,Modifier.fillMaxWidth().aspectRatio(16f/9f).clip(RoundedCornerShape(16.dp)))
    }
    if (!ui.busy) UnsavedCover(group,ui,action)
    PrintRight(group,ui,action)
    FlowRow(verticalArrangement=Arrangement.Center) {
        if (group.me.canSend && !group.info.closed && group.photos.isNotEmpty()) TextButton(onClick=choose) {
            Icon(Icons.Rounded.HowToVote,null); Text(if (group.me.canEdit) "Chọn bìa" else "Bầu bìa")
        }
        TextButton(onClick=preview) { Icon(Icons.AutoMirrored.Rounded.MenuBook,null); Text("Xem trước sách") }
    }
}

/** Bìa mình chọn chưa vào được album: mất mạng, hoặc người khác đã lưu trước. */
@Composable
private fun UnsavedCover(group: TripAlbum, ui: TripUi, action: (TripAction) -> Unit) {
    val draft = ui.cover ?: return
    val state = draft.against(group.info.cover,group.cover)
    if (state == CoverState.SAVED) return
    val allowed = group.me.canEdit && !group.info.closed
    val mine = group.photos.find { it.id == draft.photo }
    if (state == CoverState.READY) {
        Text("Bìa bạn chọn chưa lưu")
        mine?.let { PrivateImage(tripThumbnail(it.url),Modifier.size(96.dp).clip(RoundedCornerShape(12.dp))) }
        Row {
            TextButton(enabled=allowed,onClick={ action(TripAction.Cover(draft,group.info.cover)) }) { Text("Lưu lại") }
            TextButton(onClick={ action(TripAction.DropCover) }) { Text("Bỏ") }
        }
        return
    }
    val other = group.members.find { it.uid == group.cover?.by }?.name
    Text("Có người vừa đổi bìa")
    Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Choice(group.cover?.photo,if (other == null) "Bìa hiện tại" else "Bìa của $other","Giữ bìa này",true,
            Modifier.weight(1f)) { action(TripAction.DropCover) }
        Choice(mine,"Bìa bạn chọn","Dùng bìa này",allowed,Modifier.weight(1f)) {
            action(TripAction.Cover(draft,group.info.cover))
        }
    }
}

@Composable
private fun Choice(photo: TripPhoto?, title: String, label: String, enabled: Boolean, modifier: Modifier, pick: () -> Unit) {
    Column(modifier,horizontalAlignment=Alignment.CenterHorizontally) {
        Text(title,style=MaterialTheme.typography.labelLarge)
        Frame(photo,Modifier.fillMaxWidth().aspectRatio(1f))
        TextButton(onClick=pick,enabled=enabled) { Text(label) }
    }
}

/** Ô ảnh. Thiếu ảnh thì để trống chứ không báo lý do. */
@Composable
internal fun Frame(photo: TripPhoto?, modifier: Modifier) {
    val shape = modifier.clip(RoundedCornerShape(12.dp)).background(LokapTheme.colors.surfaceHigh)
    if (photo == null) Box(shape,contentAlignment=Alignment.Center) {
        Icon(Icons.Rounded.Image,"Chưa có ảnh",Modifier.size(28.dp),tint=LokapTheme.colors.textTertiary)
    } else PrivateImage(photo.url,shape)
}

@Composable
private fun PrintRight(group: TripAlbum, ui: TripUi, action: (TripAction) -> Unit) {
    val cover = group.cover ?: return
    val state = group.consent?.state
    val mine = cover.photo.author == group.me.uid
    val open = !group.info.closed
    if (mine && state != null) {
        Text(when (state) {
            ConsentState.PENDING -> "Nhóm xin in ảnh bìa của bạn trong sách"
            ConsentState.GRANTED -> "Bạn đã cho in ảnh bìa"
            else -> "Bạn không cho in ảnh bìa"
        })
        Row {
            if (state != ConsentState.GRANTED && open) TextButton(enabled=!ui.busy,
                onClick={ action(TripAction.AnswerPrint(ConsentState.GRANTED)) }) { Text("Cho in") }
            if (state == ConsentState.PENDING) TextButton(enabled=!ui.busy,
                onClick={ action(TripAction.AnswerPrint(ConsentState.DECLINED)) }) { Text("Từ chối") }
            if (state == ConsentState.GRANTED) TextButton(enabled=!ui.busy,
                onClick={ action(TripAction.AnswerPrint(ConsentState.REVOKED)) }) { Text("Rút quyền in") }
        }
    } else if (group.me.canEdit) when (state) {
        null -> if (open) TextButton(enabled=!ui.busy,onClick={ action(TripAction.AskPrint) }) {
            Icon(Icons.Rounded.Print,null); Text("Xin quyền in bìa")
        }
        ConsentState.PENDING -> Text("Đang chờ chủ ảnh cho in bìa")
        ConsentState.GRANTED -> Text("Bìa được phép in")
        else -> Text("Chủ ảnh không cho in bìa. Hãy chọn ảnh khác cho sách.")
    }
}

@Composable
internal fun CoverChooser(group: TripAlbum, ui: TripUi, close: () -> Unit, action: (TripAction) -> Unit) {
    // Bản bìa lúc mở màn. Người khác đổi trong lúc mình đang chọn thì phải hỏi lại, không đè.
    val base by rememberSaveable { mutableIntStateOf(group.info.cover) }
    // Mỗi lần mở màn tải phiếu một lần, chờ việc đang chạy xong mới gọi.
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(ui.busy) {
        if (!ui.busy && !loaded) {
            loaded = true
            action(TripAction.Votes)
        }
    }
    val count = ui.votes?.let(group::tally).orEmpty()
    val voted = ui.votes?.get(group.me.joinId)
    LazyVerticalGrid(columns=PhotoGridCells,contentPadding=PaddingValues(12.dp),
        horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        item(span={ GridItemSpan(maxLineSpan) }) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("Mỗi người một phiếu",Modifier.weight(1f))
                IconButton(enabled=!ui.busy,onClick={ action(TripAction.Votes) }) {
                    Icon(Icons.Rounded.Refresh,"Tải lại phiếu")
                }
            }
        }
        items(group.photos,key={ it.id }) { photo ->
            val votes = count[photo.id] ?: 0
            val chosen = photo.id == voted
            Column(horizontalAlignment=Alignment.CenterHorizontally) {
                Frame(photo,Modifier.fillMaxWidth().aspectRatio(1f))
                TextButton(enabled=!ui.busy && ui.votes != null && !group.info.closed,
                    onClick={ action(TripAction.Vote(photo)) },
                    modifier=Modifier.heightIn(min=48.dp).semantics {
                        contentDescription = (if (chosen) "Bỏ phiếu bầu" else "Bầu ảnh này") + ", $votes phiếu"
                    }) {
                    Icon(if (chosen) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,null,Modifier.size(24.dp))
                    Text(" $votes")
                }
                if (group.me.canEdit && !group.info.closed) {
                    if (photo.id == group.cover?.photo?.id) Text("Đang là bìa",Modifier.padding(vertical=12.dp))
                    else TextButton(enabled=!ui.busy,onClick={
                        action(TripAction.Cover(photo,base))
                        close()
                    }) { Text("Làm bìa") }
                }
            }
        }
        if (group.more) item(span={ GridItemSpan(maxLineSpan) }) {
            TextButton(onClick={ action(TripAction.More) }) { Text("Xem thêm") }
        }
    }
}

internal fun sampleAlbum(): TripAlbum {
    val me = TripMember("an","t","owner",Instant.EPOCH,name="An")
    val photo = TripPhoto("p","an","t","s",Instant.EPOCH,"")
    return TripAlbum(TripInfo("t","Huế – Hội An","2026-12-15","2026-12-18","Asia/Ho_Chi_Minh"),me,listOf(me),
        listOf(TripStage("s","Ngày đầu ở Huế","2026-12-15",0,"Đại Nội"),TripStage("s2","Hội An","2026-12-16",1)),
        List(4) { photo.copy(id="p$it") },emptyList(),emptyList())
}

@LokapAdaptivePreviews
@Composable
private fun ChooserPreview() {
    LokapTheme { CoverChooser(sampleAlbum(),TripUi(votes=mapOf("t" to "p1")),{},{}) }
}
