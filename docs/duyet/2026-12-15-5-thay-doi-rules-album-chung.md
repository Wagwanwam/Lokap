# Duyệt 5 thay đổi rules Album chung trên production

Ngày 15/12/2026 · commit `a1050c7` (nhánh Thuan) · file `firebase/firestore.rules`

**Kết quả 16/12/2026 (Quang):** đồng ý mục 1, 3, 5. Mục 2 thay bằng lời mời có hạn do chủ chọn (24 giờ, 7 ngày,
hết chuyến, tối đa 30 ngày) và vẫn thu hồi được. Mục 4 thay bằng `openHistory` chọn lúc tạo album, mặc định tắt.
Phần dưới là bản gửi duyệt ban đầu. Luật đang dùng xem ở `docs/database.md`.

## Bối cảnh

- Lúc 20:44, rules của `main` ("Chuyen di (#12)" của Quang) được deploy đè lên rules Album chung, nên app nhánh Thuan không gửi được ảnh.
- Khoảng 22:00, mình deploy **bản gộp** của hai bên:
  - Giữ lại các phần mới của main: biên nhận ảnh, ảnh giữ lại sau khi rời nhóm, lời mời chỉ hiệu lực khi người mời còn là chủ album.
  - App nhánh Thuan cũng đã ghi biên nhận.
- Kết quả kiểm tra:
  - Test rules của Lokap: 176/176.
  - Samsung gửi ảnh được lúc 22:05.
- **Cần duyệt:** 5 chỗ dưới đây đổi hành vi so với bản của Quang, và đang áp lên cả tính năng chuyến đi của main. Bộ test rules của main đỏ 7 test, đều ở đúng 5 chỗ này.

Mỗi mục chọn một ô. Chọn "Không" thì mục đó phải sửa lại rules và app Album chung trước khi deploy lần sau.

---

## 1. Có mã QR là vào thẳng, không chờ chủ duyệt

| | |
|---|---|
| Bản của Quang (main) | Quét QR thì tạo yêu cầu `pending`; chủ album phải duyệt mới vào. Chỉ lời mời đích danh mới tự vào. |
| Đang chạy | Quét QR thì vào ngay với vai trò Người góp. Rules kiểm tra lời mời trong cùng lần ghi (hàm `enter`). |
| Lý do | Bớt một bước chờ cho nhóm bạn đi chơi chung (yêu cầu "vào thẳng" ngày 15/12). |
| Rủi ro | Ai có ảnh QR cũng vào được, kể cả khi ảnh QR bị chuyển tiếp cho người ngoài. Vẫn chặn người bị chặn, người đang ở trong nhóm và album đã đóng. |
| Ảnh hưởng app main | Màn duyệt yêu cầu của chủ album ít khi có yêu cầu mới (người dùng app Thuan vào thẳng). |
| Test main đỏ | C1 "đích danh đồng ý là vào, QR không tự duyệt, không tự chọn vai trò" |

☐ Đồng ý ☐ Không · Ghi chú: ……………………

## 2. Lời mời không hết hạn sau 24 giờ

| | |
|---|---|
| Bản của Quang (main) | Lời mời hết hiệu lực sau 24 giờ (`request.time < createdAt + 24h`). |
| Đang chạy | Không còn hạn 24 giờ. Lời mời vẫn mất hiệu lực khi bị thu hồi (`revoked`) hoặc khi người mời không còn là chủ album. |
| Lý do | Mã QR in hoặc gửi trước chuyến đi vẫn dùng được ("QR không hạn"). |
| Rủi ro | Mã QR cũ dùng được mãi. App Thuan đã bỏ nút thu hồi, nên muốn chặn thì phải dùng app main hoặc Firebase Console. |
| Ảnh hưởng app main | Nút "Tạo QR · 24 giờ" ghi sai: mã không còn hết hạn sau 24 giờ. |
| Test main đỏ | D01 "kiểm lại hạn 24h, thu hồi và chặn cả lúc duyệt" |

☐ Đồng ý ☐ Không · Ghi chú: ……………………

## 3. Bỏ vai trò Người xem (viewer)

| | |
|---|---|
| Bản của Quang (main) | Vai trò gồm Chủ biên, Người góp, Người xem. Người xem chỉ xem, không gửi ảnh. |
| Đang chạy | Chỉ còn `editor` và `contributor`. Thành viên cũ đang là viewer vẫn gửi được ảnh. |
| Lý do | Album chung: ai trong nhóm cũng góp ảnh, bớt một lựa chọn khó hiểu. |
| Rủi ro | **App main vẫn có lựa chọn "Người xem"**, nên chủ album chọn vai trò này để duyệt hoặc đổi vai trò sẽ bị báo lỗi "Không có quyền". |
| Ảnh hưởng app main | Cần bỏ "Người xem" khỏi danh sách vai trò trong `TripScreens.kt`, hoặc giữ lại vai trò này trong rules. |
| Test main đỏ | D01 "vai trò, chỉ chủ duyệt và chủ biên được tạo chặng" · D04 "không được ghi mới khi mất vai trò, mất hồ sơ, bị xoá hoặc sai phiên nhận" |

☐ Đồng ý ☐ Không · Ghi chú: ……………………

## 4. Người vào sau thấy cả ảnh gửi trước lúc vào

| | |
|---|---|
| Bản của Quang (main) | Chỉ thấy ảnh gửi sau lúc mình vào nhóm. Muốn xem ảnh cũ thì chủ album phải xin, và tác giả cấp từng ảnh (`historyRequests`, `grants`). Vào lại nhóm không mang theo quyền cũ. |
| Đang chạy | Thành viên đang ở trong nhóm thấy mọi ảnh còn hiệu lực và mọi chặng, kể cả ảnh gửi trước lúc vào. Ảnh của người bị chặn vẫn ẩn. |
| Lý do | Người đến sau vẫn xem được cả chuyến đi ("ảnh cũ" ngày 15/12). |
| Rủi ro | Người gửi ảnh không còn quyết định ai vào sau được xem ảnh của mình. Luồng xin và cấp ảnh cũ của main không còn tác dụng. |
| Ảnh hưởng app main | Màn xin và cấp ảnh cũ vẫn chạy nhưng thừa, vì ai vào sau cũng đã thấy. |
| Test main đỏ | D02 "ảnh cũ chỉ tác giả cấp đích danh…" · D02 "chủ xin ảnh cũ theo chặng…" · D02 "rời rồi vào lại cần mã mới, quyền cũ và dữ liệu chặng cũ không theo sang" |

☐ Đồng ý ☐ Không · Ghi chú: ……………………

## 5. Thành viên nào cũng tạo được chặng "Chung"

| | |
|---|---|
| Bản của Quang (main) | Chỉ chủ album và chủ biên tạo chặng. |
| Đang chạy | Vẫn như trên, thêm một ngoại lệ: album chưa có chặng thì bất kỳ thành viên nào cũng tạo được **đúng một** chặng mặc định. Mã chặng trùng mã album, tên "Chung", vị trí 0, ngày = ngày bắt đầu (hàm `defaultLeg`). |
| Lý do | Album mới tạo chưa có chặng thì người góp vẫn gửi được ảnh ngay. |
| Rủi ro | Thấp: không đổi được tên, ngày hay vị trí, và chỉ tạo được một lần cho mỗi album. |
| Ảnh hưởng app main | Không có. App main sẽ thấy thêm chặng "Chung" trong album do app Thuan tạo. |
| Test main đỏ | Không có test riêng (D01 "vai trò…" đỏ vì mục 3). |

☐ Đồng ý ☐ Không · Ghi chú: ……………………

---

## Sau khi duyệt

- **Đồng ý cả 5:** cập nhật test rules của main theo hành vi mới, bỏ "Người xem" và nhãn "24 giờ" trong app main.
- **Có mục "Không":** sửa lại phần đó trong rules và app Album chung, chạy lại cả hai bộ test, rồi mới deploy.
- **Lưu ý chung:** lần sau ai deploy rules thì so với bản đang chạy trên production trước. Hai nhánh dùng chung một project Firebase, nên deploy từ một nhánh sẽ đè mất rules của nhánh kia.
