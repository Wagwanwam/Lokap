package vn.nhom2.lokap.domain.studio

private fun sample(layout: Layout, tint: Int, vararg text: String, month: String = "") =
    Page("sample", layout, lines = text.withIndex().associate { (i, value) -> i to Line(value) }, month = month, tint = tint)

/** Trang tiêu biểu để chọn mẫu bằng mắt. Chữ là ví dụ, không đi vào sách của người dùng. */
fun Template.sample(): Page = when (this) {
    Template.LOVE -> sample(Layout.PAIR, 1, "Lần đầu gặp", "Trời mưa, mình quên ô.", "Tớ nhớ ly trà đào.")
    Template.YOUTH -> sample(Layout.CHAPTER, 2, "Năm nhất", "Đêm chạy đồ án ở thư viện.")
    Template.PASSPORT -> sample(Layout.STAGE, 0, "Huế", "Đại Nội", "12/2026", "Quay lại ăn bún bò.")
    Template.DAYS -> sample(Layout.MONTH, 3, "Tháng 12", month = "2026-12")
    Template.DISTANCE -> sample(Layout.TWIN, 1, "20:00", "14:00", "Cùng nấu mì", "Bên này mưa.", "Bên này nắng.")
    Template.PARALLEL -> sample(Layout.COMPARE, 2, "2016", "2026", "Vẫn góc phố này.")
}
