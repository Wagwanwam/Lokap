package vn.nhom2.lokap.feature.trip

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.draw.clip
import vn.nhom2.lokap.core.designsystem.adaptive.LokapAdaptivePreviews
import vn.nhom2.lokap.core.designsystem.component.EmptyState
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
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

internal fun TripUi.albumName(trip: String): String {
    if (trip.isBlank()) return "Chưa chọn album"
    return album?.info?.takeIf { it.id == trip }?.title
        ?: home?.albums?.find { it.id == trip }?.title ?: "Album khác"
}

@Composable
private fun DraftNote(draft: TripDraft) {
    val colors = LokapTheme.colors
    val (icon, color) = when {
        draft.asked && !draft.scheduled -> Icons.Rounded.ErrorOutline to colors.error
        draft.status == DraftStatus.QUEUED -> Icons.Rounded.CloudOff to colors.textSecondary
        draft.scheduled -> Icons.Rounded.CloudUpload to colors.success
        draft.status == DraftStatus.LOCAL -> Icons.Rounded.AddLocationAlt to colors.primaryText
        else -> Icons.Rounded.ErrorOutline to colors.error
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(icon, null, Modifier.size(24.dp), tint = color)
        Text(draft.note(), color = color, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun DraftList(ui: TripUi, trip: String?, pick: () -> Unit, camera: () -> Unit, action: (TripAction) -> Unit) {
    val targets = ui.targets.filter { trip == null || it.trip == trip }
    val rows = ui.drafts.filter { trip == null || it.trip.isBlank() || it.trip == trip }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (ui.offline) Text("Chưa có mạng. Chỉ hiện ảnh của bạn trên máy này.")
                if (rows.isEmpty()) EmptyState("Không có ảnh chờ")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = pick, modifier = Modifier.weight(1f), enabled = !ui.busy) { Text("Chọn ảnh") }
                    OutlinedButton(onClick = camera, modifier = Modifier.weight(1f), enabled = !ui.busy) { Text("Chụp ảnh") }
                }
                if (targets.isEmpty() && rows.isNotEmpty()) Text("Mở album khi có mạng để chọn chặng.")
            }
        }
        items(rows, key = { it.key }) { draft ->
            var discard by remember { mutableStateOf(false) }
            var edit by remember { mutableStateOf(false) }
            val allowed = targets.filter { draft.trip.isEmpty() || it.trip == draft.trip }
            val index = allowed.find { it.trip == draft.trip }?.stages?.indexOf(draft.stage) ?: -1
            val stage = ui.album?.takeIf { it.info.id == draft.trip }?.stages?.find { it.id == draft.stage }
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        PrivateImage(draft.path, Modifier.size(88.dp).clip(RoundedCornerShape(12.dp)))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(ui.albumName(draft.trip), style = MaterialTheme.typography.titleMedium)
                            Text(stage?.name ?: when {
                                index >= 0 -> "Chặng ${index + 1}"
                                draft.stage.isEmpty() -> "Chưa chọn chặng"
                                else -> "Chặng cũ"
                            }, color = LokapTheme.colors.textSecondary)
                            DraftNote(draft)
                        }
                    }
                    if (draft.status == DraftStatus.SENDING || draft.status == DraftStatus.CONFIRMING)
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (draft.status != DraftStatus.CONFIRMING) Row(
                        Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (draft.scheduled) {
                            OutlinedButton({ action(TripAction.Stop(draft.key, false)) },
                                Modifier.weight(1f), enabled = !ui.busy) { Text("Dừng gửi") }
                        } else {
                            OutlinedButton({ edit = true }, Modifier.weight(1f), enabled = !ui.busy && allowed.isNotEmpty()) {
                                Text(if (draft.stage.isBlank()) "Chọn chặng" else "Gửi lại")
                            }
                            IconButton({ discard = true }, enabled = !ui.busy) {
                                Icon(Icons.Rounded.DeleteOutline, "Xoá nháp", tint = LokapTheme.colors.error)
                            }
                        }
                    }
                }
            }
            if (discard && !draft.scheduled) Form("Xoá nháp?", { discard = false }, {
                discard = false
                action(TripAction.Stop(draft.key, true))
            }, !ui.busy, "Xoá", true) { Text("Chỉ xoá bản trên máy. Ảnh đã gửi vẫn ở trong nhóm.") }
            if (edit && !draft.scheduled) DraftTargetForm(draft, allowed, ui, { edit = false }, action)
        }
    }
}

@Composable
private fun DraftTargetForm(draft: TripDraft, targets: List<TripTarget>, ui: TripUi,
    close: () -> Unit, action: (TripAction) -> Unit) {
    var trip by rememberSaveable { mutableStateOf(draft.trip.ifBlank { targets.singleOrNull()?.trip.orEmpty() }) }
    var stage by rememberSaveable { mutableStateOf(draft.stage) }
    val target = targets.find { it.trip == trip }
    Form("Gửi ảnh cho nhóm?",close,{
        action(TripAction.Retry(draft,checkNotNull(target),stage))
        close()
    },!ui.busy && target != null && stage in target.stages && (draft.status != DraftStatus.LOCKED || target.intake != draft.intake), "Gửi") {
        targets.forEach { item ->
            val title = ui.albumName(item.trip)
            FilterChip(selected=item.trip==trip,onClick={ trip=item.trip; stage="" },label={ Text(title) })
        }
        target?.stages?.forEachIndexed { index, id ->
            val name = ui.album?.takeIf { it.info.id == trip }?.stages?.find { it.id == id }?.name ?: "Chặng ${index+1}"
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
internal fun IntakeControl(group: TripAlbum, ui: TripUi, action: (TripAction) -> Unit, close: () -> Unit) {
    val locked = group.info.locked
    val count = ui.drafts.count { it.trip == group.info.id && it.scheduled }
    key(group.info.intake, locked) {
        Form(if (locked) "Mở đợt nhận mới?" else "Dừng nhận ảnh?", close, {
            close()
            action(TripAction.Toggle)
        }, !ui.busy, if (locked) "Mở lại" else "Dừng nhận", !locked) {
            if (!locked) Text("Máy này còn $count ảnh chờ gửi vào album.")
            Text("Ảnh chưa được máy chủ nhận sẽ về nháp. Tác giả cần xác nhận để gửi lại.")
        }
    }
}

@LokapAdaptivePreviews
@Composable
private fun DraftListPreview() {
    val group = sampleAlbum()
    val draft = TripDraft("an", "sample", group.info.id, group.me.joinId, group.info.intake, "s")
    val ui = TripUi(album = group, targets = listOf(group.target()), drafts = listOf(
        draft.copy(stage = ""), draft.copy(key = "waiting", status = DraftStatus.QUEUED),
        draft.copy(key = "failed", status = DraftStatus.FAILED)
    ))
    LokapTheme { DraftList(ui, group.info.id, {}, {}, {}) }
}
