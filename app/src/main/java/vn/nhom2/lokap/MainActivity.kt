package vn.nhom2.lokap

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch
import vn.nhom2.lokap.core.designsystem.adaptive.scaledScreen
import vn.nhom2.lokap.core.designsystem.theme.LocalStatusBarIcons
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.core.designsystem.theme.StatusBarIconsState
import vn.nhom2.lokap.core.designsystem.theme.ThemeManager
import vn.nhom2.lokap.core.designsystem.theme.ThemeMode
import vn.nhom2.lokap.core.navigation.AppNavHost
import vn.nhom2.lokap.core.notifications.PushNotificationIntents
import vn.nhom2.lokap.core.notifications.PushNotificationPayload
import vn.nhom2.lokap.core.notifications.registration.PushRegistrationManager
import vn.nhom2.lokap.core.permissions.NotificationPermission
import vn.nhom2.lokap.core.update.AppUpdateHost
import vn.nhom2.lokap.domain.repository.AuthRepository
import vn.nhom2.lokap.domain.repository.AuthSession
import vn.nhom2.lokap.domain.repository.NotificationRepository
import vn.nhom2.lokap.widget.FriendPhotoWidget
import vn.nhom2.lokap.widget.FriendPhotoWidgetSync
import vn.nhom2.lokap.widget.FriendPhotoWidgetWorker

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var auth: AuthRepository
    @Inject lateinit var pushRegistration: PushRegistrationManager
    @Inject lateinit var notifications: NotificationRepository
    @Inject lateinit var widgetSync: FriendPhotoWidgetSync

    private var pendingPush by mutableStateOf<PushNotificationPayload?>(null)
    private var handledPushKey: String? = null
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { pushRegistration.refreshRegistration() }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        // Co giãn theo tỉ lệ: máy rộng hơn máy chuẩn thì tăng mật độ cho cả Activity (xem UiScale.kt).
        // Xoay hoặc đổi cỡ hiển thị thì Activity dựng lại (manifest không khai báo configChanges) và tính lại từ cấu hình thật.
        val real = newBase.resources.configuration
        val scaled = scaledScreen(
            densityDpi = real.densityDpi,
            widthDp = real.screenWidthDp,
            heightDp = real.screenHeightDp,
            smallestWidthDp = real.smallestScreenWidthDp
        ) ?: return
        applyOverrideConfiguration(
            Configuration().apply {
                fontScale = 0f // chưa xác định: giữ cỡ chữ người dùng chọn
                densityDpi = scaled.densityDpi
                screenWidthDp = scaled.widthDp
                screenHeightDp = scaled.heightDp
                smallestScreenWidthDp = scaled.smallestWidthDp
            }
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        widgetSync.start()
        handledPushKey = savedInstanceState?.getString("handled_push_key")
        pendingPush = PushNotificationIntents.read(this, intent)?.takeUnless {
            handledPushKey == "${it.recipientId}/${it.notificationId}"
        }
        setContent {
            val session by auth.session.collectAsStateWithLifecycle()
            val signedInUserId = (session as? AuthSession.SignedIn)?.user?.id
            LaunchedEffect(signedInUserId) {
                if (signedInUserId != null) requestNotificationPermissionOnce()
                // Đăng nhập / đăng xuất / đổi tài khoản: widget ảnh bạn bè đổi theo (đăng xuất → trống)
                FriendPhotoWidgetWorker.enqueueNow(this@MainActivity)
            }
            val themeMode by ThemeManager.themeMode.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val isDark = when (themeMode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> systemDark
            }

            // Màn có nền tối cố định dưới thanh trạng thái (Bản đồ) xin icon sáng cả ở giao diện sáng (LK-06);
            // rời màn đó thì icon tự về theo giao diện.
            val statusBarIcons = remember { StatusBarIconsState() }
            val lightStatusIcons = isDark || statusBarIcons.hasDarkContentUnder

            DisposableEffect(isDark, lightStatusIcons) {
                enableEdgeToEdge(
                    statusBarStyle = if (lightStatusIcons) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (isDark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    }
                )
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !lightStatusIcons
                    isAppearanceLightNavigationBars = !isDark
                }
                onDispose {}
            }

            CompositionLocalProvider(LocalStatusBarIcons provides statusBarIcons) {
                LokapTheme(themeMode = themeMode) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(LokapTheme.colors.background)
                    ) {
                        AppNavHost(
                            pendingPush = pendingPush,
                            signedInUserId = signedInUserId,
                            onPushHandled = ::onPushHandled
                        )
                        AppUpdateHost()
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handledPushKey = null
        pendingPush = PushNotificationIntents.read(this, intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("handled_push_key", handledPushKey)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        // Reconcile permission changes made in Android Settings, including disabled app notifications.
        pushRegistration.refreshRegistration()
    }

    private fun requestNotificationPermissionOnce() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            NotificationPermission.isGranted(this) || NotificationPermission.wasRequested(this)) return
        NotificationPermission.markRequested(this)
        // A previous denial (e.g. onboarding in an older version) is changed through Settings.
        if (!shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun onPushHandled(payload: PushNotificationPayload) {
        if (pendingPush != payload) return
        handledPushKey = "${payload.recipientId}/${payload.notificationId}"
        pendingPush = null
        PushNotificationIntents.clear(intent)
        // Mở từ widget: không có thông báo thật nào để đánh dấu đã đọc
        if (payload.notificationId.startsWith(FriendPhotoWidget.WIDGET_NOTIFICATION_PREFIX)) return
        if (auth.currentUser.value?.id == payload.recipientId) {
            lifecycleScope.launch {
                if (auth.currentUser.value?.id == payload.recipientId) {
                    notifications.markNotificationRead(payload.notificationId)
                }
            }
        }
    }
}
