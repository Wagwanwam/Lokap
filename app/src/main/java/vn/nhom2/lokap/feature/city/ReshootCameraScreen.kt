package vn.nhom2.lokap.feature.city

import android.Manifest
import android.content.pm.PackageManager
import android.view.Surface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.nhom2.lokap.core.designsystem.adaptive.centeredMaxWidth
import vn.nhom2.lokap.core.designsystem.component.EmptyState
import vn.nhom2.lokap.core.designsystem.component.GhostButton
import vn.nhom2.lokap.core.designsystem.component.GlassChip
import vn.nhom2.lokap.core.designsystem.component.LokapCircleIconButton
import vn.nhom2.lokap.core.designsystem.component.PinkButton
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.data.local.newImageDraft
import vn.nhom2.lokap.domain.city.CityRepository
import vn.nhom2.lokap.domain.city.HistoryItem
import vn.nhom2.lokap.domain.city.HistoryLoad
import vn.nhom2.lokap.domain.city.Reshoot
import vn.nhom2.lokap.domain.city.ReshootAngle
import vn.nhom2.lokap.domain.city.ReshootLoad
import vn.nhom2.lokap.domain.city.ReshootRequest
import vn.nhom2.lokap.domain.repository.AuthRepository
import vn.nhom2.lokap.domain.repository.LandmarkRepository
import vn.nhom2.lokap.domain.repository.SocialRepository

@Immutable
data class ReshootCameraUiState(
    val reference: HistoryItem? = null,
    val isGone: Boolean = false,
    val landmarkName: String = "",
    /** Khác null: đang trả lời lời nhờ. */
    val request: ReshootRequest? = null,
    /** Người nhận ảnh khi trả lời ("Chỉ gửi cho An"). */
    val recipientName: String = "",
    val opacity: Float = 0.5f,
    val angle: ReshootAngle = ReshootAngle.SAME,
    val capturePath: String? = null,
    val note: String = "",
    val isBusy: Boolean = false,
    val message: String? = null
) {
    val showOverlay: Boolean get() = angle == ReshootAngle.SAME && reference != null
}

sealed interface ReshootCameraEffect {
    data object Sent : ReshootCameraEffect
    data class OpenDraft(val draftId: String, val landmarkId: String, val landmarkName: String) : ReshootCameraEffect
}

/**
 * Tự chụp hoặc chụp trả lời lời nhờ: ảnh cũ mờ trên camera, thanh độ mờ, "Góc khác" khi góc cũ không còn tới được.
 * Sau khi chụp, ảnh cũ và ảnh mới hiện cạnh nhau. Tự chụp thì có thể góp thành tư liệu (đi qua hàng duyệt như 4a);
 * trả lời thì chỉ gửi cho người kia, không tạo gì công khai.
 */
@HiltViewModel
class ReshootCameraViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repository: CityRepository,
    landmarks: LandmarkRepository,
    private val social: SocialRepository,
    auth: AuthRepository
) : ViewModel() {
    private val landmarkId: String = savedState.get<String>("landmarkId").orEmpty()
    private val historyId: String = savedState.get<String>("historyId").orEmpty()
    private val requestId: String? = savedState.get<String>("requestId")
    private val me: String? = auth.currentUser.value?.id

    private val _uiState = MutableStateFlow(ReshootCameraUiState())
    val uiState: StateFlow<ReshootCameraUiState> = _uiState.asStateFlow()
    private val _effects = Channel<ReshootCameraEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    init {
        viewModelScope.launch {
            repository.observeItem(landmarkId, historyId).collect { load ->
                when (load) {
                    HistoryLoad.Loading -> Unit
                    HistoryLoad.Gone -> _uiState.update { it.copy(reference = null, isGone = true) }
                    is HistoryLoad.Loaded -> _uiState.update { it.copy(reference = load.item, isGone = false) }
                }
            }
        }
        viewModelScope.launch {
            landmarks.observeLandmark(landmarkId).collect { lm -> if (lm != null) _uiState.update { it.copy(landmarkName = lm.name) } }
        }
        if (requestId != null) viewModelScope.launch {
            repository.observeReshoot(requestId).collect { load ->
                when (load) {
                    ReshootLoad.Loading -> Unit
                    ReshootLoad.Gone -> _uiState.update { it.copy(request = null, isGone = true) }
                    is ReshootLoad.Loaded -> _uiState.update {
                        val r = load.request
                        val name = if (me == r.toId) r.fromName
                            else social.graph.value.users[r.toId]?.displayName ?: "bạn"
                        it.copy(request = r, recipientName = name, landmarkName = it.landmarkName.ifBlank { r.landmarkName })
                    }
                }
            }
        }
    }

    fun opacity(value: Float) = _uiState.update { it.copy(opacity = value.coerceIn(0f, 1f)) }
    fun angle(value: ReshootAngle) = _uiState.update { it.copy(angle = value) }
    fun note(value: String) = _uiState.update { it.copy(note = value.take(Reshoot.NOTE_MAX)) }
    fun captured(path: String) = _uiState.update { it.copy(capturePath = path, message = null) }
    fun failed(message: String) = _uiState.update { it.copy(message = message) }

    fun retake() {
        _uiState.value.capturePath?.let { File(it).delete() }
        _uiState.update { it.copy(capturePath = null, message = null) }
    }

    /** Trả lời: chỉ gửi cho người kia. */
    fun send() = busy {
        val s = _uiState.value
        val request = s.request ?: return@busy "Lời nhờ không còn"
        val path = s.capturePath ?: return@busy "Chụp một ảnh trước"
        repository.replyReshoot(request, path, s.angle, s.note).fold(
            onSuccess = { _uiState.update { it.copy(capturePath = null) }; _effects.send(ReshootCameraEffect.Sent); null },
            onFailure = { it.message ?: "Chưa gửi được, thử lại sau" }
        )
    }

    /** Tự chụp: tạo nháp tư liệu từ ảnh mới để góp (vẫn qua hàng duyệt). */
    fun contribute() = busy {
        val s = _uiState.value
        val path = s.capturePath ?: return@busy "Chụp một ảnh trước"
        val name = s.landmarkName.ifBlank { "Địa danh" }
        repository.createDraft(landmarkId, name, "file://$path").fold(
            onSuccess = { draft ->
                File(path).delete()
                _uiState.update { it.copy(capturePath = null) }
                _effects.send(ReshootCameraEffect.OpenDraft(draft.id, landmarkId, name))
                null
            },
            onFailure = { it.message ?: "Chưa tạo được nháp, thử lại sau" }
        )
    }

    private fun busy(block: suspend () -> String?) {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, message = null) }
            val error = block()
            _uiState.update { it.copy(isBusy = false, message = error) }
        }
    }

    override fun onCleared() {
        // Ảnh chụp chưa gửi, chưa góp: không giữ lại trong cache
        _uiState.value.capturePath?.let { File(it).delete() }
    }
}

@Composable
fun ReshootCameraRoute(
    onBack: () -> Unit,
    onSent: () -> Unit,
    onOpenDraft: (draftId: String, landmarkId: String, landmarkName: String) -> Unit,
    vm: ReshootCameraViewModel = hiltViewModel()
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(vm) {
        vm.effects.collect { effect ->
            when (effect) {
                ReshootCameraEffect.Sent -> onSent()
                is ReshootCameraEffect.OpenDraft -> onOpenDraft(effect.draftId, effect.landmarkId, effect.landmarkName)
            }
        }
    }
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    val reference = state.reference
    when {
        state.isGone -> Column(Modifier.fillMaxSize().background(colors.background)) {
            CityTopBar("Chụp tiếp", onBack = onBack)
            EmptyState("Tư liệu hoặc lời nhờ này không còn", modifier = Modifier.padding(spacing.lg))
        }
        state.capturePath == null -> Box(Modifier.fillMaxSize().background(Color.Black)) {
            var shutter by remember { mutableStateOf(0) }
            ReshootViewfinder(
                overlayUrl = reference?.imageUrl?.takeIf { state.showOverlay },
                opacity = state.opacity,
                shutter = shutter,
                onCaptured = vm::captured,
                onError = vm::failed,
                modifier = Modifier.fillMaxSize()
            )
            LokapCircleIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Quay lại", onBack,
                modifier = Modifier.statusBarsPadding().padding(spacing.md))
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.55f))
                    .navigationBarsPadding().padding(spacing.md),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(spacing.sm)
            ) {
                state.message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Color.White) }
                if (state.showOverlay) {
                    Slider(value = state.opacity, onValueChange = vm::opacity,
                        modifier = Modifier.centeredMaxWidth(480.dp).semantics { contentDescription = "Độ mờ ảnh cũ" })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    ReshootAngle.entries.forEach { a -> GlassChip(a.label, selected = state.angle == a, onClick = { vm.angle(a) }) }
                }
                Box(
                    Modifier.size(76.dp).clip(CircleShape).border(4.dp, Color.White, CircleShape).padding(6.dp)
                        .clip(CircleShape).background(Color.White)
                        .clickable(role = Role.Button) { shutter++ }
                        .semantics { contentDescription = "Chụp" }
                )
            }
        }
        else -> Column(Modifier.fillMaxSize().background(colors.background).imePadding()) {
            CityTopBar("So sánh", subtitle = state.landmarkName.ifBlank { null }, onBack = vm::retake)
            Column(
                Modifier.verticalScroll(rememberScrollState()).centeredMaxWidth(720.dp).padding(horizontal = spacing.lg)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(spacing.md)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    SidePhoto(reference?.imageUrl, reference?.let { "${it.years.label} · ${it.author.displayName}" } ?: "Ảnh cũ",
                        Modifier.weight(1f))
                    SidePhoto(state.capturePath, "Bây giờ · ${state.angle.label}", Modifier.weight(1f))
                }
                reference?.let { HistoryCredits(it) }
                OutlinedTextField(state.note, vm::note, label = { Text("Ghi chú") }, modifier = Modifier.fillMaxWidth())
                state.message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary) }
                if (state.request != null) {
                    PinkButton("Chỉ gửi cho ${state.recipientName}", onClick = vm::send, loading = state.isBusy,
                        modifier = Modifier.fillMaxWidth())
                } else {
                    PinkButton("Góp làm tư liệu", onClick = vm::contribute, loading = state.isBusy, modifier = Modifier.fillMaxWidth())
                }
                GhostButton("Chụp lại", onClick = vm::retake, enabled = !state.isBusy, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
internal fun SidePhoto(image: String?, label: String, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(LokapTheme.spacing.xs)) {
        HistoryPhoto(image, label, Modifier.fillMaxWidth().aspectRatio(3f / 4f), crop = true)
        Text(label, style = MaterialTheme.typography.labelMedium, color = LokapTheme.colors.textSecondary)
    }
}

/** Camera sau, ảnh cũ chồng lên với độ mờ [opacity]. Ảnh chụp ghi vào file tạm trong cache. */
@Composable
private fun ReshootViewfinder(
    overlayUrl: String?,
    opacity: Float,
    shutter: Int,
    onCaptured: (String) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestCaptured by rememberUpdatedState(onCaptured)
    val latestError by rememberUpdatedState(onError)
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        if (!ok) latestError("Cần quyền máy ảnh để chụp tiếp")
    }
    LaunchedEffect(Unit) { if (!granted) launcher.launch(Manifest.permission.CAMERA) }
    if (!granted) return

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    var capture by remember { mutableStateOf<ImageCapture?>(null) }
    DisposableEffect(lifecycleOwner) {
        var provider: ProcessCameraProvider? = null
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val cameraProvider = future.get().also { provider = it }
                val preview = androidx.camera.core.Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
                val imageCapture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setTargetRotation(previewView.display?.rotation ?: Surface.ROTATION_0)
                    .build()
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture)
                capture = imageCapture
            } catch (_: Exception) {
                latestError("Máy ảnh đang bận, thử lại sau")
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            provider?.unbindAll()
            capture = null
        }
    }

    LaunchedEffect(shutter) {
        if (shutter == 0) return@LaunchedEffect
        val c = capture ?: return@LaunchedEffect latestError("Máy ảnh chưa sẵn sàng")
        val out = newImageDraft(context.cacheDir)
        previewView.display?.let { c.targetRotation = it.rotation }
        c.takePicture(
            ImageCapture.OutputFileOptions.Builder(out).build(),
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(result: ImageCapture.OutputFileResults) = latestCaptured(out.absolutePath)
                override fun onError(exception: ImageCaptureException) {
                    out.delete()
                    latestError("Không lưu được ảnh, thử lại")
                }
            }
        )
    }

    Box(modifier) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        if (overlayUrl != null) {
            AsyncImage(model = overlayUrl, contentDescription = "Ảnh cũ để căn góc", contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().alpha(opacity))
        }
    }
}
