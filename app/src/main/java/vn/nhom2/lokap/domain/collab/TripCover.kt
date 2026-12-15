package vn.nhom2.lokap.domain.collab

import vn.nhom2.lokap.domain.model.UsagePurpose
import vn.nhom2.lokap.domain.model.allows

/** Bìa đang dùng mà người xem được thấy. [photo] luôn đọc từ tài liệu ảnh, nên tác giả rút là mất ngay. */
data class TripCover(val version: Int, val photo: TripPhoto, val by: String)

/** Lựa chọn bìa trên máy này, dựa trên bản [base]. Chỉ bỏ khi máy chủ đã nhận hoặc người chọn tự bỏ. */
data class CoverDraft(val trip: String, val base: Int, val photo: String, val authorJoin: String, val author: String)

enum class CoverState { READY, SAVED, CONFLICT }

/** So với bản [version] trên máy chủ. [cover] là null khi bìa đó là ảnh người này không được xem. */
fun CoverDraft.against(version: Int, cover: TripCover?): CoverState = when {
    version == base -> CoverState.READY
    cover?.version == version && cover.photo.id == photo -> CoverState.SAVED
    else -> CoverState.CONFLICT
}

/** Không được xem bìa thì giống hệt chưa chọn bìa, để không lộ là có ảnh bị ẩn. */
fun TripAlbum.coverPhoto(): TripPhoto? = cover?.photo ?: photos.maxByOrNull { it.submittedAt }

/** Mã ảnh và số phiếu. [votes] là lần vào → mã ảnh. */
fun TripAlbum.tally(votes: Map<String, String>): Map<String, Int> {
    val present = members.filter { it.active }.mapTo(mutableSetOf()) { it.joinId }
    val visible = photos.mapTo(mutableSetOf()) { it.id }
    cover?.let { visible += it.photo.id }
    return votes.filter { it.key in present && it.value in visible }.values.groupingBy { it }.eachCount()
}

/** Phiếu bầu hay quyền xem không cho quyền in: phải có đồng ý của chủ ảnh cho đúng ảnh và đúng bản bìa. */
fun TripAlbum.printableCover(): TripPhoto? = cover?.takeIf {
    consent?.mediaId == it.photo.id && consent.allows(UsagePurpose.PRINT, it.version)
}?.photo

/** Trang của mẫu 03 "Hộ chiếu". */
sealed interface BookPage {
    data class Cover(val title: String, val start: String, val end: String, val photo: TripPhoto?) : BookPage
    data class Stage(val stage: TripStage, val large: TripPhoto?, val small: List<TripPhoto>) : BookPage
    data object Notes : BookPage
    data object End : BookPage
}

/** [print] = bản in dự kiến: bìa chưa được chủ ảnh đồng ý thì để trống. */
fun TripAlbum.passport(print: Boolean): List<BookPage> = buildList {
    add(BookPage.Cover(info.title, info.start, info.end, if (print) printableCover() else coverPhoto()))
    for (leg in stages) {
        val chosen = photos.filter { it.stage == leg.id }.take(4)
        add(BookPage.Stage(leg, chosen.firstOrNull(), chosen.drop(1)))
    }
    add(BookPage.Notes)
    add(BookPage.End)
}
