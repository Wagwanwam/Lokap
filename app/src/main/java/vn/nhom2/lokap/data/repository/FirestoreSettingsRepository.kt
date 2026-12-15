package vn.nhom2.lokap.data.repository

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import vn.nhom2.lokap.data.remote.Fs
import vn.nhom2.lokap.data.remote.toAppException
import vn.nhom2.lokap.di.ApplicationScope
import vn.nhom2.lokap.domain.model.AppSettingsData
import vn.nhom2.lokap.domain.model.LocationLevel
import vn.nhom2.lokap.domain.repository.AppException
import vn.nhom2.lokap.domain.repository.AuthRepository
import vn.nhom2.lokap.domain.repository.AuthSession
import vn.nhom2.lokap.domain.repository.SettingsRepository

/** Mức vị trí, trạng thái trực tuyến và thông báo ở `users/{uid}/private/profile`. */
@Singleton
class FirestoreSettingsRepository @Inject constructor(
    private val dbLazy: dagger.Lazy<FirebaseFirestore>,
    private val auth: AuthRepository,
    @ApplicationScope appScope: CoroutineScope
) : SettingsRepository {

    private val db: FirebaseFirestore get() = dbLazy.get()

    private val _settings = MutableStateFlow(AppSettingsData())
    override val settings: StateFlow<AppSettingsData> = _settings.asStateFlow()

    init {
        appScope.launch {
            auth.session
                .map { (it as? AuthSession.SignedIn)?.user?.id }
                .distinctUntilChanged()
                .collectLatest { uid ->
                    _settings.value = AppSettingsData()
                    if (uid == null) return@collectLatest
                    // Giữ cài đặt đã biết trong lúc kết nối lại, bỏ listener khi đổi tài khoản.
                    privateProfile(uid).watch()
                        .retryListen<DocumentSnapshot?>(fallback = null)
                        .filterNotNull()
                        .collect { doc ->
                            if (auth.currentUser.value?.id == uid) _settings.value = doc.toSettings()
                        }
                }
        }
    }

    override suspend fun refresh(): Result<Unit> = appCall {
        val uid = requireMe()
        val updated = privateProfile(uid).get().await().toSettings()
        if (requireMe() != uid) throw AppException("Phiên đăng nhập đã thay đổi", AppException.Reason.NOT_SIGNED_IN)
        _settings.value = updated
    }

    override suspend fun update(transform: (AppSettingsData) -> AppSettingsData): Result<Unit> = appCall {
        val uid = requireMe()
        val before = _settings.value
        val after = transform(before)
        val changes = after.changesFrom(before)
        if (changes.isEmpty()) return@appCall
        // Chỉ ghi phần thay đổi. Snapshot listener cũng nhận cập nhật cục bộ và rollback của SDK.
        _settings.compareAndSet(before, after)
        try {
            privateProfile(uid).set(changes, SetOptions.merge()).await()
        } catch (e: Exception) {
            if (e !is CancellationException && auth.currentUser.value?.id == uid) {
                _settings.compareAndSet(after, before)
            }
            throw e
        }
        Unit
    }

    private fun privateProfile(uid: String) = db.collection(Fs.USERS).document(uid)
        .collection(Fs.PRIVATE).document(Fs.PROFILE)

    private fun requireMe(): String = auth.currentUser.value?.id
        ?: throw AppException("Bạn cần đăng nhập lại", AppException.Reason.NOT_SIGNED_IN)

    private inline fun <T> appCall(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e.toAppException())
    }
}

private fun DocumentSnapshot.toSettings() = AppSettingsData(
    defaultLocationLevel = (get(Fs.DEFAULT_LEVEL) as? String)
        ?.let { level -> LocationLevel.entries.firstOrNull { it.name.equals(level, ignoreCase = true) } }
        ?: LocationLevel.PROVINCE,
    showOnline = get(Fs.SHOW_ONLINE) as? Boolean ?: true,
    notifyNewPhotos = get(Fs.NOTIFY_NEW_PHOTOS) as? Boolean ?: true,
    notifyReactions = get(Fs.NOTIFY_REACTIONS) as? Boolean ?: true,
    notifyMessages = get(Fs.NOTIFY_MESSAGES) as? Boolean ?: true,
    notifyFriendRequests = get(Fs.NOTIFY_FRIEND_REQUESTS) as? Boolean ?: true,
    homeProvinceCode = get(Fs.HOME_PROVINCE) as? String
)

internal fun AppSettingsData.changesFrom(before: AppSettingsData): Map<String, Any> = buildMap {
    if (defaultLocationLevel != before.defaultLocationLevel) put(Fs.DEFAULT_LEVEL, defaultLocationLevel.name)
    if (showOnline != before.showOnline) put(Fs.SHOW_ONLINE, showOnline)
    if (notifyNewPhotos != before.notifyNewPhotos) put(Fs.NOTIFY_NEW_PHOTOS, notifyNewPhotos)
    if (notifyReactions != before.notifyReactions) put(Fs.NOTIFY_REACTIONS, notifyReactions)
    if (notifyMessages != before.notifyMessages) put(Fs.NOTIFY_MESSAGES, notifyMessages)
    if (notifyFriendRequests != before.notifyFriendRequests) put(Fs.NOTIFY_FRIEND_REQUESTS, notifyFriendRequests)
}
