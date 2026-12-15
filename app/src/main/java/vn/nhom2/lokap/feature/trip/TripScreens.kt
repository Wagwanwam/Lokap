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
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import vn.nhom2.lokap.core.designsystem.component.EmptyState
import vn.nhom2.lokap.core.designsystem.component.ErrorState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.intl.LocaleList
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
    "contributor" to "Người góp")
/** Thành viên mang vai trò viewer cũ hiện là Người góp vì đã góp ảnh được. */
internal fun roleLabel(role: String) = roles[role] ?: "Người góp"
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
        if (uris.isNotEmpty()) {
            if (selected != null && !state.offline) {
                drafts = false
                page = TripPage.ALBUM
            }
            vm.onAction(TripAction.Choose(uris.distinct().map { SelectedImage(it.toString()) }))
        }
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
    val contributing = !drafts && !state.offline && selected != null && state.album != null &&
        page == TripPage.ALBUM && state.selection.isNotEmpty()
    fun close() {
        when {
            scanner || camera -> { scanner = false; camera = false }
            drafts -> drafts = false
            page != TripPage.ALBUM -> page = TripPage.ALBUM
            image != null && selected != null -> selected = null
            contributing -> if (!state.busy) vm.onAction(TripAction.Choose(emptyList()))
            else -> back()
        }
    }
    BackHandler(enabled=contributing || scanner || camera || drafts || page != TripPage.ALBUM || (image != null && selected != null)) { close() }
    val colors = LokapTheme.colors
    val normal = !camera && !scanner && !drafts && !state.offline
    val inBook = normal && !contributing && image == null && selected != null && page == TripPage.ALBUM && state.album != null
    // Người tạo có thể đã rời màn thành viên trong lúc máy chủ xử lý lời mời.
    val showInvite = normal && page == TripPage.PEOPLE &&
        state.album?.let { it.me.canApprove && !it.info.closed } == true
    LaunchedEffect(showInvite, state.qr != null, state.busy) {
        if (!showInvite && state.qr != null && !state.busy) vm.onAction(TripAction.HideQr)
    }
    val shelf = normal && token == null && image == null && selected == null
    val snack = remember { SnackbarHostState() }
    val missing = normal && when {
        token != null -> state.invite == null
        selected != null -> state.album == null
        else -> state.home == null
    }
    val notice = state.notice
    var lastNotice by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(notice, page, drafts, selected, scanner, camera, missing) {
        val fresh = lastNotice != notice
        lastNotice = notice
        if (fresh && !missing && notice != null && !(contributing && notice == "Chỉ lưu trên máy này."))
            snack.showSnackbar(notice)
    }
    Box(Modifier.fillMaxSize().background(colors.background)
        .windowInsetsPadding(WindowInsets.safeDrawing).imePadding()
        .centeredMaxWidth(if (inBook || shelf) 1080.dp else ListMaxWidth)) {
      Column(Modifier.fillMaxSize()) {
        if (!inBook) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { close() }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Quay lại", Modifier.size(28.dp))
            }
            Text(when {
                scanner -> "Quét mã"
                camera -> "Chụp ảnh"
                drafts || (state.offline && token == null) -> "Ảnh chờ gửi"
                contributing -> "Góp ảnh"
                page.title != null -> page.title.orEmpty()
                token != null -> "Lời mời"
                image != null -> "Thêm vào chuyến đi"
                else -> state.album?.info?.title ?: "Album chung"
            }, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (shelf) IconButton(onClick = { activate(true) }) { Icon(Icons.Rounded.QrCodeScanner, "Quét QR") }
            if (normal && !contributing && token == null && image == null) DraftButton(state.drafts.size) { drafts = true }
            if (!camera && !scanner && !contributing && (drafts || page != TripPage.COVER)) IconButton(onClick = { vm.load(selected, token) }, enabled = !state.busy) {
                Icon(Icons.Rounded.Refresh, "Tải lại")
            }
        }
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (permissionError) Text("Cần quyền máy ảnh", Modifier.padding(16.dp))
        when {
            missing && notice != null -> Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                contentAlignment = Alignment.Center) {
                ErrorState(notice, { vm.load(selected, token) })
            }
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
                if (selected != null && !state.offline) {
                    drafts = false
                    page = TripPage.ALBUM
                }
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
                        Text("Hết hạn ${ticket.expires.label()}")
                        Button(onClick={ vm.onAction(TripAction.Join) },enabled=!state.busy) { Text("Tham gia") }
                    } else Text("Lời mời hết hiệu lực")
                }
            }
            selected != null -> state.album?.let {
                albumState.SaveableStateProvider(it.me.joinId) { AlbumContent(it,state,image != null,{ activate(false) },{
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },vm::onAction,page,{ value -> page=value },{ studio(it.info.id) },
                    { close() }, { drafts = true }, { vm.load(selected, token) }) }
            } ?: if (state.notice == null) {
                var slow by remember(selected) { mutableStateOf(false) }
                LaunchedEffect(selected) { kotlinx.coroutines.delay(6000); slow=true }
                Text(if (slow) "Chưa kết nối được máy chủ. Hãy kiểm tra mạng." else "Đang kiểm tra quyền xem…",
                    Modifier.padding(16.dp))
            } else Unit
            else -> state.home?.let {
                TripList(it, image != null, { t -> if (image == null) open(t) else selected = t },
                    join, vm::onAction)
            }
        }
      }
      SnackbarHost(snack, Modifier.align(if (contributing || page == TripPage.COVER) Alignment.TopCenter else Alignment.BottomCenter))
    }
}

@Composable
internal fun TripList(
    home: TripHome, choosing: Boolean, open: (String) -> Unit, join: (String) -> Unit,
    action: (TripAction) -> Unit
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(home.invites) {
        while (true) {
            now = Instant.now()
            val expires = home.invites.filter { it.validAt(now) }.minOfOrNull { it.expires } ?: break
            kotlinx.coroutines.delay(java.time.Duration.between(now, expires).toMillis().coerceAtLeast(1))
        }
    }
    val (active, expired) = home.invites.partition { it.validAt(now) }
    val colors = LokapTheme.colors
    val edge = if (LokapTheme.windowClass.isNarrow) 6.dp else 16.dp
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(150.dp),
            contentPadding = PaddingValues(start = edge, end = edge, top = 12.dp, bottom = 96.dp),
            horizontalArrangement = Arrangement.spacedBy(if (LokapTheme.windowClass.isNarrow) 8.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            val wide: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
            if (!choosing) items(active, span = { GridItemSpan(maxLineSpan) }) { ticket ->
                Card(Modifier.fillMaxWidth()) {
                    FlowRow(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween,
                        itemVerticalAlignment = Alignment.CenterVertically) {
                        Text("${ticket.ownerName} mời bạn vào album")
                        TextButton(onClick = { if (ticket.validAt(Instant.now())) join(ticket.key) }) {
                            Text("Xem lời mời", color = colors.primaryText)
                        }
                    }
                }
            }
            if (home.albums.isEmpty()) item(span = wide) {
                EmptyState("Chưa có album nào", Modifier.fillMaxWidth(),
                    if (choosing) null else "Tạo album", if (choosing) null else ({ editing = true }))
            }
            items(home.albums, key = { it.id }) { trip -> BookCover(trip, home.covers[trip.id]) { open(trip.id) } }
            if (!choosing) {
                items(home.notices, span = { GridItemSpan(maxLineSpan) }) { Text(it) }
                if (home.kept.isNotEmpty()) item(span = wide) { Text("Ảnh bạn cho giữ lại") }
                items(home.kept, span = { GridItemSpan(maxLineSpan) }) { item ->
                    var confirm by remember { mutableStateOf(false) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PrivateImage(tripThumbnail(item.photo.url), Modifier.size(64.dp))
                        Text(item.photo.submittedAt.label(), Modifier.weight(1f).padding(8.dp))
                        TextButton(onClick = { confirm = true }) { Text("Rút ảnh", color = colors.error) }
                    }
                    if (confirm) Form("Rút ảnh khỏi nhóm?", { confirm = false }, {
                        confirm = false
                        action(TripAction.Withdraw(item))
                    }, true, "Rút ảnh", true) { Text("Bản đã lưu ngoài ứng dụng vẫn có thể được xem.") }
                }
                items(expired, span = { GridItemSpan(maxLineSpan) }) {
                    Text("${it.ownerName} · Lời mời hết hạn", color = colors.textSecondary)
                }
            }
        }
        if (!choosing && home.albums.isNotEmpty()) FloatingActionButton(
            onClick = { editing = true }, modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            containerColor = colors.primary, contentColor = colors.onPrimary, shape = CircleShape
        ) { Icon(Icons.Rounded.Add, "Tạo album", Modifier.size(30.dp)) }
    }
    if (editing && !choosing) AlbumForm(null, { editing = false }, action)
}

@Composable
internal fun Form(title: String, dismiss: () -> Unit, confirm: () -> Unit, valid: Boolean,
    confirmText: String = "Xác nhận", danger: Boolean = false, fields: @Composable ColumnScope.() -> Unit) {
    // Đệm bàn phím cho cả hộp thoại, không chỉ phần chữ, để hai nút không nằm sau bàn phím.
    AlertDialog(onDismissRequest=dismiss, modifier=Modifier.imePadding(), containerColor=LokapTheme.colors.surface, title={ Text(title) },
        text={ Column(Modifier.widthIn(max=FormMaxWidth).verticalScroll(rememberScrollState()),
            verticalArrangement=Arrangement.spacedBy(8.dp),content=fields) },
        confirmButton={ TextButton(onClick=confirm,enabled=valid, colors = ButtonDefaults.textButtonColors(
            contentColor = if (danger) LokapTheme.colors.error else LokapTheme.colors.primaryText)) { Text(confirmText) } },
        dismissButton={ TextButton(onClick=dismiss) { Text("Huỷ") } })
}

@Composable
internal fun Field(label: String, text: String, change: (String) -> Unit) =
    OutlinedTextField(value=text,onValueChange=change,label={ Text(label) },singleLine=true,modifier=Modifier.fillMaxWidth())

/** Hôm nay theo múi giờ của album, múi giờ lỗi thì theo máy. */
internal fun TripInfo.today(): LocalDate =
    LocalDate.now(runCatching { ZoneId.of(zone) }.getOrDefault(ZoneId.systemDefault()))

private fun String.day() = runCatching { LocalDate.parse(this) }.getOrNull()

@Composable
internal fun AlbumForm(
    info: TripInfo?, dismiss: () -> Unit, action: (TripAction) -> Unit, stages: List<TripStage> = emptyList()
) {
    val id = rememberSaveable { info?.id ?: tripId() }
    var title by rememberSaveable { mutableStateOf(info?.title.orEmpty()) }
    var start by rememberSaveable { mutableStateOf(info?.start ?: LocalDate.now().toString()) }
    var end by rememberSaveable { mutableStateOf(info?.end ?: start) }
    var zone by rememberSaveable { mutableStateOf(info?.zone ?: ZoneId.systemDefault().id) }
    var open by rememberSaveable { mutableStateOf(info?.openHistory ?: false) }
    val value = TripInfo(id,title.trim(),start,end,zone,openHistory=open)
    val today = value.today()
    val from = start.day() ?: today
    var editZone by rememberSaveable { mutableStateOf(false) }
    val coversStages = stages.all { it.day in start..end }
    Form(if (info==null) "Tạo album" else "Sửa album",dismiss,
        { action(TripAction.Save(value,info==null)); dismiss() },coversStages && runCatching { value.validate() }.isSuccess,
        if (info == null) "Tạo" else "Lưu") {
        if (!coversStages) Text("Ngày của album phải bao gồm mọi chặng")
        Field("Tên album",title) { title=it.take(80) }
        DatePickField("Từ ngày", from, { TripDateRules.startAllowed(it, today, info?.start?.day()) }, today, {
            start = it.toString()
            if (end < start) end = start
        })
        DatePickField("Đến ngày", end.day(), { TripDateRules.endAllowed(it, from, today, info?.end?.day()) },
            maxOf(from, today), { end = it.toString() }, earliest = from)
        // Chỉ chọn được lúc tạo: đổi về sau là mở ảnh mà người gửi không biết.
        if (info == null) Row(Modifier.fillMaxWidth().toggleable(open, role = Role.Switch) { open = it }
            .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Người vào sau xem được ảnh cũ", Modifier.weight(1f).padding(end = 8.dp))
            Switch(open, null)
        }
        // Gập lại vẫn thấy múi giờ đang dùng và lý do nút Tạo bị khoá.
        val zoneProblem = TripZones.problem(zone)
        TextButton(onClick = { editZone = !editZone }) {
            Text("Múi giờ: $zone", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (editZone) ZoneField(zone, zoneProblem) { zone = it }
        else if (zoneProblem != null) Text(zoneProblem, color = LokapTheme.colors.error,
            style = MaterialTheme.typography.bodySmall)
    }
}

/** Mã múi giờ chỉ gồm chữ không dấu: bàn phím ASCII, không tự sửa, gợi ý tiếng Anh để bộ gõ không thêm dấu. */
private val ZoneKeyboard = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false,
    keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done, hintLocales = LocaleList("en-US"))

@Composable
private fun ZoneField(zone: String, problem: String?, change: (String) -> Unit) {
    val device = remember { ZoneId.systemDefault().id }
    val hints = remember(zone, device) { TripZones.suggest(zone, listOf(device, TripZones.EXAMPLE)) }
    OutlinedTextField(value = zone, onValueChange = change, label = { Text("Múi giờ") }, singleLine = true,
        isError = problem != null, supportingText = problem?.let { { Text(it) } },
        keyboardOptions = ZoneKeyboard, modifier = Modifier.fillMaxWidth())
    if (hints.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (id in hints) SuggestionChip(onClick = { change(id) }, label = { Text(id) })
    }
}

@Composable
internal fun StageForm(group: TripAlbum, leg: TripStage?, dismiss: () -> Unit, action: (TripAction) -> Unit) {
    val id = rememberSaveable { leg?.id ?: tripId() }
    var name by rememberSaveable { mutableStateOf(leg?.name.orEmpty()) }
    val today = group.info.today()
    val saved = leg?.day?.day()
    val range = remember(group.info, today) { runCatching { TripDateRules.stageRange(group.info, today) }.getOrNull() }
    var date by rememberSaveable { mutableStateOf(leg?.day ?: range?.start?.toString().orEmpty()) }
    val day = date.day()
    val allowed = { d: LocalDate -> range?.contains(d) == true || d == saved }
    var order by rememberSaveable { mutableIntStateOf(leg?.position ?: 0) }
    var place by rememberSaveable { mutableStateOf("") }
    val ordinal = if (leg != null) order else (group.stages.filter { it.day == date }.maxOfOrNull { it.position } ?: 0) + 1
    Form(if (leg == null) "Thêm chặng" else "Sửa chặng",dismiss,{
        action(TripAction.Stage(TripStage(id,name.trim(),date, ordinal, leg?.place ?: place.trim()),leg==null))
        dismiss()
    },name.isNotBlank() && ordinal in 0..9999 && date in group.info.start..group.info.end &&
        day != null && allowed(day), if (leg == null) "Thêm" else "Lưu") {
        Field("Tên chặng",name) { name=it.take(64) }
        if (day == null) Text("Album đã qua ngày kết thúc", color = LokapTheme.colors.error)
        else DatePickField("Ngày", day, allowed, day, { date = it.toString() },
            earliest = listOfNotNull(range?.start, saved).minOrNull())
        if (leg != null) {
            Text("Thứ tự trong ngày")
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton({ order-- }, enabled = order > 0) { Icon(Icons.Rounded.Remove, "Giảm thứ tự") }
                Text(order.toString())
                IconButton({ order++ }, enabled = order < 9999) { Icon(Icons.Rounded.Add, "Tăng thứ tự") }
            }
        }
        if (leg==null) Field("Địa điểm (tuỳ chọn)",place) { place=it.take(80) }
    }
}

@LokapAdaptivePreviews
@Composable
private fun TripsPreview() {
    LokapTheme { TripList(TripHome(albums = listOf("Huế mùa mưa", "Hè Đà Lạt").mapIndexed { i, name ->
        TripInfo(i.toString(), name, "2026-12-12", "2026-12-15", "UTC")
    }), false, {}, {}, {}) }
}
