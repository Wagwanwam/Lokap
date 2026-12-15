package vn.nhom2.lokap.data.repository

import vn.nhom2.lokap.domain.twinshot.TwinPairCloser
import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import vn.nhom2.lokap.data.local.ReportedPostStore
import vn.nhom2.lokap.data.city.FirestoreCityRepository
import vn.nhom2.lokap.data.remote.RelayClient
import com.google.firebase.firestore.Query
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import javax.inject.Singleton
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import vn.nhom2.lokap.core.image.ImageProcessor
import vn.nhom2.lokap.data.local.LocalCache
import vn.nhom2.lokap.data.local.SessionPrefs
import vn.nhom2.lokap.data.remote.CloudinaryUploader
import vn.nhom2.lokap.data.remote.Fs
import vn.nhom2.lokap.data.remote.toAuthException
import vn.nhom2.lokap.domain.collab.TripAccount
import vn.nhom2.lokap.data.remote.toUser
import vn.nhom2.lokap.di.ApplicationScope
import vn.nhom2.lokap.core.notifications.registration.PushRegistrationManager
import vn.nhom2.lokap.domain.model.LocationLevel
import vn.nhom2.lokap.domain.model.ProfileNote
import vn.nhom2.lokap.domain.model.User
import vn.nhom2.lokap.domain.repository.AppException
import vn.nhom2.lokap.domain.repository.AuthRepository
import vn.nhom2.lokap.domain.repository.AuthSession
import vn.nhom2.lokap.domain.repository.AuthStoreException
import vn.nhom2.lokap.domain.repository.ReauthMethod
import vn.nhom2.lokap.domain.repository.ProfileDraft
import vn.nhom2.lokap.domain.repository.RegisterResult

/**
 * Đăng nhập/đăng ký bằng Firebase Authentication (email + mật khẩu, xác nhận email bằng link; hoặc Google),
 * hồ sơ ở Firestore `users/{uid}` + `usernames/{username}`. Firebase tự lưu phiên nên mở lại app vẫn còn đăng nhập.
 * Email chưa xác nhận thì coi như chưa đăng nhập (Security Rules cũng chặn ghi khi email_verified = false).
 */
@Singleton
class FirebaseAuthRepository @Inject constructor(
    private val firebaseAuthLazy: dagger.Lazy<FirebaseAuth>,
    private val dbLazy: dagger.Lazy<FirebaseFirestore>,
    private val prefs: SessionPrefs,
    private val localCache: LocalCache,
    private val cloudinary: CloudinaryUploader,
    private val credentialManager: CredentialManager,
    private val pushRegistration: PushRegistrationManager,
    @ApplicationScope private val appScope: CoroutineScope,
    @ApplicationContext private val appContext: Context,
    private val imageProcessor: ImageProcessor,
    private val relay: RelayClient,
    private val reportedPosts: ReportedPostStore,
    private val trips: dagger.Lazy<TripAccount>,
    // Đợt 5: đóng liên kết TwinShot + dọn dữ liệu TwinShot khi xoá tài khoản
    private val twin: dagger.Lazy<TwinPairCloser> = dagger.Lazy { TwinPairCloser.None }
) : AuthRepository {

    private val firebaseAuth: FirebaseAuth get() = firebaseAuthLazy.get()
    private val db: FirebaseFirestore get() = dbLazy.get()

    private val _session = MutableStateFlow<AuthSession>(AuthSession.Loading)
    override val session: StateFlow<AuthSession> = _session.asStateFlow()

    private val _currentUser = MutableStateFlow<User?>(null)
    override val currentUser: StateFlow<User?> = _currentUser.asStateFlow()

    private val _onboardingDone = MutableStateFlow(prefs.onboardingDone)
    override val onboardingDone: StateFlow<Boolean> = _onboardingDone.asStateFlow()

    /** Listener của Firebase và login() cùng tải hồ sơ: khoá để không chạy chồng nhau. */
    private val sessionLock = Mutex()
    private val deleteLock = Mutex()

    init {
        firebaseAuth.addAuthStateListener { fa ->
            val user = fa.currentUser
            appScope.launch { sessionLock.withLock { onAuthState(user) } }
        }
    }

    private suspend fun onAuthState(user: FirebaseUser?) {
        when {
            user == null || !user.isEmailVerified -> {
                if (_session.value !is AuthSession.SignedOut) setSignedOut()
            }
            else -> {
                val current = _session.value
                val known = (current is AuthSession.SignedIn && current.user.id == user.uid) ||
                    (current is AuthSession.NeedsProfile && current.userId == user.uid)
                if (!known) resolveProfile(user.uid, user.email)
            }
        }
    }

    override fun markOnboardingDone() {
        prefs.onboardingDone = true
        _onboardingDone.value = true
    }

    override suspend fun login(email: String, password: String): Result<User> = authCall {
        val user = firebaseAuth.signInWithEmailAndPassword(email.trim(), password).await().user
            ?: throw AuthStoreException.Unknown("Không đăng nhập được")
        // Chưa bấm link xác nhận: vẫn giữ đăng nhập để màn Xác nhận email gửi lại link được
        if (!user.isEmailVerified) throw AuthStoreException.EmailNotConfirmed(email.trim())
        loadSignedInUser(user)
    }

    override suspend fun loginWithGoogle(idToken: String): Result<User> = authCall {
        // Không gửi nonce nên tham số accessToken để null; Firebase tự kiểm tra chữ ký và hạn của ID token
        val credential = GoogleAuthProvider.getCredential(idToken, null)
        val user = try {
            firebaseAuth.signInWithCredential(credential).await().user
        } catch (e: FirebaseAuthInvalidCredentialsException) {
            // Không phải sai mật khẩu: token hết hạn, hoặc cấp cho Web client ID của project khác
            Log.w(TAG, "Firebase từ chối ID token Google", e)
            throw AuthStoreException.Unknown("Google từ chối phiên đăng nhập. Thử lại sau.")
        } ?: throw AuthStoreException.Unknown("Không đăng nhập được bằng Google")
        // Email Google đã được Google xác nhận nên isEmailVerified = true, không qua màn Xác nhận email
        loadSignedInUser(user)
    }

    /** Đã đăng nhập Firebase: có hồ sơ → SignedIn, chưa có → NeedsProfile (User trả về có username rỗng). */
    private suspend fun loadSignedInUser(user: FirebaseUser): User = sessionLock.withLock {
        val profile = fetchProfile(user.uid)
        if (profile != null) {
            profile.also(::setSignedIn)
        } else {
            _currentUser.value = null
            _session.value = AuthSession.NeedsProfile(user.uid, user.email)
            User(id = user.uid, username = "", displayName = "", avatarUrl = null)
        }
    }

    override suspend fun register(email: String, password: String): Result<RegisterResult> = authCall {
        val user = firebaseAuth.createUserWithEmailAndPassword(email.trim(), password).await().user
            ?: throw AuthStoreException.Unknown("Không đăng ký được")
        // Gửi link lỗi (vd quá nhiều lần) thì màn Xác nhận email có nút gửi lại
        runCatching { user.sendEmailVerification().await() }
        RegisterResult.NeedsEmailVerification(email.trim())
    }

    override suspend fun confirmEmailVerified(): Result<Unit> = authCall {
        val user = firebaseAuth.currentUser
            ?: throw AppException("Phiên đăng ký đã hết, hãy đăng nhập lại", AppException.Reason.NOT_SIGNED_IN)
        user.reload().await()
        val fresh = firebaseAuth.currentUser ?: user
        if (!fresh.isEmailVerified) throw AuthStoreException.EmailNotConfirmed(fresh.email.orEmpty())
        // Làm mới token để Security Rules thấy email_verified = true
        fresh.getIdToken(true).await()
        sessionLock.withLock { resolveProfile(fresh.uid, fresh.email) }
    }

    override suspend fun resendVerificationEmail(email: String): Result<Unit> = authCall {
        val user = firebaseAuth.currentUser
            ?: throw AppException("Phiên đăng ký đã hết, hãy đăng nhập lại", AppException.Reason.NOT_SIGNED_IN)
        user.sendEmailVerification().await()
    }

    // Project Firebase mới bật "Email enumeration protection" nên app không hỏi được email đã có ai dùng chưa
    override suspend fun isEmailAvailable(email: String): Result<Boolean> =
        Result.failure(AuthStoreException.Unsupported("Firebase không cho kiểm tra trước email"))

    override suspend fun isUsernameAvailable(username: String): Result<Boolean> = authCall {
        val snap = db.collection(Fs.USERNAMES).document(username.trim().lowercase()).get().await()
        !snap.exists() || snap.getString(Fs.UID) == firebaseAuth.currentUser?.uid
    }

    override suspend fun completeProfile(draft: ProfileDraft): Result<User> = authCall {
        val uid = requireUid()
        // Chưa biết server đã có hồ sơ chưa (mất mạng): tạo hồ sơ lúc này có thể ghi đè hồ sơ thật
        if (_session.value is AuthSession.ProfileUnavailable) throw AuthStoreException.NetworkError()
        val username = draft.username.trim().lowercase()
        val displayName = draft.displayName.trim()
        val avatarUrl = uploadAvatarIfLocal(draft.avatarUrl, uid)
        val userRef = db.collection(Fs.USERS).document(uid)
        val usernameRef = db.collection(Fs.USERNAMES).document(username)
        db.runTransaction { tx ->
            val taken = tx.get(usernameRef)
            if (taken.exists() && taken.getString(Fs.UID) != uid) return@runTransaction false
            val existing = tx.get(userRef)
            val publicProfile = mutableMapOf<String, Any?>(
                Fs.USERNAME to username,
                Fs.DISPLAY_NAME to displayName,
                Fs.SEARCH_NAME to Fs.searchKey(displayName),
                Fs.AVATAR_URL to avatarUrl,
                Fs.BIO to draft.bio.trim()
            )
            if (!existing.exists()) {
                publicProfile[Fs.FRIEND_COUNT] = 0
                publicProfile[Fs.CREATED_AT] = FieldValue.serverTimestamp()
            } else {
                existing.getString(Fs.USERNAME)?.takeIf { it != username }?.let { old ->
                    tx.delete(db.collection(Fs.USERNAMES).document(old))
                }
            }
            tx.set(usernameRef, mapOf(Fs.UID to uid))
            tx.set(userRef, publicProfile, SetOptions.merge())
            val privateProfile = mutableMapOf<String, Any?>(Fs.EMAIL to firebaseAuth.currentUser?.email)
            if (draft.turnedThirteen) privateProfile[Fs.TURNED_THIRTEEN] = true
            if (!existing.exists()) {
                privateProfile[Fs.BIRTH_YEAR] = draft.birthYear
                privateProfile[Fs.HOME_PROVINCE] = draft.homeProvinceCode
                privateProfile[Fs.DEFAULT_LEVEL] = LocationLevel.PROVINCE.name
            } else {
                // Hồ sơ đã có: giữ mức vị trí mặc định, chỉ ghi ô người dùng vừa điền
                draft.birthYear?.let { privateProfile[Fs.BIRTH_YEAR] = it }
                draft.homeProvinceCode?.let { privateProfile[Fs.HOME_PROVINCE] = it }
            }
            tx.set(userRef.collection(Fs.PRIVATE).document(Fs.PROFILE), privateProfile, SetOptions.merge())
            true
        }.await().let { ok -> if (!ok) throw AuthStoreException.UsernameAlreadyTaken() }

        User(id = uid, username = username, displayName = displayName, avatarUrl = avatarUrl, bio = draft.bio.trim())
            .also(::setSignedIn)
    }

    override suspend fun updateProfile(
        displayName: String,
        username: String,
        bio: String,
        avatarUrl: String?,
        updateAvatar: Boolean
    ): Result<User> = authCall {
        val uid = requireUid()
        val newUsername = username.trim().removePrefix("@").lowercase()
        val uploadedAvatarUrl = if (updateAvatar) uploadAvatarIfLocal(avatarUrl, uid) else null
        val userRef = db.collection(Fs.USERS).document(uid)
        val newUsernameRef = db.collection(Fs.USERNAMES).document(newUsername)
        val ok = db.runTransaction { tx ->
            val current = tx.get(userRef)
            val oldUsername = current.getString(Fs.USERNAME)
            if (oldUsername != newUsername) {
                val taken = tx.get(newUsernameRef)
                if (taken.exists() && taken.getString(Fs.UID) != uid) return@runTransaction false
                oldUsername?.let { tx.delete(db.collection(Fs.USERNAMES).document(it)) }
                tx.set(newUsernameRef, mapOf(Fs.UID to uid))
            }
            val updates = mutableMapOf<String, Any?>(
                Fs.USERNAME to newUsername,
                Fs.DISPLAY_NAME to displayName.trim(),
                Fs.SEARCH_NAME to Fs.searchKey(displayName),
                Fs.BIO to bio.trim()
            )
            if (updateAvatar) {
                updates[Fs.AVATAR_URL] = uploadedAvatarUrl
            }
            tx.update(userRef, updates)
            true
        }.await()
        if (!ok) throw AuthStoreException.UsernameAlreadyTaken()
        val base = _currentUser.value ?: User(uid, newUsername, displayName.trim(), null)
        val updated = base.copy(
            username = newUsername,
            displayName = displayName.trim(),
            bio = bio.trim(),
            avatarUrl = if (updateAvatar) uploadedAvatarUrl else base.avatarUrl
        )
        updated.also(::setSignedIn)
    }

    override suspend fun updateCover(coverUrl: String?): Result<User> = authCall {
        val uid = requireUid()
        val uploadedUrl = uploadAvatarIfLocal(coverUrl, uid)
        db.collection(Fs.USERS).document(uid).update(Fs.COVER_URL, uploadedUrl).await()
        val base = _currentUser.value ?: fetchProfile(uid) ?: throw AuthStoreException.Unknown("Chưa có hồ sơ")
        val updated = base.copy(coverUrl = uploadedUrl)
        updated.also(::setSignedIn)
    }

    override suspend fun updateNote(note: ProfileNote?): Result<User> = authCall {
        val uid = requireUid()
        val userRef = db.collection(Fs.USERS).document(uid)
        val cleanNote = note?.let {
            val text = it.text.trim().take(ProfileNote.MAX_TEXT_LENGTH)
            val title = it.trackTitle?.trim()?.take(ProfileNote.MAX_TRACK_LENGTH)?.takeIf { s -> s.isNotEmpty() }
            val artist = it.trackArtist?.trim()?.take(ProfileNote.MAX_TRACK_LENGTH)?.takeIf { s -> s.isNotEmpty() }
            val app = it.musicApp?.trim()?.take(40)?.takeIf { s -> s.isNotEmpty() }
            if (text.isEmpty() && title == null) null
            else ProfileNote(
                text = text,
                trackTitle = title,
                trackArtist = artist,
                musicApp = app,
                updatedAtMillis = System.currentTimeMillis()
            )
        }
        val payload: Any? = cleanNote?.let {
            mapOf(
                Fs.NOTE_TEXT to it.text,
                Fs.NOTE_TRACK_TITLE to it.trackTitle,
                Fs.NOTE_TRACK_ARTIST to it.trackArtist,
                Fs.NOTE_MUSIC_APP to it.musicApp,
                Fs.NOTE_UPDATED_AT to FieldValue.serverTimestamp()
            )
        }
        userRef.update(Fs.NOTE, payload).await()
        val base = _currentUser.value ?: fetchProfile(uid) ?: throw AuthStoreException.Unknown("Chưa có hồ sơ")
        val updated = base.copy(note = cleanNote)
        updated.also(::setSignedIn)
    }

    override suspend fun changePassword(currentPassword: String, newPassword: String): Result<Unit> = authCall {
        if (currentPassword.isBlank()) {
            throw AuthStoreException.Unknown("Vui lòng nhập mật khẩu hiện tại")
        }
        val user = firebaseAuth.currentUser ?: throw AuthStoreException.RecentLoginRequired()
        if (user.providerData.none { it.providerId == EmailAuthProvider.PROVIDER_ID }) {
            throw AuthStoreException.Unsupported("Tài khoản này không dùng mật khẩu. Hãy quản lý đăng nhập qua nhà cung cấp của bạn.")
        }
        val email = user.email?.takeIf { it.isNotBlank() } ?: throw AuthStoreException.RecentLoginRequired()
        // Luôn kiểm tra mật khẩu đã nhập, kể cả khi phiên Firebase vẫn được xem là vừa đăng nhập.
        user.reauthenticate(EmailAuthProvider.getCredential(email, currentPassword)).await()
        user.updatePassword(newPassword).await()
        Unit
    }

    override suspend fun resetPassword(email: String): Result<Unit> = authCall {
        firebaseAuth.sendPasswordResetEmail(email.trim()).await()
        Unit
    }

    override suspend fun retryProfile(): Result<Unit> = authCall {
        val user = firebaseAuth.currentUser
        sessionLock.withLock {
            when {
                user != null && user.isEmailVerified -> resolveProfile(user.uid, user.email)
                // Phiên đã mất (hết hạn, bị thu hồi): về trạng thái chưa đăng nhập
                _session.value !is AuthSession.SignedOut -> setSignedOut()
                else -> Unit
            }
        }
        // Vẫn chưa tải được hồ sơ: báo lỗi mạng để màn hình giữ nút Thử lại
        if (_session.value is AuthSession.ProfileUnavailable) throw AuthStoreException.NetworkError()
        Unit
    }

    override suspend fun logout() {
        pushRegistration.unregisterCurrentUser()
        runCatching { firebaseAuth.signOut() }
        clearGoogleCredentialState()
        sessionLock.withLock { setSignedOut() }
    }

    override fun reauthMethod(): ReauthMethod {
        val providers = firebaseAuth.currentUser?.providerData.orEmpty().map { it.providerId }
        return if (EmailAuthProvider.PROVIDER_ID !in providers && GoogleAuthProvider.PROVIDER_ID in providers) {
            ReauthMethod.GOOGLE
        } else {
            ReauthMethod.PASSWORD
        }
    }

    override suspend fun reauthenticate(password: String): Result<Unit> = authCall {
        if (password.isBlank()) throw AuthStoreException.ReauthFailed("Nhập mật khẩu để xác nhận")
        val user = firebaseAuth.currentUser ?: throw AuthStoreException.RecentLoginRequired()
        val email = user.email?.takeIf { it.isNotBlank() } ?: throw AuthStoreException.RecentLoginRequired()
        try {
            user.reauthenticate(EmailAuthProvider.getCredential(email, password)).await()
        } catch (e: FirebaseAuthInvalidCredentialsException) {
            throw AuthStoreException.ReauthFailed("Mật khẩu không đúng")
        }
        Unit
    }

    override suspend fun reauthenticateWithGoogle(idToken: String): Result<Unit> = authCall {
        val user = firebaseAuth.currentUser ?: throw AuthStoreException.RecentLoginRequired()
        try {
            user.reauthenticate(GoogleAuthProvider.getCredential(idToken, null)).await()
        } catch (e: FirebaseAuthInvalidUserException) {
            // ERROR_USER_MISMATCH: chọn một tài khoản Google khác tài khoản Lokap đang đăng nhập
            throw AuthStoreException.ReauthFailed("Hãy chọn đúng tài khoản Google đang đăng nhập Lokap")
        } catch (e: FirebaseAuthInvalidCredentialsException) {
            throw AuthStoreException.ReauthFailed("Google từ chối xác nhận. Thử lại.")
        }
        Unit
    }

    @Volatile
    override var deletionWarning: String? = null
        private set

    override suspend fun deleteAccount(): Result<Unit> = authCall {
        val user = firebaseAuth.currentUser ?: throw AuthStoreException.RecentLoginRequired()
        deleteLock.withLock {
            if (requireUid() != user.uid) throw AuthStoreException.RecentLoginRequired()
            deleteAccount(user)
        }
    }

    private suspend fun deleteAccount(user: FirebaseUser) {
        // Firebase chỉ cho xoá tài khoản vừa đăng nhập gần đây: kiểm tra TRƯỚC khi xoá dữ liệu.
        // auth_time trong ID token đổi theo cả lần xác thực lại (metadata chỉ đổi khi đăng nhập).
        val authTimeMs = runCatching { user.getIdToken(false).await().authTimestamp * 1000 }.getOrDefault(0L)
        val lastSignIn = maxOf(authTimeMs, user.metadata?.lastSignInTimestamp ?: 0L)
        if (System.currentTimeMillis() - lastSignIn > RECENT_LOGIN.inWholeMilliseconds) {
            throw AuthStoreException.RecentLoginRequired()
        }
        requireNoOwnedTrips(trips.get(), user.uid)
        pushRegistration.unregisterCurrentUser()
        deletionWarning = null
        var deletedByServer = false
        try {
            // Relay xoá hết (kể cả ảnh Cloudinary, cảm xúc, thông báo đã gửi) bằng quyền quản trị; không được
            // thì app tự xoá phần rules cho phép, rồi tự xoá tài khoản đăng nhập.
            deletedByServer = deleteOnServer(user)
            if (!deletedByServer) {
                // Rules không cho app dọn biên nhận và tư cách thành viên: để relay làm, không xoá dở.
                requireNoTripData(trips.get(), user.uid)
                deletionWarning = "Đã xóa tài khoản. Máy chủ chưa xác nhận xóa tệp ảnh và cảm xúc cũ. Hãy liên hệ nhóm Lokap để kiểm tra."
                deleteFirestoreData(user.uid)
                if (requireUid() != user.uid) throw AuthStoreException.RecentLoginRequired()
                user.delete().await()
            }
        } finally {
            // Failed account deletion leaves the session active; restore its push subscription.
            if (!deletedByServer && firebaseAuth.currentUser?.uid == user.uid) pushRegistration.registerForUser(user.uid)
        }
        // Relay đã xoá tài khoản đăng nhập trên server: bỏ phiên còn lại trên máy
        if (deletedByServer) firebaseAuth.signOut()
        reportedPosts.clear(user.uid)
        try {
            trips.get().forget(user.uid)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Chưa dọn hết nháp Chuyến đi trên máy", e)
        }
        twin.get().forget(user.uid)
        clearGoogleCredentialState()
        sessionLock.withLock { setSignedOut() }
        // Tài khoản đã xoá cùng mọi bài: không giữ hàng chờ xoá của tài khoản này trên máy
        localCache.forgetPendingDeletes(user.uid)
    }

    /**
     * true = relay đã xoá xong cả dữ liệu lẫn tài khoản. false = relay chưa cấu hình, là bản cũ, mất mạng hay
     * xoá dở (503: gọi lại sẽ làm tiếp) → app tự xoá; phần relay đã xoá dở thì app xoá tiếp, không hỏng gì.
     */
    private suspend fun deleteOnServer(user: FirebaseUser): Boolean {
        if (!relay.isEnabled) return false
        val response = try {
            relay.post("/api/delete-account", refreshToken = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Mất kết nối khi đang chờ: relay có thể đã xoá xong. Tài khoản không còn thì coi như đã xoá.
            Log.w(TAG, "Relay xoá tài khoản không phản hồi, chuyển sang xoá trên máy", e)
            return accountGone(user).also { gone ->
                if (gone) deletionWarning = IMAGE_WARNING
            }
        }
        val ok = (response.body["ok"] as? JsonPrimitive)?.booleanOrNull == true
        val deleted = deletedByRelay(response.code, ok, response.error)
        if (!deleted) Log.w(TAG, "Relay xoá tài khoản trả ${response.code}, chuyển sang xoá trên máy")
        else if ((response.body["cloudinary"] as? JsonPrimitive)?.content != "deleted" ||
            ((response.body["imagesSkipped"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0) > 0
        ) deletionWarning = IMAGE_WARNING
        return deleted
    }

    private suspend fun accountGone(user: FirebaseUser): Boolean = try {
        user.reload().await()
        false
    } catch (e: FirebaseAuthInvalidUserException) {
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    // ------------------------------------------------------------------

    /**
     * Báo Credential Manager quên phiên Google của app, lần sau bấm "Tiếp tục với Google" sẽ hỏi chọn tài khoản lại.
     * Tài khoản email cũng gọi được (không có gì để xoá). Máy không có Google Play services thì ném lỗi → bỏ qua.
     */
    private suspend fun clearGoogleCredentialState() {
        try {
            credentialManager.clearCredentialState(ClearCredentialStateRequest())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Không xoá được phiên Google trong Credential Manager", e)
        }
    }

    /** Dọn từng phần từ máy chủ. Khi thử lại, chỉ còn các bài và quan hệ chưa được dọn xong. */
    private suspend fun deleteFirestoreData(uid: String) {
        val posts = db.collection(Fs.POSTS).whereEqualTo(Fs.AUTHOR_ID, uid)
        while (true) {
            val page = posts.limit(40).get(Source.SERVER).await().documents
            if (page.isEmpty()) break
            // Giới hạn số thao tác đồng thời. Mỗi bài có lô riêng cho các quyền tra cứu bài cha.
            page.chunked(4).forEach { group ->
                coroutineScope {
                    group.map { post -> async { db.deletePostTree(post.reference) } }.awaitAll()
                }
            }
        }
        val relationships = db.collection(Fs.FRIENDSHIPS).whereArrayContains(Fs.PAIR_USERS, uid)
            .get(Source.SERVER).await().documents
        // Thành phố: lời nhờ "Chụp tiếp" chỉ tìm được khi còn là bạn, nên dọn trước khi xoá quan hệ.
        val friends = relationships.filter { it.getString(Fs.STATUS) == Fs.ACCEPTED }
            .mapNotNull { pair -> (pair.get(Fs.PAIR_USERS) as? List<*>)?.filterIsInstance<String>()?.firstOrNull { it != uid } }
        FirestoreCityRepository.deleteAccountData(db, uid, friends)
        relationships.forEach { relationship ->
            val members = relationship.get(Fs.PAIR_USERS) as List<*>
            val other = members.filterIsInstance<String>().single { it != uid }
            removeFriendship(db, uid, other)
            twin.get().end(other)
        }
        twin.get().purgeOwnData(uid)
        db.collection(Fs.BLOCKS).whereEqualTo(Fs.BLOCKER, uid).get(Source.SERVER).await()
            .documents.forEach { block -> db.removeBlock(uid, requireNotNull(block.getString(Fs.BLOCKED))) }
        // Bình luận và lượt đăng lại trên bài của người khác (bài của mình đã xoá cả cây ở trên)
        db.deleteMatching(db.collectionGroup("comments").whereEqualTo(Fs.AUTHOR_ID, uid))
        db.deleteMatching(
            db.collectionGroup(Fs.REPOSTS).whereEqualTo(Fs.UID, uid).orderBy(Fs.CREATED_AT, Query.Direction.DESCENDING)
        )
        deleteSentMessages(uid)
        val userRef = db.collection(Fs.USERS).document(uid)
        db.deleteMatching(userRef.collection("devices"))
        db.deleteMatching(userRef.collection("chatPreferences"))
        db.deleteMatching(userRef.collection("notifications"))

        // Khoá username và hồ sơ phải biến mất cùng nhau, kể cả khi vừa đổi tên trên máy khác.
        db.runTransaction { tx ->
            val user = tx.get(userRef)
            // Nếu lần trước đã dọn hồ sơ nhưng đứt mạng trước khi xoá Auth,
            // không ghi đè bia mộ bất biến khi thử lại.
            if (!user.exists()) return@runTransaction Unit
            user.getString(Fs.USERNAME)?.let { name -> tx.delete(db.collection(Fs.USERNAMES).document(name)) }
            tx.delete(db.collection("friendChanges").document(uid))
            tx.delete(userRef.collection(Fs.PRIVATE).document(Fs.PROFILE))
            // Bộ đếm hạn mức địa danh: rules chỉ cho xoá cùng lệnh xoá hồ sơ
            tx.delete(userRef.collection("quota").document("landmarks"))
            // Hạn mức gửi tư liệu Thành phố: cũng chỉ xoá được cùng lệnh xoá hồ sơ
            tx.delete(db.collection("cityQuota").document(uid))
            tx.delete(userRef)
            // Bia mộ (rules bắt buộc kèm lệnh xoá hồ sơ): không ai tạo lại hồ sơ cho uid này để đưa số bạn về 0
            tx.set(db.collection("deletedAccounts").document(uid), mapOf("deletedAt" to FieldValue.serverTimestamp()))
            Unit
        }.await()

        // Chỉ khi đã xóa hồ sơ, Rules mới cho dọn các thông báo của mình ở hộp thư khác.
        // Cụm máy chủ cũ chưa có quyền hoặc index này vẫn phải hoàn tất xóa Auth.
        try {
            db.deleteMatching(db.collectionGroup("notifications").whereEqualTo("actorId", uid))
        } catch (e: FirebaseFirestoreException) {
            Log.w(TAG, "Chưa dọn hết thông báo đã gửi: ${e.code}")
            deletionWarning = "Đã xóa tài khoản. Tệp ảnh, cảm xúc và một số thông báo cũ có thể còn. Hãy liên hệ nhóm Lokap."
        }
    }

    /** Tin mình đã gửi, kèm thông báo "tin nhắn mới" của từng tin trong hộp thư người kia (rules: cùng lô). */
    private suspend fun deleteSentMessages(uid: String) {
        val conversations = db.collection("conversations").whereArrayContains("members", uid).get(Source.SERVER).await()
        conversations.documents.forEach { conversation ->
            val other = (conversation.get("members") as? List<*>)?.filterIsInstance<String>()?.firstOrNull { it != uid }
            val messages = conversation.reference.collection("messages")
            // Một lượt cho mỗi cuộc trò chuyện, kể cả ảnh cũ không còn bài gốc.
            db.detachPhotoReplies(messages.whereEqualTo("replyTo.authorId", uid))
            val sent = messages.whereEqualTo("senderId", uid)
            while (true) {
                val page = sent.limit(MESSAGE_PAGE).get(Source.SERVER).await().documents
                if (page.isEmpty()) break
                db.batch().apply {
                    page.forEach { message ->
                        delete(message.reference)
                        if (other != null) {
                            delete(db.collection(Fs.USERS).document(other).collection("notifications").document("message_" + message.id))
                        }
                    }
                }.commit().await()
                if (page.size < MESSAGE_PAGE) break
            }
        }
    }

    /**
     * Ảnh đại diện chọn từ máy: qua ImageProcessor (bỏ EXIF/GPS, cắt vuông, thu nhỏ) ra file tạm rồi mới
     * đưa lên Cloudinary, xoá file tạm ngay sau đó. Ảnh đã có URL (https) giữ nguyên.
     */
    private suspend fun uploadAvatarIfLocal(avatar: String?, uid: String): String? {
        if (avatar.isNullOrBlank() || avatar.startsWith("http")) return avatar
        val file = File(avatar.removePrefix("file://"))
        if (!file.exists()) return null
        // Tên lokap_*.jpg: lỡ còn sót thì LocalCache.clear() cũng dọn khi đăng xuất
        val cleaned = File(appContext.cacheDir, "lokap_avatar_${System.currentTimeMillis()}.jpg")
        try {
            try {
                withContext(Dispatchers.IO) { imageProcessor.prepareForUpload(file, cleaned) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw AppException("Không đọc được ảnh đại diện, chọn ảnh khác", cause = e)
            }
            return cloudinary.uploadAvatar(cleaned, uid).url
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { cleaned.delete() }
        }
    }

    /**
     * Hồ sơ trên server; null = server xác nhận CHƯA có. Bản cache báo "không có" thì chưa tin được
     * (vd mở app khi mất mạng) → báo lỗi mạng thay vì coi là chưa có hồ sơ.
     */
    private suspend fun fetchProfile(uid: String): User? {
        val snapshot = db.collection(Fs.USERS).document(uid).get().await()
        if (snapshot.exists()) return snapshot.toUser()
        if (snapshot.metadata.isFromCache) throw AuthStoreException.NetworkError()
        return null
    }

    /**
     * Có phiên rồi: tải hồ sơ để biết vào Camera hay Thiết lập hồ sơ. Gọi khi đang giữ [sessionLock].
     * Chỉ vào Thiết lập hồ sơ khi server xác nhận chưa có hồ sơ. Mất mạng mà máy chưa lưu hồ sơ
     * → ProfileUnavailable (màn Thử lại), không bắt điền lại hồ sơ đè lên hồ sơ thật.
     */
    private suspend fun resolveProfile(uid: String, email: String?) {
        val fetched: Result<User?> = try {
            Result.success(withTimeout(PROFILE_TIMEOUT_MS) { fetchProfile(uid) })
        } catch (e: TimeoutCancellationException) {
            Result.failure(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
        fetched.fold(
            onSuccess = { user ->
                if (user != null) {
                    setSignedIn(user)
                } else {
                    _currentUser.value = null
                    _session.value = AuthSession.NeedsProfile(uid, email)
                }
            },
            onFailure = {
                // Mất mạng lúc mở app: dùng hồ sơ đã lưu để vẫn vào được app
                val cached = prefs.cachedProfile(uid)
                if (cached != null) {
                    setSignedIn(cached)
                } else {
                    _currentUser.value = null
                    _session.value = AuthSession.ProfileUnavailable(uid, email)
                }
            }
        )
    }

    private fun setSignedIn(user: User) {
        prefs.saveProfile(user)
        _currentUser.value = user
        _session.value = AuthSession.SignedIn(user)
        pushRegistration.registerForUser(user.id)
    }

    private suspend fun setSignedOut() {
        // Covers Firebase-driven sign-outs and sessions revoked outside the Settings screen too.
        pushRegistration.unregisterCurrentUser()
        prefs.clearProfile()
        _currentUser.value = null
        _session.value = AuthSession.SignedOut
        localCache.clear()
    }

    private fun requireUid(): String =
        firebaseAuth.currentUser?.uid
            ?: throw AppException("Bạn cần đăng nhập lại", AppException.Reason.NOT_SIGNED_IN)

    private inline fun <T> authCall(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e.toAuthException())
    }

    private companion object {
        const val TAG = "FirebaseAuthRepository"
        const val IMAGE_WARNING = "Đã xóa tài khoản. Máy chủ chưa xác nhận xóa hết tệp ảnh. Hãy liên hệ nhóm Lokap để kiểm tra."
        const val PROFILE_TIMEOUT_MS = 8_000L
        val RECENT_LOGIN = 5.minutes
        /** 2 lệnh xoá mỗi tin (tin + thông báo), dưới giới hạn 500 thao tác của một lô */
        const val MESSAGE_PAGE = 200L
    }
}
