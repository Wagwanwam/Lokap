package vn.nhom2.lokap.domain.model

fun PostLocation.toRegionAlbumTarget(): Pair<String, String>? = when (level) {
    LocationLevel.PLACE, LocationLevel.WARD -> when {
        !wardCode.isNullOrBlank() -> RegionLevel.WARD.name to wardCode
        !provinceCode.isNullOrBlank() -> RegionLevel.PROVINCE.name to provinceCode
        else -> null
    }
    LocationLevel.PROVINCE -> provinceCode?.takeIf { it.isNotBlank() }?.let { RegionLevel.PROVINCE.name to it }
    LocationLevel.COUNTRY -> null
}

/** Nhãn vị trí chỉ là nút khi mở được album (mức Việt Nam hoặc thiếu mã thì chỉ là chữ). */
val PostLocation.hasRegionAlbum: Boolean
    get() = toRegionAlbumTarget() != null
