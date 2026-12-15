package vn.nhom2.lokap.data.collab

import android.content.Context
import androidx.work.WorkManager
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Provider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import vn.nhom2.lokap.domain.collab.TripAccount
import vn.nhom2.lokap.domain.studio.MyStudio

/** Tách khỏi FirestoreTripRepository để FirebaseAuthRepository dùng được mà không tạo vòng phụ thuộc. */
class FirestoreTripAccount @Inject constructor(
    private val db: FirebaseFirestore, private val dao: TripDao,
    private val manager: Provider<WorkManager>, @param:ApplicationContext private val context: Context,
    private val studio: MyStudio
) : TripAccount {
    // Rules từ chối nghĩa là phiên này không dùng được Chuyến đi. Relay vẫn kiểm lại bằng quyền quản trị.
    override suspend fun owned(uid: String) = ifAllowed {
        db.collection("trips").whereEqualTo("ownerId",uid).get(Source.SERVER).await()
            .documents.map { it.info() }.filterNot { it.closed }
    }.orEmpty()

    override suspend fun joined(uid: String) = ifAllowed {
        !db.collection("tripUsers").document(uid).collection("trips").limit(1).get(Source.SERVER).await().isEmpty
    } ?: false

    override suspend fun forget(uid: String) = withContext(Dispatchers.IO) {
        manager.get().cancelAllWorkByTag("trip:$uid")
        dao.wipe(uid)
        draftDir(context,uid).deleteRecursively()
        studio.forget(uid)
    }
}
