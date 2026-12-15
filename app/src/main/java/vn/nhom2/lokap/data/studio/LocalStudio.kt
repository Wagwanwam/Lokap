package vn.nhom2.lokap.data.studio

import android.content.Context
import android.net.Uri
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Base64
import java.util.UUID
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext
import vn.nhom2.lokap.core.image.ImageProcessor
import vn.nhom2.lokap.domain.studio.*

/** Sách riêng, ảnh riêng và nháp. Không gì ở đây rời khỏi máy, trừ PDF người dùng tự lưu. */
@Singleton
class LocalStudio @Inject constructor(
    @param:ApplicationContext private val context: Context, private val dao: StudioDao,
    private val processor: ImageProcessor, private val manager: Provider<WorkManager>
) : MyStudio {
    private fun home(uid: String): File {
        require(uid.isNotEmpty())
        return File(context.noBackupFilesDir,"studio/" + Base64.getUrlEncoder().withoutPadding().encodeToString(uid.toByteArray()))
    }
    private fun folder(uid: String, book: String): File {
        require(UUID.fromString(book).toString() == book)
        return File(home(uid),book)
    }
    private fun file(uid: String, book: String, id: String) = File(folder(uid,book),"$id.jpg")
    override fun exports(uid: String, book: String) = File(folder(uid,book),"pdf")

    override fun shelf(uid: String) = object : BookShelf {
        override fun books(): Flow<List<BookInfo>> =
            dao.books(uid).onStart { sweep(uid) }.map { rows -> rows.map { it.info() } }

        override suspend fun read(id: String, version: Int) =
            Book.parse(checkNotNull(dao.content(uid,id,version)) { "Không tìm thấy bản $version" })

        override suspend fun create(id: String, book: Book) =
            dao.create(BookRow(uid,id,book.title,book.template.code,1,System.currentTimeMillis()),book.json())

        override suspend fun save(id: String, base: Int, book: Book) =
            dao.advance(uid,id,base,book.title,book.template.code,book.json(),System.currentTimeMillis())
    }

    private fun BookRow.info() = BookInfo(id,title,Template.entries[template-1],version,Instant.ofEpochMilli(updatedAt),
        plan=anchor?.let { Plan(PhotoRef(it),anchorDay.orEmpty(),every?.let(Every::valueOf),start.orEmpty()) })

    /** App tắt giữa lúc tạo sách thì ảnh đã chép mà chưa có sách. Chờ một ngày để không đụng lần tạo đang chạy. */
    private suspend fun sweep(uid: String) = withContext(Dispatchers.IO) {
        for (book in dao.strays(uid)) {
            if (folder(uid,book).lastModified() < System.currentTimeMillis()-DAY) {
                dao.delete(uid,book)
                folder(uid,book).deleteRecursively()
            }
        }
    }

    override suspend fun draft(uid: String, book: String) =
        dao.draft(uid,book)?.let { BookDraft(it.book,it.base,Book.parse(it.content)) }
    override suspend fun keep(uid: String, draft: BookDraft) =
        dao.keep(BookDraftRow(uid,draft.book,draft.base,draft.content.json()))
    override suspend fun drop(uid: String, book: String) = dao.drop(uid,book)

    override fun photos(uid: String, book: String) =
        dao.photos(uid,book).map { rows -> rows.map { it.own() } }
    private fun PhotoRow.own() =
        OwnPhoto(Shot(PhotoRef(id),"",day,at=at),file(uid,book,id).absolutePath,Pixels(width,height))

    override suspend fun import(uid: String, book: String, path: String, day: LocalDate?) = withContext(Dispatchers.IO) {
        val input = File.createTempFile("lokap_studio_",".jpg",context.cacheDir)
        val id = UUID.randomUUID().toString()
        val target = file(uid,book,id)
        try {
            val source = if (path.startsWith("content:")) checkNotNull(context.contentResolver.openInputStream(Uri.parse(path)))
                else File(path).inputStream()
            source.use { from -> input.outputStream().use { from.copyTo(it) } }
            val taken = processor.capturedAt(input)?.let { Instant.ofEpochMilli(it) }
            val (width,height) = processor.prepareForPrint(input,target)
            val shown = day ?: taken?.atZone(ZoneId.systemDefault())?.toLocalDate()
            val row = PhotoRow(uid,id,book,shown?.toString(),taken?.epochSecond ?: day?.let { Instant.now().epochSecond },width,height)
            dao.insert(row)
            // Ảnh vừa chụp trong app không cần giữ ở bộ nhớ tạm nữa.
            if (path.startsWith(context.cacheDir.absolutePath)) File(path).delete()
            row.own()
        } catch (e: Exception) {
            target.delete()
            throw e
        } finally {
            input.delete()
        }
    }

    override suspend fun plan(uid: String, book: String, plan: Plan) {
        dao.plan(uid,book,plan.anchor.id,plan.anchorDay,plan.every?.name,plan.start)
        if (plan.every == null) StudioReminderWorker.cancel(manager.get(),uid,book)
        else StudioReminderWorker.schedule(manager.get(),uid,book,LocalDate.parse(plan.start),plan.every,replace=true)
    }

    override suspend fun delete(uid: String, book: String) = withContext(Dispatchers.IO) {
        StudioReminderWorker.cancel(manager.get(),uid,book)
        dao.delete(uid,book)
        folder(uid,book).deleteRecursively()
        Unit
    }

    override suspend fun forget(uid: String) = withContext(Dispatchers.IO) {
        manager.get().cancelAllWorkByTag(StudioReminderWorker.tag(uid))
        dao.wipe(uid)
        home(uid).deleteRecursively()
        Unit
    }

    private companion object { const val DAY = 24*60*60*1000L }
}
