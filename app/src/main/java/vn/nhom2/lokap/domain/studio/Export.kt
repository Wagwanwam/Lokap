package vn.nhom2.lokap.domain.studio

import java.io.File
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import vn.nhom2.lokap.domain.model.UsagePurpose

/** [words] là các câu kể lúc xuất: tác giả sửa câu kể thì phải vẽ lại dù sách không thêm bản. */
data class ExportJob(val book: String, val version: Int, val purpose: UsagePurpose, val words: String = "") {
    /** Cùng sách, cùng bản, cùng mục đích thì cùng một mã, nên bấm hai lần vẫn một tệp. */
    val code get() = digest(book, version, purpose, words).take(32)
}

sealed interface Exported {
    data class Ready(val file: File) : Exported
    /** Rỗng là tệp đã bị xoá, phải xuất lại. */
    data class Blocked(val issues: List<Issue>) : Exported
}

/**
 * [check] phải hỏi lại máy chủ mỗi lần gọi. Quyền được kiểm trước khi vẽ, sau khi vẽ và lúc giao;
 * mất quyền ở bước nào thì xoá tệp ở bước đó.
 */
class BookExport(
    private val dir: File, private val check: suspend () -> List<Issue>, private val draw: suspend (File) -> Unit
) {
    private suspend fun blocked(): Exported.Blocked? =
        check().filter { it.blocks }.takeIf { it.isNotEmpty() }?.let { Exported.Blocked(it) }

    suspend fun run(job: ExportJob): Exported = lock.withLock {
        val done = File(dir, "${job.code}.pdf")
        blocked()?.let { done.delete(); return it }
        if (done.exists()) return Exported.Ready(done)
        dir.mkdirs()
        val part = File(dir, "${job.code}.part")
        try {
            draw(part)
            blocked()?.let { return it }
            check(part.renameTo(done)) { "Không lưu được tệp" }
            // Mỗi cuốn chỉ giữ bản xuất mới nhất.
            dir.listFiles().orEmpty().filter { it != done }.forEach { it.delete() }
            Exported.Ready(done)
        } finally {
            part.delete()
        }
    }

    suspend fun deliver(job: ExportJob, give: suspend (File) -> Unit): Exported = lock.withLock {
        val done = File(dir, "${job.code}.pdf")
        blocked()?.let { done.delete(); return it }
        if (!done.exists()) return Exported.Blocked(emptyList())
        give(done)
        Exported.Ready(done)
    }

    private companion object { val lock = Mutex() }
}
