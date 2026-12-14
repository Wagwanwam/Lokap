package vn.nhom2.lokap.data.repository

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Xếp tuần tự các bước ghi cùng bài. Không giữ khoá lúc tải tệp để vẫn có thể sửa hoặc huỷ. */
internal class PostMutationLocks {
    private class Entry(val mutex: Mutex = Mutex(), var callers: Int = 0)
    private val entries = mutableMapOf<String, Entry>()

    suspend fun <T> run(postId: String, block: suspend () -> T): T {
        val entry = synchronized(entries) {
            entries.getOrPut(postId) { Entry() }.also { it.callers++ }
        }
        return try {
            entry.mutex.withLock { block() }
        } finally {
            synchronized(entries) {
                if (--entry.callers == 0) entries.remove(postId)
            }
        }
    }
}
