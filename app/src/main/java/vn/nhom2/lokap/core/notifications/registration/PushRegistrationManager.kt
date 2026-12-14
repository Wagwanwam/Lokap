package vn.nhom2.lokap.core.notifications.registration

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessaging
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import vn.nhom2.lokap.BuildConfig
import vn.nhom2.lokap.core.notifications.PushNotifications

/** Registers an installation after a complete, verified login without delaying that login. */
@Singleton
class PushRegistrationManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val authLazy: Lazy<FirebaseAuth>,
    private val dbLazy: Lazy<FirebaseFirestore>,
    private val workManagerLazy: Lazy<WorkManager>
) {
    // Excluded from Android backup: another installation must never reuse this device identity.
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val stateLock = Any()
    private val syncLock = Mutex()

    fun registerForUser(uid: String) {
        if (BuildConfig.FIREBASE_EMULATOR_HOST.isNotBlank()) return
        val user = authLazy.get().currentUser
        if (user == null || user.uid != uid || !user.isEmailVerified) return
        val (binding, switchedAccount) = synchronized(stateLock) {
            val existing = activeBinding()
            if (existing?.uid == uid) {
                existing to false
            } else {
                val newBinding = Binding(uid, UUID.randomUUID().toString())
                preferences.edit()
                    .putString(KEY_USER_ID, newBinding.uid)
                    .putString(KEY_GENERATION, newBinding.generation)
                    .apply {
                        // A reused token must not remain associated with a previous account.
                        if (existing != null) putBoolean(KEY_RESET_TOKEN, true)
                    }
                    .commit()
                newBinding to (existing != null)
            }
        }
        if (switchedAccount) {
            attemptCleanup("Unable to clear the previous account's notifications") {
                PushNotifications.clearAll(context)
            }
        }
        try {
            FirebaseMessaging.getInstance().isAutoInitEnabled = true
            enqueue(binding)
        } catch (error: Exception) {
            // A push setup problem must never turn a successful login into an authentication error.
            Log.w(TAG, "Push setup will retry when the app resumes", error)
        }
    }

    /** Called on token rotation and when returning from Android notification settings. */
    fun refreshRegistration() {
        if (BuildConfig.FIREBASE_EMULATOR_HOST.isNotBlank()) return
        val binding = synchronized(stateLock) { activeBinding() } ?: return
        if (isCurrent(binding)) {
            try {
                FirebaseMessaging.getInstance().isAutoInitEnabled = true
                enqueue(binding)
            } catch (error: Exception) {
                Log.w(TAG, "Unable to schedule push registration", error)
            }
        }
    }

    /** Rejects delayed messages as soon as logout begins, before network cleanup completes. */
    fun canReceiveForUser(uid: String): Boolean {
        val binding = synchronized(stateLock) { activeBinding() } ?: return false
        return binding.uid == uid && isCurrent(binding)
    }

    suspend fun unregisterCurrentUser() {
        val binding = synchronized(stateLock) {
            val previous = activeBinding()
            preferences.edit()
                .remove(KEY_USER_ID)
                .remove(KEY_GENERATION)
                .apply { if (previous != null) putBoolean(KEY_RESET_TOKEN, true) }
                .commit()
            previous
        }
        attemptCleanup("Unable to clear signed-out notifications") {
            PushNotifications.clearAll(context)
        }
        if (binding == null || BuildConfig.FIREBASE_EMULATOR_HOST.isNotBlank()) return
        attemptCleanup("Unable to cancel push registration work; stale workers will be ignored") {
            workManagerLazy.get().cancelUniqueWork(WORK_NAME)
        }
        attemptCleanup("Unable to disable push auto-initialization") {
            FirebaseMessaging.getInstance().isAutoInitEnabled = false
        }

        // Losing connectivity must not trap the user on the logout screen. The persisted reset
        // flag retries token invalidation before the next account registers this installation.
        withTimeoutOrNull(SIGN_OUT_TIMEOUT_MS) {
            syncLock.withLock {
                try {
                    if (authLazy.get().currentUser?.uid == binding.uid) {
                        dbLazy.get().collection("users").document(binding.uid)
                            .collection("devices").document(installationId()).delete().await()
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Log.w(TAG, "Unable to remove push registration; local receipt is disabled", error)
                }
                // Do not invalidate a newer login's token if an account switch raced cleanup.
                if (synchronized(stateLock) { activeBinding() == null }) {
                    try {
                        FirebaseMessaging.getInstance().deleteToken().await()
                        synchronized(stateLock) {
                            if (activeBinding() == null) {
                                preferences.edit().putBoolean(KEY_RESET_TOKEN, false).commit()
                            }
                        }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        Log.w(TAG, "Push token invalidation will retry on next login", error)
                    }
                }
            }
        }
    }

    /** A stale worker completes without touching a different user's registration. */
    internal suspend fun syncRegistration(uid: String, generation: String) = syncLock.withLock {
        val binding = Binding(uid, generation)
        if (!isCurrent(binding) || BuildConfig.FIREBASE_EMULATOR_HOST.isNotBlank()) return@withLock

        val messaging = FirebaseMessaging.getInstance()
        if (preferences.getBoolean(KEY_RESET_TOKEN, false)) {
            messaging.deleteToken().await()
            if (!isCurrent(binding)) return@withLock
            synchronized(stateLock) {
                if (activeBinding() == binding) preferences.edit().putBoolean(KEY_RESET_TOKEN, false).commit()
            }
        }
        val token = messaging.token.await()
        if (!isCurrent(binding)) return@withLock
        val enabled = notificationPermissionGranted()
        dbLazy.get().collection("users").document(uid)
            .collection("devices").document(installationId())
            .set(
                mapOf(
                    "token" to token,
                    "platform" to "android",
                    "enabled" to enabled,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        // A Firestore write already queued offline cannot be cancelled by Task.await(). Even
        // if it finishes after logout, the receive guard and token rotation block old-account UI.
        if (!isCurrent(binding)) return@withLock
    }

    private fun enqueue(binding: Binding) {
        val request = OneTimeWorkRequestBuilder<PushRegistrationWorker>()
            .setInputData(workDataOf(KEY_USER_ID to binding.uid, KEY_GENERATION to binding.generation))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        workManagerLazy.get().enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
    }

    private fun isCurrent(binding: Binding): Boolean {
        val user = authLazy.get().currentUser
        return user?.uid == binding.uid && user.isEmailVerified &&
            synchronized(stateLock) { activeBinding() == binding }
    }

    private fun activeBinding(): Binding? {
        val uid = preferences.getString(KEY_USER_ID, null) ?: return null
        val generation = preferences.getString(KEY_GENERATION, null) ?: return null
        return Binding(uid, generation)
    }

    private fun installationId(): String = synchronized(stateLock) {
        preferences.getString(KEY_INSTALLATION_ID, null) ?: UUID.randomUUID().toString().also {
            preferences.edit().putString(KEY_INSTALLATION_ID, it).commit()
        }
    }

    private fun notificationPermissionGranted(): Boolean =
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED) && NotificationManagerCompat.from(context).areNotificationsEnabled()

    /** Cleanup is optional for authentication; one failing platform API must not stop later steps. */
    private inline fun attemptCleanup(message: String, block: () -> Unit) {
        try {
            block()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w(TAG, message, error)
        }
    }

    private data class Binding(val uid: String, val generation: String)

    internal companion object {
        const val KEY_USER_ID = "user_id"
        const val KEY_GENERATION = "generation"
        const val WORK_NAME = "lokap_push_registration"
        private const val PREFERENCES_NAME = "lokap_push_registration"
        private const val KEY_INSTALLATION_ID = "installation_id"
        private const val KEY_RESET_TOKEN = "reset_token"
        private const val SIGN_OUT_TIMEOUT_MS = 4_000L
        private const val TAG = "PushRegistration"
    }
}
