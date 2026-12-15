package vn.nhom2.lokap.feature.studio

import java.time.format.DateTimeFormatter
import vn.nhom2.lokap.domain.studio.Book
import vn.nhom2.lokap.domain.studio.Item
import vn.nhom2.lokap.domain.studio.ItemKind
import vn.nhom2.lokap.domain.studio.Page
import vn.nhom2.lokap.domain.studio.Permit
import vn.nhom2.lokap.domain.studio.PhotoRef
import vn.nhom2.lokap.domain.studio.Verdict
import vn.nhom2.lokap.domain.twinshot.TwinIds
import vn.nhom2.lokap.domain.twinshot.TwinStanding
import vn.nhom2.lokap.domain.twinshot.TwinStudio.JOIN_PREFIX
import vn.nhom2.lokap.domain.twinshot.TwinUse

private val DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy")

// Kể cả mã buổi hỏng cũng phải qua kiểm quyền (GONE), không được coi là ảnh riêng.
private fun String.session() = takeIf { it.startsWith(JOIN_PREFIX) }?.removePrefix(JOIN_PREFIX)?.substringBefore(':')
internal fun PhotoRef.twinSession() = join.session()

private fun Page.sessions() = buildSet {
    photos.values.mapNotNullTo(this) { it.photo.twinSession() }
    lines.values.mapNotNullTo(this) { it.word.session() }
}

/** Khay chỉ cần URL để xem. Những buổi có ảnh hoặc lời nhắn trên trang mới cần quyền để in. */
internal fun Book.twinPrinted() = pages.flatMapTo(mutableSetOf()) { it.sessions() }
internal fun Book.twinSessions() = twinPrinted() + tray.mapNotNull { it.twinSession() }

internal fun Book.twinWords(sessions: Set<String>) = pages.flatMap { it.lines.values }
    .filter { it.word.session() in sessions }.associate { it.word to it.text }

internal fun BookUi.withoutTwins(gone: Set<String>) = copy(
    material = material.copy(
        photos = material.photos.filterKeys { it.twinSession() !in gone },
        words = material.words.filterKeys { it.session() !in gone }
    ),
    source = source.copy(pairs = source.pairs.filterNot { it.mine.twinSession() in gone })
)

/** Chặn cả trường hợp có quyền nhưng máy chủ không trả URL của ảnh nằm trên trang. */
internal fun Book.twinVerdicts(standing: Map<String, TwinStanding>): List<Verdict> = pages.flatMapIndexed { i, page ->
    page.sessions().map { session ->
        val now = standing[session]
        val permit = when (now?.use) {
            TwinUse.OK -> if (page.photos.values.any {
                it.photo.twinSession() == session && now.urls[it.photo].isNullOrBlank()
            }) Permit.GONE else Permit.OK
            TwinUse.NEEDS_CONSENT -> Permit.REFUSED
            TwinUse.GONE, null -> Permit.GONE
        }
        Verdict(i, Item(ItemKind.PHOTO, session, JOIN_PREFIX + session), permit)
    }
}

/** Tên hiện ở màn kiểm tra: "Ảnh của buổi 15/12/2026 · …". */
internal fun twinNames(sessions: Set<String>): Map<String, String> = sessions.associate { session ->
    JOIN_PREFIX + session to (TwinIds.parseSessionId(session)?.second?.let { "buổi ${it.format(DAY)}" } ?: "buổi hẹn")
}
