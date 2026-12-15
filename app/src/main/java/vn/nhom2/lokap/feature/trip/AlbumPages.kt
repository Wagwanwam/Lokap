package vn.nhom2.lokap.feature.trip

import vn.nhom2.lokap.domain.collab.TripAlbum
import vn.nhom2.lokap.domain.collab.TripPhoto
import vn.nhom2.lokap.domain.collab.TripStage

internal sealed class AlbumPage(val key: String) {
    data object Cover : AlbumPage("cover")
    data class Leg(val stage: TripStage, val photos: List<TripPhoto>, val part: Int) :
        AlbumPage("leg:${stage.id}:$part")
    data object AddLeg : AlbumPage("add")
}

internal fun TripAlbum.bookPages(): List<AlbumPage> = buildList {
    add(AlbumPage.Cover)
    val byStage = photos.groupBy { it.stage }
    for (stage in stages) {
        val items = byStage[stage.id].orEmpty()
        add(AlbumPage.Leg(stage, items.take(4), 0))
        items.drop(4).chunked(6).forEachIndexed { i, batch ->
            add(AlbumPage.Leg(stage, batch, i + 1))
        }
    }
    if (me.canEdit && !info.locked) add(AlbumPage.AddLeg)
}

// Lưu khoá trang thay vì số thứ tự để chèn thêm ảnh ở chặng trước không đổi chặng hiện tại.
internal fun List<AlbumPage>.positionOf(saved: String): Int {
    val index = indexOfFirst { it.key == saved }
    if (index >= 0) return index
    val stage = saved.substringBeforeLast(':')
    return indexOfLast { it is AlbumPage.Leg && it.key.substringBeforeLast(':') == stage }.coerceAtLeast(0)
}

internal fun coverIndex(id: String): Int = Math.floorMod(id.hashCode(), 4)

