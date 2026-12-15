package vn.nhom2.lokap.core.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import vn.nhom2.lokap.BuildConfig
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme

@Immutable
data class AppUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val notes: String
)

object AppUpdater {

    private fun versionManifestUrl(): String {
        val tag = if (BuildConfig.DEBUG) "latest-debug" else "latest-release"
        return "https://github.com/${BuildConfig.GITHUB_REPO}/releases/download/$tag/version.json"
    }

    suspend fun checkForUpdate(): AppUpdateInfo? = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(versionManifestUrl()).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5_000
                readTimeout = 5_000
                instanceFollowRedirects = true
                requestMethod = "GET"
            }
            try {
                if (conn.responseCode !in 200..299) return@runCatching null
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val remoteCode = json.optInt("versionCode", 0)
                val remoteName = json.optString("versionName", "").ifBlank { "1.0.$remoteCode" }
                val apkUrl = json.optString("apkUrl", "")
                val notes = json.optString("notes", "Đã có phiên bản Lokap mới.")
                if (remoteCode > BuildConfig.VERSION_CODE && apkUrl.startsWith("https://")) {
                    AppUpdateInfo(
                        versionCode = remoteCode,
                        versionName = remoteName,
                        apkUrl = apkUrl,
                        notes = notes
                    )
                } else {
                    null
                }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    suspend fun downloadApk(
        context: Context,
        apkUrl: String,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val outFile = File(dir, "lokap-update.apk")
            val conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                requestMethod = "GET"
            }
            try {
                if (conn.responseCode !in 200..299) {
                    error("Không tải được bản cập nhật (HTTP ${conn.responseCode})")
                }
                val total = conn.contentLengthLong.coerceAtLeast(1L)
                conn.inputStream.use { input ->
                    outFile.outputStream().use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var copied = 0L
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            output.write(buffer, 0, read)
                            copied += read
                            onProgress((copied.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }
            outFile
        }
    }

    fun installApk(context: Context, apkFile: File): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return false
        }
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
        return true
    }
}

@Composable
fun AppUpdateHost() {
    val context = LocalContext.current
    val colors = LokapTheme.colors
    val scope = rememberCoroutineScope()
    var updateInfo by remember { mutableStateOf<AppUpdateInfo?>(null) }
    var isDownloading by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var downloadedApk by remember { mutableStateOf<File?>(null) }

    LaunchedEffect(Unit) {
        updateInfo = AppUpdater.checkForUpdate()
    }

    val info = updateInfo ?: return
    AlertDialog(
        onDismissRequest = { if (!isDownloading) updateInfo = null },
        containerColor = colors.surface,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textSecondary,
        shape = RoundedCornerShape(20.dp),
        title = {
            Text(
                text = "Có bản cập nhật mới (v${info.versionName})",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = colors.textPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = info.notes,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
                if (isDownloading) {
                    LinearProgressIndicator(
                        progress = { progress },
                        color = colors.primary,
                        trackColor = colors.surfaceHigh,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "Đang tải ${(progress * 100).toInt()}%...",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary
                    )
                }
                if (errorText != null) {
                    Text(
                        text = errorText.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.error
                    )
                }
            }
        },
        dismissButton = {
            if (!isDownloading) {
                TextButton(onClick = { updateInfo = null }) {
                    Text("Để sau", color = colors.textSecondary)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isDownloading,
                onClick = {
                    val existing = downloadedApk
                    if (existing != null && existing.exists()) {
                        val launched = AppUpdater.installApk(context, existing)
                        if (launched) {
                            updateInfo = null
                        } else {
                            errorText = "Hãy bật \"Cho phép từ nguồn này\" cho Lokap rồi bấm Cài đặt lại."
                        }
                        return@TextButton
                    }
                    isDownloading = true
                    errorText = null
                    progress = 0f
                    scope.launch {
                        AppUpdater.downloadApk(
                            context = context,
                            apkUrl = info.apkUrl,
                            onProgress = { progress = it }
                        ).fold(
                            onSuccess = { file ->
                                isDownloading = false
                                downloadedApk = file
                                val launched = AppUpdater.installApk(context, file)
                                if (launched) {
                                    updateInfo = null
                                } else {
                                    errorText = "Hãy bật \"Cho phép từ nguồn này\" cho Lokap rồi bấm Cài đặt."
                                }
                            },
                            onFailure = { err ->
                                isDownloading = false
                                errorText = err.message ?: "Tải bản cập nhật thất bại."
                            }
                        )
                    }
                }
            ) {
                Text(
                    text = if (downloadedApk != null) "Cài đặt" else "Cập nhật ngay",
                    color = colors.primaryText,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    )
}
