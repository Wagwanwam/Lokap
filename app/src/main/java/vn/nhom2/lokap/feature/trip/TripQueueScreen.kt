package vn.nhom2.lokap.feature.trip

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import vn.nhom2.lokap.domain.collab.*

internal fun TripDraft.note(): String = if (asked && !scheduled) {
    "Chưa rõ ảnh đã vào album hay chưa. Có mạng rồi bấm Gửi lại hoặc Xoá để kiểm tra."
} else when (status) {
    DraftStatus.LOCAL -> "Chỉ lưu trên máy này."
    DraftStatus.QUEUED -> if (attempts == 0) "Sẽ gửi khi có mạng." else "Đang chờ thử lại · $attempts/5"
    DraftStatus.CONFIRMING -> "Đang xác nhận với máy chủ"
    DraftStatus.SENDING -> if (url == null) "Đang tải ảnh" else "Đang xác nhận"
    DraftStatus.LOCKED -> "Đợt nhận đã đóng. Ảnh trở về nháp."
    DraftStatus.REMOVED -> "Bạn không còn trong chuyến đi này hoặc đã mất quyền góp ảnh."
    DraftStatus.FAILED -> "Chưa gửi được. Hãy thử lại."
    DraftStatus.SENT -> "Đã gửi"
}

@Composable
internal fun DraftList(ui: TripUi, trip: String?, pick: () -> Unit, camera: () -> Unit, action: (TripAction) -> Unit) {
    val targets = ui.targets.filter { trip == null || it.trip == trip }
    val rows = ui.drafts.filter { trip == null || it.trip.isBlank() || it.trip == trip }
    LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        item {
            Row {
                OutlinedButton(onClick=pick,enabled=!ui.busy) { Text("Chọn ảnh") }
                TextButton(onClick=camera,enabled=!ui.busy) { Text("Chụp ảnh") }
            }
            if (rows.isEmpty()) Text("Chưa có ảnh chờ")
            if (ui.offline) Text("Chưa có mạng. Chỉ hiện ảnh của bạn trên máy này.")
            if (targets.isEmpty()) Text("Mở album khi có mạng để chọn chặng.")
        }
        items(rows,key={ it.key }) { draft ->
            var discard by remember { mutableStateOf(false) }
            var edit by remember { mutableStateOf(false) }
            val allowed = targets.filter { draft.trip.isEmpty() || it.trip == draft.trip }
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        PrivateImage(draft.path,Modifier.size(76.dp))
                        Column(Modifier.weight(1f).padding(start=12.dp)) {
                            val target = allowed.firstOrNull { it.trip == draft.trip }
                            val index = target?.stages?.indexOf(draft.stage) ?: -1
                            if (draft.trip.isNotBlank()) Text("Album ${draft.trip.take(6)}" +
                                if (index >= 0) " · Chặng ${index+1}" else "")
                            Text(draft.note())
                        }
                    }
                    if (draft.status == DraftStatus.SENDING) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (draft.status == DraftStatus.CONFIRMING) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else if (draft.scheduled) {
                        TextButton(enabled=!ui.busy,onClick={ action(TripAction.Stop(draft.key,false)) }) {
                            Text("Dừng gửi và giữ nháp")
                        }
                    } else {
                        Row {
                            if (allowed.isNotEmpty()) TextButton(enabled=!ui.busy,onClick={ edit=true }) {
                                Text(if (draft.stage.isEmpty()) "Chọn chặng" else "Sửa hoặc gửi lại")
                            }
                            TextButton(enabled=!ui.busy,onClick={ discard=true }) { Text("Xoá nháp") }
                        }
                    }
                }
            }
            if (discard) Form("Xoá nháp?",{ discard=false },{
                discard=false
                action(TripAction.Stop(draft.key,true))
            },true) { Text("Chỉ xoá bản trên máy. Ảnh đã gửi vẫn ở trong nhóm.") }
            if (edit) DraftTargetForm(draft,allowed,ui.album,{ edit=false },action)
        }
    }
}

@Composable
private fun DraftTargetForm(draft: TripDraft, targets: List<TripTarget>, album: TripAlbum?,
    close: () -> Unit, action: (TripAction) -> Unit) {
    var trip by rememberSaveable { mutableStateOf(draft.trip.ifBlank { targets.singleOrNull()?.trip.orEmpty() }) }
    var stage by rememberSaveable { mutableStateOf(draft.stage) }
    val target = targets.find { it.trip == trip }
    Form("Gửi ảnh cho nhóm?",close,{
        action(TripAction.Retry(draft,checkNotNull(target),stage))
        close()
    },target != null && stage in target.stages && (draft.status != DraftStatus.LOCKED || target.intake != draft.intake)) {
        targets.forEach { item ->
            val title = album?.info?.takeIf { it.id == item.trip }?.title ?: "Album ${item.trip.take(6)}"
            FilterChip(selected=item.trip==trip,onClick={ trip=item.trip; stage="" },label={ Text(title) })
        }
        target?.stages?.forEachIndexed { index, id ->
            val name = album?.stages?.find { it.id == id }?.name ?: "Chặng ${index+1}"
            FilterChip(selected=stage==id,onClick={ stage=id },label={ Text(name) })
        }
        val rejoined = target != null && draft.joinId.isNotEmpty() && target.joinId != draft.joinId
        if (rejoined) Text("Bạn đã vào lại nhóm. Ảnh sẽ được gửi như ảnh mới.")
        else if (draft.boundStage != null) Text("Máy chủ sẽ kiểm tra lần gửi trước để tránh trùng ảnh.")
        if (target != null && target.intake != draft.intake && draft.intake.isNotEmpty())
            Text("Xác nhận gửi vào đợt nhận mới.")
    }
}

@Composable
internal fun IntakeControl(group: TripAlbum, ui: TripUi, action: (TripAction) -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    val locked = group.info.locked
    if (group.info.closed) {
        Text("Album đã đóng")
        return
    }
    val count = ui.drafts.count { it.trip == group.info.id && it.scheduled }
    if (locked) Text("Đã dừng nhận ảnh")
    if (!group.me.canApprove) return
    TextButton(enabled=!ui.busy,onClick={ confirm=true }) {
        Text(if (locked) "Mở lại" else "Dừng nhận ảnh")
    }
    if (confirm) key(group.info.intake,locked) {
        Form(if (locked) "Mở đợt nhận mới?" else "Dừng nhận ảnh?",{ confirm=false },{
            confirm=false
            action(TripAction.Toggle)
        },true) {
            if (!locked) Text("Máy này còn $count ảnh chờ gửi vào album.")
            Text("Ảnh chưa được máy chủ nhận sẽ về nháp. Tác giả cần xác nhận để gửi lại.")
        }
    }
}
