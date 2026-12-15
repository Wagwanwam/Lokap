package vn.nhom2.lokap.feature.trip

import android.Manifest
import vn.nhom2.lokap.core.network.ConnectivityObserver
import vn.nhom2.lokap.core.network.NetworkConnectivityObserver
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import vn.nhom2.lokap.core.designsystem.adaptive.*
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.collab.*
import vn.nhom2.lokap.domain.studio.BookQr
import vn.nhom2.lokap.feature.addfriend.QrCameraPreview

internal val roles = mapOf("owner" to "Chủ album", "editor" to "Chủ biên",
    "contributor" to "Người góp", "viewer" to "Người xem")
internal fun Instant.label() = atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd/MM HH:mm"))

@Composable
fun TripDestination(
    back: () -> Unit, open: (String) -> Unit, join: (String) -> Unit,
    id: String? = null, token: String? = null, image: String? = null,
    /** Mở sách của album đang xem. */
    studio: (String) -> Unit = {},
    /** Quét được QR sách: mã chuyến và mã sách. Màn sách tự kiểm quyền. */
    scanBook: (String, String) -> Unit = { _, _ -> },
    vm: TripViewModel = hiltViewModel()
) {
    val state by vm.ui.collectAsStateWithLifecycle()
    var selected by rememberSaveable { mutableStateOf(id) }
    var drafts by rememberSaveable { mutableStateOf(false) }
    var page by rememberSaveable(selected) { mutableStateOf(TripPage.ALBUM) }
    var scanner by remember { mutableStateOf(false) }
    var invalid by remember { mutableStateOf(false) }
    var camera by remember { mutableStateOf(false) }
    val albumState = rememberSaveableStateHolder()
    val context = LocalContext.current
    LaunchedEffect(vm,context) {
        NetworkConnectivityObserver(context.applicationContext).observe().collect {
            vm.network(it == ConnectivityObserver.Status.AVAILABLE)
        }
    }
    var permissionError by remember { mutableStateOf(false) }
    var wantScan by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris ->
        if (uris.isNotEmpty()) vm.onAction(TripAction.Choose(uris.distinct().map { SelectedImage(it.toString()) }))
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permissionError = !it
        scanner = it && wantScan
        camera = it && !wantScan
    }
    fun activate(scan: Boolean) {
        wantScan = scan
        permissionError = false
        if (ContextCompat.checkSelfPermission(context,Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            scanner = scan
            camera = !scan
        } else request.launch(Manifest.permission.CAMERA)
    }
    LaunchedEffect(vm) {
        vm.effects.collect { event ->
            when (event) {
                TripEffect.Back -> back()
                is TripEffect.Open -> open(event.id)
            }
        }
    }
    LaunchedEffect(image) {
        if (image != null) vm.receiveComposer(image)
    }
    LifecycleResumeEffect(selected,token) {
        vm.load(selected,token)
        onPauseOrDispose { vm.pause() }
    }
    fun close() {
        when {
            scanner || camera -> { scanner = false; camera = false }
            drafts -> drafts = false
            page != TripPage.ALBUM -> page = TripPage.ALBUM
            image != null && selected != null -> selected = null
            else -> back()
        }
    }
    BackHandler(enabled=scanner || camera || drafts || page != TripPage.ALBUM || (image != null && selected != null)) { close() }
    Column(Modifier.fillMaxSize().background(LokapTheme.colors.background)
        .windowInsetsPadding(WindowInsets.safeDrawing).imePadding()
        .centeredMaxWidth(ListMaxWidth)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick={ close() }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack,"Quay lại",Modifier.size(28.dp))
            }
            Text(when {
                scanner -> "Quét mã"
                camera -> "Chụp ảnh"
                drafts -> "Ảnh chờ và nháp"
                page.title != null -> page.title.orEmpty()
                token != null -> "Lời mời"
                image != null -> "Thêm vào chuyến đi"
                else -> state.album?.info?.title ?: "Album chung"
            },Modifier.weight(1f),style=MaterialTheme.typography.titleLarge,maxLines=1,overflow=TextOverflow.Ellipsis)
            if (!camera && !scanner && !drafts && token == null) TextButton(onClick={ drafts=true }) {
                Text("Nháp (${state.drafts.size})")
            }
            if (!camera && !scanner) IconButton(onClick={ vm.load(selected,token) },enabled=!state.busy) {
                Icon(Icons.Rounded.Refresh,"Tải lại")
            }
        }
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.notice?.let { Text(it,Modifier.padding(horizontal=16.dp),color=LokapTheme.colors.primaryText) }
        if (permissionError) Text("Cần quyền máy ảnh",Modifier.padding(16.dp))
        when {
            scanner -> {
                if (invalid) Text("Mã không hợp lệ")
                QrCameraPreview(false,true,{}, { raw ->
                    if (scanner) {
                        val hash = TripQr.digest(raw)
                        val page = BookQr.read(raw)
                        invalid = hash == null && page == null
                        if (page != null) { scanner=false; scanBook(page.first,page.second) }
                        if (hash != null) { scanner=false; join(hash) }
                    }
                },Modifier.fillMaxSize())
            }
            camera -> TripCamera { path ->
                camera = false
                vm.onAction(TripAction.Choose(listOf(SelectedImage(path))))
            }
            drafts || (state.offline && token == null) -> DraftList(state,selected,{
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },{ activate(false) },vm::onAction)
            state.offline -> Text("Chưa có mạng. Kết nối lại để kiểm tra lời mời.",Modifier.padding(16.dp))
            token != null -> state.invite?.let { ticket ->
                Column(Modifier.padding(20.dp).verticalScroll(rememberScrollState())) {
                    Text("${ticket.ownerName} mời bạn vào album · ${ticket.tripId.take(6)}")
                    if (ticket.validAt(Instant.now())) {
                        Text("Hết hạn ${ticket.created.plusSeconds(86400).label()}")
                        Button(onClick={ vm.onAction(TripAction.Join) },enabled=!state.busy) { Text(if (ticket.target.isBlank()) "Xin tham gia" else "Đồng ý tham gia") }
                    } else Text("Lời mời hết hiệu lực")
                }
            }
            selected != null -> state.album?.let {
                albumState.SaveableStateProvider(it.me.joinId) { AlbumContent(it,state,image != null,{ activate(false) },{
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },vm::onAction,page,{ value -> page=value },{ studio(it.info.id) }) }
            } ?: if (state.notice == null) {
                var slow by remember(selected) { mutableStateOf(false) }
                LaunchedEffect(selected) { kotlinx.coroutines.delay(6000); slow=true }
                Text(if (slow) "Chưa kết nối được máy chủ. Hãy kiểm tra mạng." else "Đang kiểm tra quyền xem…",
                    Modifier.padding(16.dp))
            } else Unit
            else -> state.home?.let {
                TripList(it, image != null, { t -> if (image == null) open(t) else selected=t },
                    join,{ activate(true) },vm::onAction)
            }
        }
    }
}

@Composable
private fun TripList(
    home: TripHome, choosing: Boolean, open: (String) -> Unit, join: (String) -> Unit,
    scan: () -> Unit, action: (TripAction) -> Unit
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        if (!choosing) item {
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Button(onClick={ editing=true }) { Icon(Icons.Rounded.Add,null); Text("Tạo album") }
                OutlinedButton(onClick=scan) { Icon(Icons.Rounded.QrCodeScanner,null); Text("Quét QR") }
            }
        }
        if (home.albums.isEmpty()) item { Text("Chưa có album chung") }
        items(home.albums, key={ it.id }) { trip ->
            OutlinedCard(onClick={ open(trip.id) },modifier=Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(trip.title,style=MaterialTheme.typography.titleMedium)
                    Text("${trip.start} – ${trip.end}" + if (trip.closed) " · Đã đóng" else "",style=MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (!choosing) {
            items(home.invites) { ticket ->
                val active = ticket.validAt(Instant.now())
                TextButton(onClick={ join(ticket.key) },enabled=active) {
                    Text(ticket.ownerName + if (active) " · Mời tham gia" else " · Đã hết hiệu lực")
                }
            }
            items(home.notices) { Text(it) }
            if (home.kept.isNotEmpty()) item { Text("Ảnh bạn cho giữ lại") }
            items(home.kept) { item ->
                var confirm by remember { mutableStateOf(false) }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    PrivateImage(tripThumbnail(item.photo.url),Modifier.size(64.dp))
                    Text(item.photo.submittedAt.label(),Modifier.weight(1f).padding(8.dp))
                    TextButton(onClick={ confirm=true }) { Text("Rút ảnh") }
                }
                if (confirm) Form("Rút ảnh khỏi nhóm?",{ confirm=false },{
                    confirm=false
                    action(TripAction.Withdraw(item))
                },true) { Text("Bản đã lưu ngoài ứng dụng vẫn có thể được xem.") }
            }
        }
    }
    if (editing) AlbumForm(null,{ editing=false },action)
}

@Composable
internal fun Form(title: String, dismiss: () -> Unit, confirm: () -> Unit, valid: Boolean, fields: @Composable ColumnScope.() -> Unit) {
    // Đệm bàn phím cho cả hộp thoại, không chỉ phần chữ, để hai nút không nằm sau bàn phím.
    AlertDialog(onDismissRequest=dismiss, modifier=Modifier.imePadding(), containerColor=LokapTheme.colors.surface, title={ Text(title) },
        text={ Column(Modifier.widthIn(max=FormMaxWidth).verticalScroll(rememberScrollState()),
            verticalArrangement=Arrangement.spacedBy(8.dp),content=fields) },
        confirmButton={ TextButton(onClick=confirm,enabled=valid) { Text("Xác nhận") } },
        dismissButton={ TextButton(onClick=dismiss) { Text("Huỷ") } })
}

@Composable
internal fun Field(label: String, text: String, change: (String) -> Unit) =
    OutlinedTextField(value=text,onValueChange=change,label={ Text(label) },singleLine=true,modifier=Modifier.fillMaxWidth())

@Composable
internal fun AlbumForm(
    info: TripInfo?, dismiss: () -> Unit, action: (TripAction) -> Unit, stages: List<TripStage> = emptyList()
) {
    val id = rememberSaveable { info?.id ?: tripId() }
    var title by rememberSaveable { mutableStateOf(info?.title.orEmpty()) }
    var start by rememberSaveable { mutableStateOf(info?.start ?: LocalDate.now().toString()) }
    var end by rememberSaveable { mutableStateOf(info?.end ?: start) }
    var zone by rememberSaveable { mutableStateOf(info?.zone ?: ZoneId.systemDefault().id) }
    val value = TripInfo(id,title.trim(),start,end,zone)
    val coversStages = stages.all { it.day in start..end }
    Form(if (info==null) "Tạo album" else "Sửa album",dismiss,
        { action(TripAction.Save(value,info==null)); dismiss() },coversStages && runCatching { value.validate() }.isSuccess) {
        if (!coversStages) Text("Ngày của album phải bao gồm mọi chặng")
        Field("Tên album",title) { title=it.take(80) }
        Field("Từ ngày · yyyy-MM-dd",start) { start=it }
        Field("Đến ngày · yyyy-MM-dd",end) { end=it }
        Field("Múi giờ",zone) { zone=it }
    }
}

@Composable
internal fun StageForm(group: TripAlbum, leg: TripStage?, dismiss: () -> Unit, action: (TripAction) -> Unit) {
    val id = rememberSaveable { leg?.id ?: tripId() }
    var name by rememberSaveable { mutableStateOf(leg?.name.orEmpty()) }
    var date by rememberSaveable { mutableStateOf(leg?.day ?: group.info.start) }
    var order by rememberSaveable { mutableStateOf((leg?.position ?: (group.stages.size+1)).toString()) }
    var place by rememberSaveable { mutableStateOf("") }
    val ordinal = order.toIntOrNull() ?: -1
    Form("Chặng",dismiss,{
        action(TripAction.Stage(TripStage(id,name.trim(),date,ordinal,place.trim()),leg==null))
        dismiss()
    },name.isNotBlank() && ordinal in 0..9999 && date in group.info.start..group.info.end &&
        runCatching { LocalDate.parse(date) }.isSuccess) {
        Field("Tên chặng",name) { name=it.take(64) }
        Field("Ngày · yyyy-MM-dd",date) { date=it }
        Field("Thứ tự",order) { order=it }
        if (leg==null) Field("Địa điểm (tuỳ chọn)",place) { place=it.take(80) }
    }
}

@LokapAdaptivePreviews
@Composable
private fun TripsPreview() {
    LokapTheme { TripList(TripHome(),false,{},{},{},{}) }
}
