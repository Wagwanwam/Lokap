package vn.nhom2.lokap.feature.trip

import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File
import vn.nhom2.lokap.domain.collab.tripId

/** [guide] vẽ đè lên khung ngắm, ví dụ ảnh mốc mờ để căn góc. Không vào ảnh chụp. */
@Composable
internal fun TripCamera(guide: @Composable BoxScope.() -> Unit = {}, onPhoto: (String) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val executor = ContextCompat.getMainExecutor(context)
    val view = remember { PreviewView(context) }
    val shooter = remember { ImageCapture.Builder().build() }
    var ready by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    DisposableEffect(owner) {
        val preview = Preview.Builder().build().also { it.surfaceProvider=view.surfaceProvider }
        val future = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        var closed = false
        future.addListener({
            if (!closed) try {
                provider = future.get()
                provider?.bindToLifecycle(owner,CameraSelector.DEFAULT_BACK_CAMERA,preview,shooter)
                ready=true
            } catch (_: Exception) { failed=true }
        },executor)
        onDispose {
            closed=true
            ready=false
            provider?.unbind(preview,shooter)
        }
    }
    Box(Modifier.fillMaxSize()) {
        AndroidView(factory={ view },modifier=Modifier.fillMaxSize())
        guide()
        if (failed) Text("Không mở được máy ảnh")
        FilledIconButton(modifier=Modifier.align(Alignment.BottomCenter).padding(24.dp).size(64.dp),
            enabled=ready,onClick={
                ready=false
                val out = File(context.cacheDir,"lokap_${tripId()}.jpg")
                shooter.takePicture(ImageCapture.OutputFileOptions.Builder(out).build(),executor,
                    object: ImageCapture.OnImageSavedCallback {
                        override fun onImageSaved(result: ImageCapture.OutputFileResults) { onPhoto(out.absolutePath) }
                        override fun onError(exception: ImageCaptureException) { failed=true; ready=true }
                    })
            }) { Icon(Icons.Rounded.CameraAlt,"Chụp",Modifier.size(32.dp)) }
    }
}
