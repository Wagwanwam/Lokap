package vn.nhom2.lokap.feature.twinshot.session

import android.view.Surface
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import vn.nhom2.lokap.data.local.newImageDraft

/**
 * Khung ngắm camera sau (chép từ ReshootViewfinder, bỏ ảnh chồng). Quyền CAMERA do màn phòng xin trước (C04),
 * composable này chỉ hiện khi đã có quyền. Mỗi lần [shutter] tăng thì chụp một ảnh vào file tạm trong cache.
 */
@Composable
internal fun TwinCamera(
    shutter: Int,
    onCaptured: (String) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestCaptured by rememberUpdatedState(onCaptured)
    val latestError by rememberUpdatedState(onError)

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

    Box(modifier.semantics { contentDescription = "Khung ngắm máy ảnh" }) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
    }
}
