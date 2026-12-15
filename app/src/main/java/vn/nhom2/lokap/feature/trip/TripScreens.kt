package vn.nhom2.lokap.feature.trip

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import vn.nhom2.lokap.core.designsystem.adaptive.*
import vn.nhom2.lokap.core.designsystem.component.PinkButton
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.collab.*
import vn.nhom2.lokap.feature.addfriend.QrCameraPreview

// 15/12: bỏ vai trò Người xem; thành viên viewer cũ hiện là Người góp (đã góp ảnh được).
internal val roles = mapOf("owner" to "Chủ album", "editor" to "Chủ biên", "contributor" to "Người góp")
internal fun roleLabel(role: String) = roles[role] ?: "Người góp"
internal fun Instant.label() = TripDates.show(this)

@Composable
fun TripDestination(
    back: () -> Unit, open: (String) -> Unit, join: (String) -> Unit,
    id: String? = null, token: String? = null, image: String? = null,
    vm: TripViewModel = hiltViewModel()
) {
    val state by vm.ui.collectAsStateWithLifecycle()
    var selected by rememberSaveable { mutableStateOf(id) }
    var scanner by remember { mutableStateOf(false) }
    var invalid by remember { mutableStateOf(false) }
    var camera by remember { mutableStateOf(false) }
    val albumState = rememberSaveableStateHolder()
    val context = LocalContext.current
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
        if (image != null && state.selection.isEmpty()) vm.onAction(TripAction.Choose(listOf(SelectedImage(image))))
    }
    LifecycleResumeEffect(selected,token) {
        vm.load(selected,token)
        onPauseOrDispose { vm.pause() }
    }
    fun close() {
        when {
            scanner || camera -> { scanner = false; camera = false }
            image != null && selected != null -> selected = null
            else -> back()
        }
    }
    BackHandler(enabled=scanner || camera || (image != null && selected != null)) { close() }
    Column(Modifier.fillMaxSize().background(LokapTheme.colors.background)
        .windowInsetsPadding(WindowInsets.safeDrawing).imePadding()
        .padding(bottom=LocalTabBarSpace.current).centeredMaxWidth(ListMaxWidth)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick={ close() }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack,"Quay lại",Modifier.size(28.dp))
            }
            Text(when {
                scanner -> "Quét mã mời"
                camera -> "Chụp ảnh"
                token != null -> "Lời mời"
                image != null -> "Thêm vào chuyến đi"
                else -> state.album?.info?.title ?: "Album chung"
            },Modifier.weight(1f),style=MaterialTheme.typography.titleLarge,maxLines=1,overflow=TextOverflow.Ellipsis)
            if (!camera && !scanner) IconButton(onClick={ vm.load(selected,token) },enabled=!state.busy) {
                Icon(Icons.Rounded.Refresh,"Tải lại")
            }
        }
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.notice?.let { Text(it,Modifier.padding(horizontal=16.dp),color=LokapTheme.colors.primaryText) }
        if (permissionError) Text("Cần quyền máy ảnh",Modifier.padding(16.dp))
        when {
            scanner -> {
                if (invalid) Text("Mã mời không hợp lệ")
                QrCameraPreview(false,true,{}, { raw ->
                    if (scanner) {
                        val hash = TripQr.digest(raw)
                        invalid = hash == null
                        if (hash != null) { scanner=false; join(hash) }
                    }
                },Modifier.fillMaxSize())
            }
            camera -> TripCamera { path ->
                camera = false
                vm.onAction(TripAction.Choose(listOf(SelectedImage(path))))
            }
            token != null -> state.invite?.let { ticket ->
                InviteTicket(ticket,state.busy) { vm.onAction(TripAction.Join) }
            } ?: Loading("Đang mở lời mời…")
            selected != null -> state.album?.let {
                albumState.SaveableStateProvider(it.me.joinId) { AlbumContent(it,state,image != null,{ activate(false) },{
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },vm::onAction) }
            } ?: Loading("Đang mở album…")
            else -> state.home?.let {
                TripList(it, image != null, { t -> if (image == null) open(t) else selected=t },
                    join,{ activate(true) },vm::onAction)
            } ?: Loading("Đang tải album…")
        }
    }
}

@Composable
private fun Loading(text: String) {
    Row(Modifier.padding(16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        CircularProgressIndicator(Modifier.size(24.dp),strokeWidth=3.dp)
        Text(text)
    }
}

/** Thẻ lời mời ở màn mở bằng QR/link: icon lớn, giờ mời, nút Tham gia vào thẳng. */
@Composable
private fun InviteTicket(ticket: TripInvite, busy: Boolean, join: () -> Unit) {
    val colors = LokapTheme.colors
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) {
        Surface(shape=LokapTheme.shapes.card,color=colors.surface,border=BorderStroke(0.7.dp,colors.outline.copy(alpha=0.6f)),
            modifier=Modifier.fillMaxWidth()) {
            Column(Modifier.padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally,
                verticalArrangement=Arrangement.spacedBy(14.dp)) {
                IconBadge(Icons.Rounded.GroupAdd,size=72.dp)
                Text("Lời mời vào album chung",style=MaterialTheme.typography.titleLarge.copy(fontWeight=FontWeight.Bold),
                    textAlign=TextAlign.Center)
                IconText(Icons.Rounded.Schedule,"Mời lúc ${ticket.created.label()}")
                if (ticket.usable) PinkButton("Tham gia",join,Modifier.fillMaxWidth(),enabled=!busy,loading=busy,
                    leadingIcon=Icons.Rounded.GroupAdd)
                else IconText(Icons.Rounded.Block,"Lời mời đã bị thu hồi",color=colors.error)
            }
        }
    }
}

/**
 * 15/12: hai ô thao tác (Tạo album, Quét mã), lời mời đang chờ, rồi thẻ album có ảnh bìa (ảnh mới nhất), nhãn
 * trạng thái, tên và khoảng ngày. [choosing]: đang chọn album để thêm ảnh từ nơi khác, chỉ hiện các thẻ album.
 */
@Composable
internal fun TripList(
    home: TripHome, choosing: Boolean, open: (String) -> Unit, join: (String) -> Unit,
    scan: () -> Unit, action: (TripAction) -> Unit
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        if (!choosing) item {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                ActionTile(Icons.Rounded.Add,"Tạo album",{ editing=true },Modifier.weight(1f),primary=true)
                ActionTile(Icons.Rounded.QrCodeScanner,"Quét mã",scan,Modifier.weight(1f))
            }
        }
        if (!choosing) items(home.invites,key={ it.key }) { ticket -> InviteRow(ticket) { join(ticket.key) } }
        if (home.albums.isEmpty()) item { TripEmpty(Icons.Rounded.Luggage,"Chưa có album chung") }
        items(home.albums,key={ it.id }) { trip ->
            AlbumCard(trip,home.covers[trip.id]) { open(trip.id) }
        }
        if (!choosing) items(home.notices) { IconText(Icons.Rounded.Info,it,maxLines=3) }
    }
    if (editing) AlbumForm(null,{ editing=false },action)
}

@Composable
private fun InviteRow(ticket: TripInvite, join: () -> Unit) {
    val colors = LokapTheme.colors
    Surface(shape=LokapTheme.shapes.card,color=colors.surface,border=BorderStroke(0.7.dp,colors.outline.copy(alpha=0.6f)),
        modifier=Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal=16.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            IconBadge(Icons.Rounded.Mail)
            Text("Lời mời vào album",Modifier.weight(1f),style=MaterialTheme.typography.titleSmall.copy(
                fontWeight=FontWeight.SemiBold),maxLines=2)
            if (ticket.usable) Button(onClick=join,shape=LokapTheme.shapes.button,colors=ButtonDefaults.buttonColors(
                containerColor=colors.primary,contentColor=colors.buttonText)) { Text("Tham gia") }
            else Text("Đã thu hồi",color=colors.textTertiary)
        }
    }
}

@Composable
private fun AlbumCard(trip: TripInfo, cover: String?, open: () -> Unit) {
    val colors = LokapTheme.colors
    val status = remember(trip) { TripDateRules.status(trip,trip.today()) }
    Surface(onClick=open,shape=LokapTheme.shapes.card,color=colors.surface,
        border=BorderStroke(0.7.dp,colors.outline.copy(alpha=0.6f)),modifier=Modifier.fillMaxWidth()) {
        Column {
            Box {
                CoverImage(cover,Modifier.fillMaxWidth().aspectRatio(16f / 9f),thumbnail=true)
                StatusPill(status,Modifier.align(Alignment.TopStart).padding(12.dp))
            }
            Row(Modifier.padding(start=16.dp,end=8.dp,top=12.dp,bottom=12.dp),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    Text(trip.title,style=MaterialTheme.typography.titleMedium.copy(fontWeight=FontWeight.Bold),
                        maxLines=1,overflow=TextOverflow.Ellipsis)
                    IconText(Icons.Rounded.CalendarMonth,TripDates.range(trip.start,trip.end))
                }
                Icon(Icons.Rounded.ChevronRight,null,Modifier.size(28.dp),tint=colors.textTertiary)
            }
        }
    }
}

@Composable
internal fun Form(title: String, dismiss: () -> Unit, confirm: () -> Unit, valid: Boolean, fields: @Composable ColumnScope.() -> Unit) {
    AlertDialog(onDismissRequest=dismiss, title={ Text(title) },
        text={ Column(Modifier.widthIn(max=FormMaxWidth).imePadding().verticalScroll(rememberScrollState()),
            verticalArrangement=Arrangement.spacedBy(8.dp),content=fields) },
        confirmButton={ TextButton(onClick=confirm,enabled=valid) { Text("Xác nhận") } },
        dismissButton={ TextButton(onClick=dismiss) { Text("Huỷ") } })
}

@Composable
internal fun Field(label: String, text: String, icon: ImageVector? = null, change: (String) -> Unit) =
    OutlinedTextField(value=text,onValueChange=change,label={ Text(label) },singleLine=true,
        leadingIcon=icon?.let { { Icon(it,null) } },modifier=Modifier.fillMaxWidth())

/** Hôm nay theo múi giờ của album (múi giờ cũ lỗi thì theo máy). */
internal fun TripInfo.today(): LocalDate =
    LocalDate.now(runCatching { ZoneId.of(zone) }.getOrDefault(ZoneId.systemDefault()))

/**
 * 15/12: ngày chọn bằng lịch, chỉ từ hôm nay trở đi; ngày đã lưu vẫn giữ được khi sửa. Ô múi giờ ẩn đi
 * (album mới theo múi giờ máy, album cũ giữ múi giờ đã lưu).
 */
@Composable
internal fun AlbumForm(
    info: TripInfo?, dismiss: () -> Unit, action: (TripAction) -> Unit, stages: List<TripStage> = emptyList()
) {
    val id = rememberSaveable { info?.id ?: tripId() }
    val zone = rememberSaveable { info?.zone ?: ZoneId.systemDefault().id }
    val today = remember(zone) { TripInfo(id,"","","",zone).today() }
    var title by rememberSaveable { mutableStateOf(info?.title.orEmpty()) }
    var start by rememberSaveable { mutableStateOf(info?.start ?: today.toString()) }
    var end by rememberSaveable { mutableStateOf(info?.end ?: start) }
    val savedStart = info?.start?.let(LocalDate::parse)
    val savedEnd = info?.end?.let(LocalDate::parse)
    val from = LocalDate.parse(start)
    val value = TripInfo(id,title.trim(),start,end,zone)
    val coversStages = stages.all { it.day in start..end }
    Form(if (info==null) "Tạo album" else "Sửa album",dismiss,
        { action(TripAction.Save(value,info==null)); dismiss() },coversStages && runCatching { value.validate() }.isSuccess) {
        if (!coversStages) Text("Ngày của album phải bao gồm mọi chặng",color=LokapTheme.colors.error)
        Field("Tên album",title,Icons.Rounded.Edit) { title=it.take(80) }
        DatePickField("Từ ngày",from,{ TripDateRules.startAllowed(it,today,savedStart) },today,{ picked ->
            start=picked.toString()
            if (LocalDate.parse(end) < picked) end=picked.toString()
        })
        DatePickField("Đến ngày",LocalDate.parse(end),{ TripDateRules.endAllowed(it,from,today,savedEnd) },
            maxOf(from,today),{ end=it.toString() })
    }
}

@Composable
internal fun StageForm(group: TripAlbum, leg: TripStage?, dismiss: () -> Unit, action: (TripAction) -> Unit) {
    val id = rememberSaveable { leg?.id ?: tripId() }
    val today = remember { group.info.today() }
    val range = TripDateRules.stageRange(group.info,today)
    val saved = leg?.day?.let(LocalDate::parse)
    var name by rememberSaveable { mutableStateOf(leg?.name.orEmpty()) }
    var date by rememberSaveable { mutableStateOf(leg?.day ?: range?.start?.toString().orEmpty()) }
    var order by rememberSaveable { mutableStateOf((leg?.position ?: (group.stages.size+1)).toString()) }
    var place by rememberSaveable { mutableStateOf("") }
    val ordinal = order.toIntOrNull() ?: -1
    val day = date.takeIf { it.isNotEmpty() }?.let(LocalDate::parse)
    val allowed = { d: LocalDate -> TripDateRules.stageAllowed(d,group.info,today,saved) }
    Form("Chặng",dismiss,{
        action(TripAction.Stage(TripStage(id,name.trim(),checkNotNull(day).toString(),ordinal,place.trim()),leg==null))
        dismiss()
    },name.isNotBlank() && ordinal in 0..9999 && day != null && allowed(day)) {
        if (day == null) Text("Album đã qua ngày kết thúc",color=LokapTheme.colors.error)
        Field("Tên chặng",name,Icons.Rounded.Flag) { name=it.take(64) }
        // Album qua năm mới: lịch phải lùi được về ngày sớm nhất chọn được, kể cả khi chặng đang ở năm sau.
        if (day != null) DatePickField("Ngày",day,allowed,day,{ date=it.toString() },
            earliest=listOfNotNull(range?.start,saved).minOrNull())
        Field("Thứ tự",order,Icons.Rounded.FormatListNumbered) { order=it }
        if (leg==null) Field("Địa điểm (tuỳ chọn)",place,Icons.Rounded.Place) { place=it.take(80) }
    }
}

@LokapAdaptivePreviews
@Composable
private fun TripsPreview() {
    LokapTheme { TripList(TripHome(),false,{},{},{},{}) }
}

@LokapAdaptivePreviews
@Composable
private fun TripAlbumsPreview() {
    val today = LocalDate.now()
    LokapTheme {
        TripList(TripHome(albums=listOf(
            TripInfo("a","Đà Lạt",today.toString(),today.plusDays(2).toString(),"Asia/Ho_Chi_Minh"),
            TripInfo("b","Huế",today.plusDays(10).toString(),today.plusDays(12).toString(),"Asia/Ho_Chi_Minh"))),
            false,{},{},{},{})
    }
}
