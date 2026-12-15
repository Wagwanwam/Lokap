package vn.nhom2.lokap.feature.composer

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import vn.nhom2.lokap.core.audio.VoicePlayback
import vn.nhom2.lokap.core.audio.VoiceRecorder
import vn.nhom2.lokap.core.designsystem.component.VoicePlayButton
import vn.nhom2.lokap.core.designsystem.component.formatVoiceTime
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.model.POST_VOICE_MAX_MS

/**
 * Voice kèm ảnh trong composer. Chưa có voice: nút mic, **giữ để ghi, thả để dừng** (tối đa 30 giây).
 * Đã ghi: nút nghe thử + nút xoá. Quyền micro chỉ xin khi chạm mic lần đầu; bị chặn hẳn thì mở Cài đặt.
 */
@Composable
internal fun VoiceRecordRow(
    voicePath: String?,
    voiceDurationMs: Long?,
    enabled: Boolean,
    onRecordingChanged: (Boolean) -> Unit,
    onRecorded: (path: String, durationMs: Long) -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    /** Chữ cạnh nút mic khi chưa ghi (bảng ✨); null = chỉ icon. */
    idleLabel: String? = null
) {
    val colors = LokapTheme.colors
    val context = LocalContext.current
    val isPreview = LocalInspectionMode.current
    val recorder = remember { VoiceRecorder(context.applicationContext) }
    var recording by remember { mutableStateOf(false) }
    var elapsed by remember { mutableLongStateOf(0L) }
    var askedOnce by rememberSaveable { mutableStateOf(false) }
    val currentOnRecorded by rememberUpdatedState(onRecorded)
    val recordingChanged by rememberUpdatedState(onRecordingChanged)

    fun finish(cancelled: Boolean = false) {
        if (!recording) return
        recording = false
        try {
            if (cancelled) recorder.cancel()
            else recorder.stop()?.let { clip -> currentOnRecorded(clip.file.absolutePath, clip.durationMs) }
        } finally {
            recordingChanged(false)
        }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) finish(cancelled = true)
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            finish(cancelled = true)
        }
    }
    LaunchedEffect(recording) {
        while (recording) {
            elapsed = recorder.elapsedMs()
            delay(100)
        }
        elapsed = 0L
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            Toast.makeText(context, "Giữ nút mic để ghi", Toast.LENGTH_SHORT).show()
        } else {
            val activity = context.findHostActivity()
            val blocked = activity != null &&
                !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.RECORD_AUDIO)
            if (blocked && askedOnce) context.openSettingsForApp()
            else Toast.makeText(context, "Cần quyền micro để ghi voice", Toast.LENGTH_SHORT).show()
        }
        askedOnce = true
    }
    fun hasMic() = isPreview || ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED

    Row(
        modifier = modifier.heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
    ) {
        if (voicePath != null && voiceDurationMs != null && !recording) {
            VoicePlayButton(source = voicePath, durationMs = voiceDurationMs)
            IconButton(
                enabled = enabled,
                onClick = {
                    VoicePlayback.stop(voicePath)
                    onRemove()
                }
            ) {
                Icon(Icons.Rounded.Close, contentDescription = "Xoá voice", tint = colors.textSecondary)
            }
        } else {
            val pill = LokapTheme.shapes.pill
            val description = if (recording) "Đang ghi âm, thả để dừng" else "Giữ để ghi âm"
            Row(
                modifier = Modifier
                    .clip(pill)
                    .background(if (recording) colors.error.copy(alpha = 0.18f) else colors.surfaceHigh)
                    .border(1.dp, if (recording) colors.error else colors.outline, pill)
                    .semantics {
                        contentDescription = description
                        role = Role.Button
                        // TalkBack không giữ được: chạm đúp mở xin quyền / hướng dẫn giữ
                        onClick(label = description) {
                            if (!hasMic()) permission.launch(Manifest.permission.RECORD_AUDIO)
                            else Toast.makeText(context, "Giữ nút mic để ghi", Toast.LENGTH_SHORT).show()
                            true
                        }
                    }
                    .pointerInput(enabled) {
                        if (!enabled) return@pointerInput
                        detectTapGestures(onPress = {
                            if (!hasMic()) {
                                permission.launch(Manifest.permission.RECORD_AUDIO)
                                return@detectTapGestures
                            }
                            VoicePlayback.stop()
                            recording = recorder.start(onMaxReached = { finish() })
                            if (!recording) {
                                Toast.makeText(context, "Không mở được micro", Toast.LENGTH_SHORT).show()
                                return@detectTapGestures
                            }
                            recordingChanged(true)
                            try {
                                finish(cancelled = !tryAwaitRelease())
                            } finally {
                                finish(cancelled = true)
                            }
                        })
                    }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = null,
                        tint = if (recording) colors.error else colors.textPrimary,
                        modifier = Modifier.size(24.dp)
                    )
                }
                if (!recording && idleLabel != null) {
                    Text(
                        text = idleLabel,
                        color = colors.textPrimary,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
                if (recording) {
                    Text(
                        text = "${formatVoiceTime(elapsed)} / ${formatVoiceTime(POST_VOICE_MAX_MS)}",
                        color = colors.textPrimary,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
            }
        }
    }
}

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

private fun Context.openSettingsForApp() {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { startActivity(intent) }
}
