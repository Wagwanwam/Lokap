package vn.nhom2.lokap.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import vn.nhom2.lokap.core.audio.VoicePlayback
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme

/**
 * Nút nghe voice kèm ảnh: chạm để phát/dừng, vòng ngoài là tiến trình, bên cạnh là thời gian.
 * Nằm trên ảnh nên nền tối mờ, chữ trắng. Rời màn hình hoặc app xuống nền thì dừng.
 */
@Composable
fun VoicePlayButton(
    source: String,
    durationMs: Long,
    modifier: Modifier = Modifier
) {
    val playback by VoicePlayback.state.collectAsStateWithLifecycle()
    val mine = playback.source == source
    val playing = mine && playback.playing
    val loading = mine && playback.loading
    val failed = playback.failedSource == source
    val currentSource by rememberUpdatedState(source)

    // Thẻ cuộn khỏi danh sách / rời màn hình: dừng đúng nguồn của thẻ này
    DisposableEffect(source) { onDispose { VoicePlayback.stop(source) } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) VoicePlayback.stop(currentSource)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    val seconds = (durationMs + 500) / 1000
    val label = when {
        failed -> "Thử lại"
        playing -> formatVoiceTime(playback.positionMs)
        else -> formatVoiceTime(durationMs)
    }
    val description = when {
        playing || loading -> "Dừng voice"
        failed -> "Không phát được voice, chạm để thử lại"
        else -> "Nghe voice $seconds giây"
    }
    val pill = LokapTheme.shapes.pill
    Row(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(pill)
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable(role = Role.Button, onClickLabel = description) { VoicePlayback.toggle(source) }
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(modifier = Modifier.size(32.dp), contentAlignment = Alignment.Center) {
            val progress = if (playing && durationMs > 0) (playback.positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
            if (loading) {
                CircularProgressIndicator(modifier = Modifier.size(30.dp), color = Color.White, strokeWidth = 2.dp)
            } else {
                CircularProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.size(30.dp),
                    color = LokapTheme.colors.primary,
                    trackColor = Color.White.copy(alpha = 0.3f),
                    strokeWidth = 2.dp
                )
            }
            Icon(
                imageVector = when {
                    playing || loading -> Icons.Rounded.Pause
                    failed -> Icons.Rounded.Refresh
                    else -> Icons.Rounded.PlayArrow
                },
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(20.dp)
            )
        }
        Text(
            text = label,
            color = Color.White,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
        )
    }
}

/** 12 000 ms → "0:12". */
fun formatVoiceTime(ms: Long): String {
    val total = (ms.coerceAtLeast(0) + 500) / 1000
    return "%d:%02d".format(total / 60, total % 60)
}
