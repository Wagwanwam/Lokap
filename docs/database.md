# Lokap — Cơ sở dữ liệu (Firebase Firestore + Cloudinary)

Chốt 12/11/2026: làm đúng công nghệ trong slide tuần 1 (slide 10 "Công nghệ"): **Firebase Authentication**,
**Firestore**, ảnh trên **Cloudinary**, cache máy **Room · SQLite**. Gói Firebase **Spark (miễn phí)**: không có
Cloud Functions, nên mọi luật phải nằm trong **Security Rules** (`firebase/firestore.rules`) hoặc trong app.
Bản Supabase cũ đã chuyển ra `Mobile/LuuTru/supabase/`, app không còn dùng.

## 1. Tổng quan

| Thành phần | Dùng gì | Ghi chú |
| --- | --- | --- |
| Đăng nhập | Firebase Authentication, email + mật khẩu | Đăng ký xong Firebase gửi **link** xác nhận (không có mã 6 số). Email chưa xác nhận → coi như chưa đăng nhập, Rules chặn mọi lệnh ghi |
| Dữ liệu | Firestore (NoSQL, document) | Không join được → lưu sẵn tên/ảnh tác giả và danh sách người xem trong mỗi bài |
| Ảnh | Cloudinary, **upload có chữ ký do relay cấp** (14/12), dự phòng preset Unsigned | App không có API secret: relay Vercel kiểm ID token rồi ký thư mục `lokap/posts|avatars/<uid>`, `overwrite=false` |
| Cache máy | Room (`lokap.db`) | Feed mở là có ngay; bài chờ gửi không mất khi tắt app |
| Vị trí | Fused Location Provider + VietMap API | Reverse v4 (toạ độ → tỉnh/phường), Autocomplete v4 + Place v4 (tìm địa điểm) |

## 2. Collection

```text
users/{uid}                        hồ sơ công khai — mọi người đã đăng nhập đọc được
  username, displayName, searchName (bỏ dấu, để tìm), avatarUrl, bio, friendCount, createdAt
users/{uid}/private/profile        chỉ chủ tài khoản
  email, birthYear, turnedThirteen (xác nhận ở năm biên), homeProvinceCode, defaultLocationLevel, showOnline, notify* (4 công tắc)
usernames/{username}               { uid } — giữ username là duy nhất (tạo cùng transaction với users)
friendships/{uidNhỏ_uidLớn}        users [2 uid đã sắp xếp], requesterId, addresseeId, status pending|accepted, createdAt, acceptedAt
friendChanges/{uid}                pairId, changedAt — dấu giao dịch nội bộ, ứng dụng không đọc được
blocks/{người chặn_người bị chặn}  blockerId, blockedId, createdAt — chỉ người chặn đọc được
feedExclusions/{uidNhỏ_uidLớn}     users [2 uid đã sắp xếp] — cặp cần ẩn, chỉ hai thành viên đọc được
posts/{postId}                     postId = UUID do app tạo
  authorId, author {username, displayName, avatarUrl}
  imageUrl, imagePublicId                 (Cloudinary)
  caption (≤ 60), audience friends|direct|public, recipientId
  viewerIds [tác giả + bạn bè]  hoặc  [tác giả + người nhận] với bài gửi riêng
  locationLevel place|ward|province|country, provinceCode/Name, wardCode/Name, placeId/Name, landmarkId
  displayLat, displayLng                  toạ độ ĐÃ LÀM MỜ
  delayDays 0|1|3|7, publicVisibleAt, takenAt, createdAt (giờ server)
  status active|hidden|deleting, reactions {uid: emoji}, reportCount
posts/{postId}/private/location    lat, lng, accuracyM — toạ độ GPS gốc, chỉ tác giả đọc được
posts/{postId}/reports/{uid}       reason, createdAt — mỗi người 1 phiếu
posts/{postId}/comments/{id}       authorId, content (1–1000), parentId, createdAt, updatedAt, votes {uid: -1|1}
posts/{postId}/notificationReceipts/{uid}  createdAt — chống gửi lặp thông báo bài mới
posts/{postId}/reposts/{uid}       uid, createdAt — đăng lại: chỉ ảnh public đã hiện của người khác; ai đăng nhập cũng đọc
                                   (đếm lượt; truy vấn nhóm "reposts" theo uid cho feed bạn bè + tab Đăng lại ở Hồ sơ)
landmarks/{landmarkId}             id = "vm_" + 20 ký tự đầu SHA-256 của mã địa điểm VietMap (cùng địa điểm → cùng document)
  name (2–60), searchName, address, description (≤ 150, có thể null)
  provinceCode/Name, wardCode/Name, lat, lng (điểm CÔNG KHAI của địa điểm, trong khung 8–24°B, 102–118°Đ)
  vietmapRef, createdBy, createdAt (giờ server), status active|hidden, reportCount
  danh mục app tải: status == active, sắp theo createdAt (cũ trước), tối đa 500 (index status + createdAt)
users/{uid}/quota/landmarks       windowStart, count (≤ 5), lastLandmarkId, updatedAt — hạn mức 5 địa danh / 24 giờ (14/12);
                                  tạo địa danh phải tăng bộ đếm cùng lệnh ghi; chỉ xoá được cùng lệnh xoá hồ sơ
landmarks/{landmarkId}/reports/{uid}  reason, createdAt — mỗi người 1 phiếu, đủ 3 phiếu thì ẩn địa danh
conversations/{uidNhỏ_uidLớn}      members [2 uid], createdAt, readAt {uid: createdAt của tin đến cuối đã đọc}
conversations/{id}/messages/{id}   senderId, body (1–1000), createdAt, updatedAt
  replyTo (tuỳ chọn) {postId, authorId}. Tin mới không chứa URL, chú thích hoặc thời điểm chụp.
  Ảnh trả lời chỉ được dựng từ bài gốc khi máy chủ xác nhận quyền. Xóa bài chỉ gỡ tham chiếu, giữ tin chữ.
users/{uid}/notifications/{id}    type, actorId, postId, conversationId, sourceId, createdAt, isRead
  id cố định theo nguồn (14/12): message_<msgId>, comment_<commentId>, post_<postId>, reaction_<postId>_<uid người thả>,
  friendreq_<pairId>. Mời lại chỉ cập nhật createdAt và isRead trên cùng dòng trong giao dịch tạo lời mời.
  Biên nhận push vẫn dùng createTime gốc. Thả lại cảm xúc không tạo thêm thông báo nếu dòng cũ còn.
  TwinShot (15/12) dùng twin_invite_<pairId>_<generation>, twin_sched_<scheduleId>_<version>,
  twin_over_<scheduleId>_<day>_<version> và twin_ready_<sessionId>. postId và conversationId đều null.
  bị ẩn do báo cáo (14/12): hidden_<postId>_<số phiếu> (POST_HIDDEN), lmhidden_<landmarkId>_<số phiếu> (LANDMARK_HIDDEN),
  actorId = null (không lộ người báo cáo), chỉ tạo được cùng lệnh ghi phiếu đẩy nội dung từ active sang hidden
deletedAccounts/{uid}             deletedAt — bia mộ khi xoá tài khoản; không ai đọc; có bia thì không tạo lại hồ sơ
users/{uid}/chatPreferences/{id}  presetId, customWallpaperUri, wallpaperAlignment — chỉ chủ tài khoản
users/{uid}/saved/{postId}        createdAt — bài đã lưu (tab "Đã lưu"), chỉ chủ tài khoản; bài phải tồn tại lúc lưu (16/12)
```

Toạ độ hiển thị (`ComposerViewModel`): tỉnh = tâm tỉnh trong `ProvinceCatalog`; phường = tâm ô lưới 0,02° (~2 km)
chứa vị trí (chưa có dữ liệu tâm phường/xã mới); địa điểm = toạ độ của địa điểm công khai; "Việt Nam" = không có
toạ độ và cũng không lưu toạ độ gốc. Điểm cố định, không cộng nhiễu ngẫu nhiên.

## 3. Luật hiển thị trong Security Rules

Khi mở trực tiếp một bài, tác giả đọc được bài của mình. Người khác cần không có chặn ở cả hai chiều, bài đang `active` và thỏa một trong hai điều kiện sau.

- Đang là bạn từ trước khi bài được tạo (`acceptedAt` ≤ `createdAt` của bài) và nằm trong `viewerIds`. Hủy bạn rồi kết bạn lại thì bài riêng cũ không mở lại, kể cả khi `viewerIds` chưa được dọn. Quan hệ cũ thiếu `acceptedAt` thì chỉ cần đang là bạn.
- Bài công khai đã đến thời điểm `publicVisibleAt`.

Cùng điều kiện áp dụng cho đọc từng bài và truy vấn danh sách. Firestore từ chối toàn bộ truy vấn nếu không chứng minh được quyền với từng tác giả, kể cả khi tên người xem vẫn còn trong `viewerIds`. Ứng dụng còn lọc dữ liệu đã lưu trên máy theo quan hệ đang có.

Bảng tin công khai, album và ảnh địa danh lấy danh sách tác giả từ `POST /api/public-authors`. Relay dùng thời gian máy chủ và loại trừ các cặp chặn hai chiều. Android truy vấn bài bằng SDK theo nhóm tối đa bốn tác giả để số lượt tra quy tắc không vượt giới hạn. Nếu chưa có relay hoặc dùng emulator, ứng dụng duyệt từng trang 30 hồ sơ công khai để tìm tác giả. Cách dự phòng này tốn thêm lượt đọc khi số người dùng lớn.

| Màn | Truy vấn | Index |
| --- | --- | --- |
| Feed Bạn bè | `authorId == tác giả` · `viewerIds array-contains me` · `status == active` · từ mốc kết bạn nếu có · `orderBy createdAt desc` | authorId + viewerIds + status + createdAt |
| Khám phá | `authorId in nhóm` · `audience == public` · `status == active` · `publicVisibleAt <= giờ máy − 2 phút` · `orderBy publicVisibleAt desc` | authorId + audience + status + publicVisibleAt |
| Album vùng | Như Khám phá, thêm `provinceCode` hoặc `wardCode` | xem `firestore.indexes.json` |
| Hồ sơ của mình | `authorId == me` · `orderBy createdAt desc` | authorId + createdAt |
| Hồ sơ người khác | 2 truy vấn: thêm `viewerIds array-contains me` / thêm `audience == public` + mốc giờ | xem `firestore.indexes.json` |
| Ảnh địa danh | `authorId in nhóm` · `landmarkId == X` · `audience == public` · `status == active` · `publicVisibleAt <= giờ máy − 2 phút` · `orderBy publicVisibleAt desc` · tối đa 100 | authorId + landmarkId + audience + status + publicVisibleAt |
| Danh mục địa danh | `landmarks` · `status == active` · tối đa 500 | (một trường, không cần index) |

Mốc giờ Khám phá lùi 2 phút vì Rules so với giờ **server**: đồng hồ máy chạy nhanh hơn thì truy vấn bị từ chối
(bị từ chối thì app thử lại với 30 phút).

Ghi (tóm tắt `firestore.rules`):

- Mọi lệnh ghi cần `email_verified`. Tạo bài: đúng tác giả, `author` khớp hồ sơ người đăng, đủ trường,
  `imagePublicId` kết thúc bằng id bài và `imageUrl` là URL `res.cloudinary.com` của đúng public_id đó (không mượn ảnh bài khác),
  `createdAt` = giờ server, `publicVisibleAt` = giờ server + `delayDays` (lệch tối đa 15 phút), mức "Việt Nam"
  không có toạ độ, bài gửi riêng chỉ gửi được cho bạn bè.
- Người xem chỉ được: đổi đúng ô `reactions.<uid mình>` (chỉ 😍 😂 🔥 😮 😢, ❤️ cho bản cũ); tự rút tên mình khỏi `viewerIds`; báo cáo (tăng
  `reportCount` đúng 1 kèm phiếu `reports/{uid}` mới, người báo cáo đọc được bài (`readablePost`: không bị chặn, còn là bạn
  với bài bạn bè), tài khoản tạo từ **7 ngày** và có **≥ 1 bạn** (`trustedReporter`), phiếu thứ 3 bắt buộc `status = hidden`
  kèm thông báo `hidden_<postId>_3` cho tác giả). Khôi phục bài bị ẩn: nhóm sửa `status` trong Firebase Console.
- Tác giả sửa được `caption` (≤ 45, 14/12), `author`, thu hẹp `viewerIds` (luôn còn chính mình) và xoá bài.
- Gắn địa danh (lúc tạo bài hoặc tác giả gắn bài đã đăng): chỉ bài **public** ở mức `place`, địa danh phải tồn tại
  và đang `active`, `displayLat/Lng` **bằng đúng** toạ độ địa danh, `provinceCode` trùng tỉnh của địa danh.
  Gắn bài đã đăng: địa danh phải cùng tỉnh với bài. Gỡ ra (14/12): `landmarkId = null`, bài về mức `province`
  (toạ độ tâm tỉnh, bỏ phường/địa điểm), không giữ toạ độ địa danh.
- `landmarks`: ai đã xác nhận email và có hồ sơ đều thêm được (id đúng băm SHA-256 của `vietmapRef`, đúng `createdBy`, `createdAt` = giờ server,
  `status = active`, `reportCount = 0`); không ghi đè, không sửa, không xoá (ảnh của người khác đang gắn vào).
  Tối đa 5 địa danh / 24 giờ mỗi người (bộ đếm `users/{uid}/quota/landmarks`). Báo cáo giống báo cáo bài (đúng +1,
  kèm phiếu, tài khoản ≥ 7 ngày và ≥ 1 bạn, người tạo không tự báo cáo, phiếu thứ 3 ẩn kèm thông báo `lmhidden_…`).
- Kết bạn: chỉ người được mời mới chấp nhận; không mời được khi một bên đã chặn bên kia; một trong hai người xoá được.
- Hồ sơ (14/12): đọc theo id khi đã đăng nhập; liệt kê `users` cần `email_verified` và `limit ≤ 30`. `avatarUrl` mới phải là
  ảnh `res.cloudinary.com`. Đổi username phải xoá `usernames/<tên cũ>` trong cùng lệnh ghi. Xoá hồ sơ phải kèm
  `deletedAccounts/{uid}`; có bia mộ thì không tạo lại hồ sơ (chặn mẹo xoá-tạo lại để `friendCount` về 0).
- `users`: username dạng `[a-z0-9._]{3,20}` và phải khớp `usernames/{username}` trong cùng transaction;
  hồ sơ mới phải có `private/profile` chứa `birthYear` hợp lệ trong cùng giao dịch. Người tròn 13 trong năm
  (giờ Việt Nam) tự xác nhận đã qua sinh nhật bằng `turnedThirteen = true`. Không thu ngày hoặc tháng sinh.
  Chỉ xóa hồ sơ riêng khi xóa hồ sơ công khai. Tài khoản cũ thiếu hồ sơ riêng vẫn có thể thêm các cài đặt.

## 4. `viewerIds` được cập nhật thế nào

Firestore không join được nên danh sách người xem nằm sẵn trong bài:

- Khi gửi, `UploadPostWorker` lấy danh sách bạn đã xác nhận từ máy chủ. Bài gửi riêng chỉ có tác giả và người nhận từ chat. Chế độ Toàn quốc không ghi GPS, tên tỉnh hay tọa độ hiển thị; rules từ chối `private/location` của bài mức này.
- Khi hủy kết bạn hoặc chặn, quy tắc thu hồi quyền ngay. Mỗi bên chỉ dọn danh sách trên bài do mình đăng, khi thao tác hoặc trong lần làm mới kế tiếp.
- Khi tác giả làm mới bảng tin, `reconcileMyPosts` cập nhật thông tin tác giả và chỉ thu hẹp danh sách cũ. Ứng dụng loại người đã hết bạn hoặc có `acceptedAt` sau ngày đăng, kể cả trường hợp kết bạn lại. Dữ liệu cũ thiếu mốc thời gian cần được rà soát riêng. Bài công khai đến giờ vẫn tuân theo quy tắc công khai.
- Người đọc tài liệu bài công khai vẫn nhận được cả trường `viewerIds`. Đây là danh sách được cấp quyền, không phải lịch sử xem ảnh.

### Hủy bạn, chặn và gỡ chặn

| Thao tác | Bạn bè | Khám phá | Tin nhắn |
| --- | --- | --- | --- |
| Hủy kết bạn | Ẩn bài của người kia và lượt họ đăng lại | Bài công khai đã đến giờ vẫn hiện | Giữ lịch sử văn bản, khóa gửi và sửa |
| Chặn từ một trong hai phía | Xóa quan hệ hoặc lời mời, ẩn cả hai chiều | Ẩn cả hai chiều, kể cả qua lượt đăng lại | Không gửi, sửa hay chụp ảnh gửi riêng |
| Gỡ chặn khi bên kia còn chặn | Vẫn ẩn | Vẫn ẩn | Vẫn khóa |
| Gỡ chặn cuối cùng | Không tự kết bạn lại | Bài công khai có thể hiện lại | Cần kết bạn lại mới nhắn được |

Chặn ghi `blocks`, `feedExclusions`, xóa quan hệ và cập nhật số bạn trong một giao dịch. Hai phía cùng nhận một cặp ẩn, không kèm người thao tác hay thời gian. Cài đặt chỉ hiển thị danh sách do chính người dùng chặn. Khi gỡ chặn, chỉ được xóa cặp ẩn nếu sau giao dịch không còn chặn chiều ngược.

`FirestoreGraph.live` nghe ba truy vấn theo tài khoản và chia sẻ kết quả giữa bảng tin, chat và danh sách bạn. Khi mở phiên mới, Room chỉ hiện bài của chính mình cho tới khi xác nhận được quan hệ với máy chủ. Khi đang sử dụng mà mất mạng, ứng dụng giữ trạng thái đã xác nhận gần nhất. Các thay đổi từ máy khác sẽ tới khi có kết nối.

### Chuyển dữ liệu chặn cũ khi nâng cấp

Cập nhật rules và bản Android trong cùng đợt chuyển đổi. Đối soát danh sách chặn cũ **trước** khi đối soát số bạn. Với mỗi cặp đã chặn, [reconcile-blocks.js](../firebase/functions/scripts/reconcile-blocks.js) tạo cặp ẩn còn thiếu, gỡ quan hệ hoặc lời mời còn sót và giữ nguyên các bản ghi chặn. Nếu có cả hai chiều, chỉ xử lý một lần. Lệnh mẫu chạy từ `firebase/functions` trên emulator.

```sh
FIRESTORE_EMULATOR_HOST=127.0.0.1:18080 node scripts/reconcile-blocks.js --project demo-lokap-social
FIRESTORE_EMULATOR_HOST=127.0.0.1:18080 node scripts/reconcile-blocks.js --project demo-lokap-social --apply
FIRESTORE_EMULATOR_HOST=127.0.0.1:18080 node scripts/reconcile-blocks.js --project demo-lokap-social
```

Kiểm tra kết quả chạy lại có `mismatches = 0` và `invalid = 0`. Mặc định công cụ chỉ đọc. Dự án thật dùng cùng cách chọn đích như công cụ đối soát số bạn bên dưới.

### Cập nhật số bạn khi nâng cấp

Phiên bản mới ghi quan hệ, dấu `friendChanges` và số bạn của cả hai người trong cùng giao dịch. Rules kiểm tra đồng thời hai hồ sơ khi chấp nhận hoặc xóa quan hệ đã kết bạn. Mời chéo dùng cùng quy trình. Các hồ sơ cũ vượt 20 vẫn được giữ đủ số bạn và có thể đăng bài, nhưng chưa thể nhận thêm bạn.

1. Chuẩn bị bản Android mới và kiểm tra trên môi trường thử. Khi phát hành, cần phối hợp cập nhật ứng dụng và `firebase/firestore.rules`. Cần tạo các index mới, đợi sẵn sàng và cập nhật relay trước khi đổi rules. Truy vấn bảng tin của ứng dụng cũ không giới hạn tác giả sẽ bị từ chối. Phiên bản Android cũ không ghi đủ dữ liệu khi chấp nhận hoặc hủy kết bạn. Phiên bản mới cũng không thể dùng các thao tác này với rules cũ.
2. Trong đợt chuyển đổi, tạm dừng thao tác kết bạn, áp dụng rules mới rồi đối soát các hồ sơ cũ trước khi mở lại. Công cụ [reconcile-friend-counts.js](../firebase/functions/scripts/reconcile-friend-counts.js) so sánh từng hồ sơ với các quan hệ `accepted` và chỉ sửa `friendCount` khi có cờ `--apply`. Lệnh dưới đây chỉ chạy trên emulator, từ thư mục `firebase/functions`.

```sh
FIRESTORE_EMULATOR_HOST=127.0.0.1:18080 node scripts/reconcile-friend-counts.js --project demo-lokap-social
FIRESTORE_EMULATOR_HOST=127.0.0.1:18080 node scripts/reconcile-friend-counts.js --project demo-lokap-social --apply
FIRESTORE_EMULATOR_HOST=127.0.0.1:18080 node scripts/reconcile-friend-counts.js --project demo-lokap-social
```

3. Với dự án thật, công cụ yêu cầu thông tin xác thực mặc định của Firebase Admin, mã dự án thực và cờ `--live`, đồng thời không được đặt `FIRESTORE_EMULATOR_HOST`. Kiểm tra đúng dự án và kết quả xem trước trước khi ghi. Chạy lại ở chế độ chỉ đọc, xác nhận `mismatches = 0` và kiểm tra chấp nhận lời mời, hủy kết bạn và đăng bài bằng bản mới.

### Xóa bài và tài khoản

Khi người dùng yêu cầu xóa bài, Room lưu `DELETING` trước khi dọn dữ liệu. Nếu mất mạng, ứng dụng báo đang chờ, WorkManager hoặc lần làm mới sau sẽ thử lại. Đăng xuất xóa bộ nhớ đệm và hủy công việc nền của phiên, nên cần đợi xác nhận xóa trước khi đăng xuất.

Ứng dụng chuyển bài sang `deleting` để ngăn tương tác mới, dọn tham chiếu trong tin trả lời, bình luận, lượt đăng lại và thông báo liên quan. Relay `POST /api/delete-post-image` chỉ chấp nhận tác giả đã xác thực và bài đang xóa. Sau đó ứng dụng xóa biên nhận, vị trí riêng và bài cha trong cùng lô. Khi chưa xác nhận được việc xóa tệp, ứng dụng cảnh báo người dùng. Mã HTTP 200 của yêu cầu xóa tài khoản vẫn cần đối chiếu với `cloudinary` và `imagesSkipped`.

Khi tự xóa tài khoản, ứng dụng gỡ tham chiếu ảnh trong hội thoại. Chỉ sau khi xóa hồ sơ và có bản ghi `deletedAccounts`, tài khoản mới có quyền dọn thông báo do mình tạo trong hộp thư khác.

Xóa tài khoản (14/12) gọi relay `POST /api/delete-account` trước: relay dùng quyền quản trị xoá cả ảnh Cloudinary, cảm xúc và thông báo mình đã gửi, rồi xoá tài khoản đăng nhập; cần đăng nhập trong 10 phút (hộp thoại xoá hỏi lại mật khẩu hoặc chọn lại tài khoản Google ngay trước khi xoá, `reauthenticate`). Relay chưa cấu hình hoặc lỗi thì app tự xoá: từng bài, quan hệ, chặn, bình luận (truy vấn nhóm `comments` theo `authorId`), lượt đăng lại (nhóm `reposts` theo `uid`), tin mình gửi kèm thông báo của tin, hộp thư thông báo, rồi hồ sơ + bộ đếm hạn mức trong cùng giao dịch. Nếu bị ngắt, chạy lại sẽ tiếp tục từ các tài liệu còn lại. Báo cáo vi phạm và địa danh giữ lại để kiểm duyệt. Không còn app thì xoá trên web: `lokap-push.vercel.app/xoa-tai-khoan`.

## 5. Đánh đổi so với bản Supabase (gói Spark không có server)

| Luật cũ (CLAUDE.md) | Bây giờ |
| --- | --- |
| Lọc hiển thị trong Postgres | Rules kiểm tra xem từng bài. Khi tải danh sách, app lọc hai chiều bằng `feedExclusions` trên cả bảng tin Bạn bè và Khám phá. |
| `public_visible_at` tính bằng `now()` server | App tính, Rules bắt sai lệch ≤ 15 phút so với giờ server |
| Giới hạn 20 bạn kiểm ở server | Giao dịch và Rules kiểm tra bộ đếm hai phía khi chấp nhận lời mời |
| Bucket ảnh private + signed URL | Ảnh là URL công khai, chỉ khó đoán nhờ postId ngẫu nhiên. Upload có chữ ký do relay cấp (không ghi đè, không ghi vào thư mục người khác); xoá ảnh chỉ relay làm được (cần API secret) |
| Số trên bong bóng bản đồ đếm ở server | Bản đồ vẫn dùng dữ liệu mẫu; đếm thật cần Cloud Functions (gói Blaze) |
| Push FCM từ Edge Function | Chưa có (cần Cloud Functions) |
| Key VietMap chỉ ở server | Key nằm trong app (bản đồ cần key ở máy anyway). Giới hạn key theo package + SHA-1 trong VietMap Console |

Nâng lên gói Blaze sau này thì thêm Cloud Functions cho: ký upload/URL Cloudinary, push, đếm bong bóng; Rules giữ nguyên.

## 5b. Địa danh và ảnh bìa (14/11/2026)

- **Thêm địa danh:** Bản đồ → nút ⭐+ → tìm địa điểm VietMap → sửa tên, mô tả ngắn → Thêm. Id cố định theo mã
  VietMap nên hai người thêm cùng chỗ ra cùng một địa danh (transaction: người sau nhận địa danh của người trước);
  app cũng dùng lại địa danh trùng tên trong bán kính 150 m (VietMap đôi khi có 2 mã cho một chỗ).
- **Đưa ảnh lên:** màn Địa danh → nút 📷+ → *Chụp* (camera của app) · *Thư viện* (Photo Picker, không xin quyền
  bộ nhớ; ảnh vẫn được cắt vuông, bỏ EXIF khi gửi) · *Đã đăng* (gắn bài public cũ của mình). Ảnh địa danh luôn
  là bài public, vị trí hiển thị = điểm của địa danh. Nhấn giữ ảnh của mình để gỡ khỏi địa danh.
- **Ảnh bìa = bài public đã tới giờ có nhiều cảm xúc nhất** (bằng nhau thì ảnh mới hơn). Không có Cloud Functions
  nên app tự tính trên ≤ 100 bài public mới nhất của địa danh; ảnh bìa có thể khác nhau khi có chặn. Bài đang hẹn giờ (bạn bè thấy sớm) không được chọn làm bìa.
- **Lưới ảnh:** Nổi bật (cảm xúc giảm dần) · Mới nhất · Bạn bè · Của tôi. Bài bị ẩn (3 báo cáo) không còn trong lưới.
- **Đánh đổi:** địa danh > 100 ảnh thì bìa chỉ xét 100 ảnh mới nhất; bìa trên bong bóng bản đồ tính từ bài đã tải
  về máy nên có thể khác bìa ở màn Địa danh cho tới khi mở màn đó. Ảnh từ thư viện không chứng minh được là chụp
  tại địa danh (chống spam bằng báo cáo bài / báo cáo địa danh). Lên Blaze thì thêm Cloud Function đếm
  `reactionCount` và ghi `coverPostId` vào địa danh.

## 6. Chạy thử và kiểm thử

Bộ request Postman cho Auth, hồ sơ, bài viết, bạn bè, chat và kiểm tra quyền:
[`firebase/requests/README.md`](../firebase/requests/README.md) (kèm environment Emulator/Firebase thật).

```bash
cd firebase
npm install
npm test            # chạy firestore.rules trên Firestore Emulator: 3 tài khoản alice (tác giả) / bob (bạn) / carol (người lạ)
npm run emulators   # Auth :9099, Firestore :8080, giao diện :4000
```

App dùng emulator: trong `.env` đặt `FIREBASE_EMULATOR_HOST`. Điện thoại thật qua USB: chạy
`adb reverse tcp:8080 tcp:8080` và `adb reverse tcp:9099 tcp:9099` rồi đặt `FIREBASE_EMULATOR_HOST=127.0.0.1`.
Link xác nhận email của Auth Emulator hiện trong log và giao diện emulator (localhost:4000).

Đưa Rules + index lên project thật: `npx firebase login`, `npx firebase use --add` (chọn project), `npm run deploy`.

## 7. App dùng dữ liệu thế nào (`app/.../data/`)

| Lớp | Việc |
| --- | --- |
| `repository/FirebaseAuthRepository` | Đăng ký/đăng nhập, xác nhận email bằng link, hồ sơ + username (transaction) |
| `repository/FirestorePostRepository` | Feed, bài, cảm xúc, báo cáo, upload nền (`PostUploader`) |
| `repository/FirestoreSocialRepository` | Bạn bè, chặn, tìm người (tiền tố username / tên bỏ dấu) |
| `repository/FirestoreContentRepository` | Chat, bình luận, thông báo: listener Firestore theo phiên đăng nhập; gỡ listener khi đổi tài khoản |
| `repository/FirestoreSettingsRepository` | `users/{uid}/private/profile` |
| `repository/FirestoreGraph` | Danh sách bạn / chặn, cập nhật `viewerIds` |
| `remote/CloudinaryUploader` | Upload unsigned, thư mục `lokap/posts/<uid>/<postId>` |
| `location/FusedLocationRepository` + `VietMapApi` | Vị trí hiện tại, tỉnh/phường, tìm địa điểm |
| `worker/UploadPostWorker` | Gửi bài nền: Cloudinary → Firestore, thử lại tối đa 5 lần |

Cấu hình Firebase lấy từ `app/google-services.json` qua plugin `com.google.gms.google-services` (4.5.0, khai báo
trong `gradle/libs.versions.toml`); thiếu file thì build báo lỗi. Dữ liệu giả (`data/fake/`) giờ chỉ còn trong unit test.

## 8. Chat, bình luận, thông báo thật (12/11/2026)

Các màn Chat, Hộp thư, Bình luận, Thông báo và các bộ đếm không còn gọi FakeChatStore,
FakeCommentStore hoặc FakeNotificationStore. Dữ liệu hiển thị từ Firestore listeners; SDK có thể giữ cache,
nhưng thành công ghi chỉ được báo khi máy chủ xác nhận. Không tự trả lời tin, giả “đang nhập” hay giả “đã xem”.

- Chat: hai thành viên xem lịch sử; chỉ bạn bè không chặn nhau gửi/sửa được. Người gửi xoá tin của mình.
  Trạng thái đã xem dựa trên `readAt`, dùng đúng `createdAt` của tin đến gần nhất đã đọc. Rules chặn mốc lùi và mốc tương lai.
- Với ảnh gửi riêng, sau khi lưu bài, ứng dụng mở hoặc tạo hội thoại rồi ghi tin `direct_<postId>` và thông báo
  `NEW_MESSAGE` trong cùng giao dịch. Mã tin cố định giúp lần thử lại không gửi trùng. Ứng dụng chỉ đánh dấu
  `SENT` sau khi giao dịch thành công. Hộp thư hiện “Đã gửi một ảnh”, còn chat đọc ảnh và chú thích từ bài gốc
  qua `replyTo`. Tin trả lời ảnh vẫn dùng mã ngẫu nhiên và giữ nguyên lời nhắn.
- Bình luận: người xem được bài mới đọc/viết được; chủ bình luận sửa nội dung của mình. Chủ bài có quyền
  xoá bình luận trên bài của mình; mỗi người chỉ sửa được phiếu bầu của chính mình. Khi xoá bình luận cha,
  các câu trả lời còn lại hiển thị ở cấp gốc.
- Thông báo trong app phát sinh từ tin nhắn, bình luận, lời mời/chấp nhận kết bạn, cảm xúc và bài mới.
  Ghi sự kiện và thông báo cùng batch/transaction; rules kiểm tra sự kiện nguồn, không nhận nội dung thông báo tuỳ ý.
  Thông báo bài mới dùng giao dịch nhỏ theo từng người nhận, giữ nguyên kiểm tra chặn và có phiếu giao một lần.
  Người nhận đánh dấu đã đọc/chưa đọc hoặc xoá; người khác không đọc hay sửa được.
- Xoá bài dọn bình luận và phiếu giao thông báo; ảnh Cloudinary vẫn cần dịch vụ máy chủ để xoá.
- Đây là thông báo **trong app**, chưa phải push FCM khi app đã đóng. Đổi ảnh nền chat lưu URI riêng của
  thiết bị vào thiết lập cá nhân; ảnh nền từ thư viện máy chưa đồng bộ tệp ảnh sang thiết bị khác.

Kiểm thử luật: `firebase/tests/rules.test.js`. Kiểm thử Android opt-in:
`LiveFirebaseSocialUiTest` dùng hai tài khoản test đã xác nhận email, thao tác UI thật và đối chiếu
`Source.SERVER` (không chấp nhận cache hay lệnh ghi còn chờ). Mật khẩu chỉ truyền lúc chạy, không lưu trong mã nguồn.

## Album Chuyến đi · phần 2a, 2b, 2c-1 và 2c-2

Trong phần này, `T` là `trips/{tripId}`, `J` là `T/tenures/{joinId}`. Mọi thao tác từ app cần phiên đã xác minh và hồ sơ. Đọc nội dung nhóm cần tư cách đang hoạt động và không có chặn hai chiều với chủ. Ảnh còn kiểm tra chặn với tác giả. Quyền cuối cùng do Firestore Rules trong KHU COLLAB kiểm tra.

| Đường dẫn | Dữ liệu và điều kiện |
|---|---|
| `T` | `ownerId, title, startDate, endDate, zoneId, state, intakeId, createdAt, openHistory`. Ngày dạng yyyy-MM-dd theo múi giờ của album. Khi tạo, `state=OPEN` và `intakeId=tripId`. Tạo đồng thời chủ, lần vào và chỉ mục. Thành viên đọc từng album. Chỉ chủ sửa tên, khoảng ngày và múi giờ. `openHistory` (bool, 16/12) chọn lúc tạo và không đổi được: bật thì người vào sau xem được cả ảnh và địa điểm chặng có từ trước. Album không có cờ giữ cách cũ. |
| `tripUsers/{uid}/trips/{tripId}` | Chỉ lưu `tripId` để tra cứu album hoặc trạng thái xin vào. Chỉ UID đó được đọc. Chỉ mục còn sau khi rời, không cấp quyền đọc album. |
| `tripInvites/{digest}` | `ownerId, tripId, targetUid, createdAt, revoked, expiresAt`. Chủ chọn hạn 24 giờ, 7 ngày hoặc hết chuyến. Rules nhận tối đa 30 ngày. Lời mời cũ không có `expiresAt` tính 24 giờ. QR dùng 32 byte ngẫu nhiên, SHA-256 phần token mã hoá base64url, ID hex 64 ký tự. Token gốc chỉ hiện trong phiên. Coi cả digest là bí mật. Chủ liệt kê theo ownerId, người nhận theo targetUid. QR có targetUid rỗng, người quét có thể tra đúng mã. Không đưa tên, lịch trình, ảnh vào lời mời. |
| `T/joinRequests/{uid}` | `inviteId, joinId, requestedAt, status` và `decidedAt` khi xử lý. Người xin đọc từng yêu cầu của mình. Từ 16/12, lời mời còn hạn (QR hoặc đích danh) là vào thẳng: cùng một giao dịch tạo yêu cầu approved, thành viên contributor, lần vào và chỉ mục. Kiểm tra chặn, thu hồi và hạn theo giờ máy chủ. Yêu cầu pending do bản app cũ gửi vẫn duyệt được. Yêu cầu hết hiệu lực có thể vẫn mang trạng thái pending nhưng không duyệt được. |
| `T/members/{uid}`, `J` | Thành viên có `role, active, approvedAt, joinId` và `endedAt` khi rời. J chứa `uid, approvedAt` bất biến. Khi duyệt, cập nhật yêu cầu và ghi cả hai tài liệu trong cùng giao dịch. Chủ duy nhất là owner. Chủ đổi vai trò của người khác giữa editor và contributor. Không còn đặt vai trò viewer. Người mang viewer từ trước có quyền như contributor. Vào lại cần lời mời mới sau khi rời và một joinId mới. |
| `T/stages/{stageId}`, `…/details/place` | Chủ hoặc chủ biên tạo và sắp chặng. Riêng chặng "Chung" (mã trùng mã album, ngày đầu, vị trí 0) ai trong nhóm cũng tạo được để góp ảnh khi album chưa có chặng. Nhãn chung gồm name, day, position, authorId, createdAt. Không ghi thông tin riêng trong nhãn. Địa điểm tuỳ chọn ghi riêng lúc tạo chặng, chỉ đọc trực tiếp nếu createdAt từ mốc vào của người xem. |
| `T/transfers/{uid của chủ}` | Đề nghị chuyển chủ: `toUid, toJoin, status, createdAt` và `decidedAt` khi xử lý. Mỗi chủ chỉ có một đề nghị, gửi lại thì ghi đè. `status` là pending, accepted, declined hoặc cancelled. Chỉ hai bên đọc. |
| `T/uploads/{mediaId}` | Relay Admin giữ chỗ khi ký, gắn `uid, joinId, stageId, intakeId`. App không được đọc hoặc ghi trực tiếp. Giữ chỗ chưa chứng minh tệp đã tải thành công. |
| `J/photos/{mediaId}` | `mediaId, authorId, stageId, intakeId, submittedAt, takenAt, mediaVersion, state, keepOnLeave, publicId, previewUrl`. Mọi thành viên có thể đăng cho chính lần vào của mình. Mốc gửi từ máy chủ, ngày chụp có thể trống. Tác giả chọn giữ ảnh hoặc rút ảnh. Khi rút chuyển active thành withdrawn và xoá URL, giữ ID để ngăn ghi lại. |
| `J/historyRequests/{recipientJoinId}_{stageId}` | J của tác giả. Chủ xin xem theo chặng với `recipient, recipientJoin, stageId, createdAt`. Chủ và tác giả của lần vào đó đọc yêu cầu. Chỉ tác giả được đóng. Thao tác này không tạo quyền. |
| `J/grants/{mediaId}` | J của người nhận. Người nhận đọc quyền của mình. Tác giả lọc theo authorJoin của mình để đọc các quyền đã cấp, cấp hoặc rút từng ảnh cũ, lưu `authorJoin, recipientId, purpose=VIEW_GROUP, mediaVersion=1, updatedAt`. Không có URL. Không cấp quyền in, xuất hay công khai. |

### Đọc ảnh và thu hồi quyền

- Với mỗi lần vào của mỗi tác giả, lọc `state == active`, `submittedAt >= approvedAt` của người đọc (bỏ điều kiện này khi `openHistory` bật), xếp theo submittedAt giảm dần. Nếu lần vào của tác giả đã kết thúc, thêm `keepOnLeave == true`. Hai chỉ mục ghép cho collection photos tương ứng nằm cuối mảng indexes.
- Mỗi lần bấm xem thêm tăng giới hạn mỗi truy vấn từ 61 lên 121, 181… và đọc lại phần đầu. Số đếm là ảnh đã tải sau kiểm quyền và khử trùng theo mediaId. Không lưu tổng trên album.
- Đọc danh sách grants của lần vào hiện tại, sau đó đọc trực tiếp từng ảnh. Rules xét lại tác giả, trạng thái, chặn, phiên bản và mục đích. Không dùng giờ EXIF để phân quyền. App bỏ snapshot từ cache. Coil chỉ lưu trong RAM, ô lưới yêu cầu bản 360 px. Đổi UID thì xoá cache RAM.
- Chỉ gửi bản JPEG đã xử lý qua `/api/sign-trip-upload`, đường dẫn `lokap/trips/{tripId}/{mediaId}`, cấm ghi đè. Ký thất bại thì dừng. Ảnh không tạo post hoặc thông báo. URL Cloudinary công khai có thể được dùng bên ngoài sau khi rút quyền. Chưa có cơ chế xoá tệp mồ côi hoặc thu hồi URL. Chỉ dùng ảnh giả trong môi trường thử được phép.
- Kiểm thử bằng `firebase/tests/collab.rules.test.js`, `firebase/functions/test/sign-trip-upload.test.js` và [kịch bản trên điện thoại](kiem-thu/collab-chuyen-di.md).

### Khoá và mở đợt nhận

Chỉ chủ đổi trạng thái. Từ `OPEN` sang `LOCKED`, cập nhật `T.lockedAt` bằng giờ máy chủ và tạo `T/revisions/{intakeId}` cùng giao dịch. Bản lưu bất biến chứa `revision` và `lockedAt`. Đợt đầu ngầm định revision 1. Mở lại đặt `lockedAt=null`, tăng revision đúng một đơn vị và dùng UUID chưa từng đóng. Rules đọc ảnh không tra lịch sử. Ảnh đã chia sẻ vẫn xem được trong lúc khoá.

### Bìa, phiếu bầu và quyền in

| Đường dẫn | Dữ liệu và điều kiện |
|---|---|
| `T.cover` | Số bản bìa hiện tại, thiếu là 0. Chỉ chủ và chủ biên tăng, đúng một đơn vị, cùng giao dịch với `covers/{số bản}`. Album đóng thì không đổi. |
| `T/covers/{n}` | `mediaId, authorJoin, authorId, by, createdAt`. Không có URL. Chỉ tạo, không sửa hay xoá từ app. Đọc được khi đang xem được chính ảnh đó. Không liệt kê. |
| `T/covers/{n}/consents/PRINT` | `ownerId, mediaId, state, updatedAt`. Chủ biên tạo PENDING cho bản bìa hiện tại. Chỉ chủ ảnh đổi sang GRANTED, DECLINED, REVOKED. |
| `T/ballots/{joinId}` | `mediaId, authorJoin, createdAt`. Mỗi lần vào một phiếu. Đọc được khi xem được ảnh được bầu. Không liệt kê, app đọc từng phiếu theo thành viên. |

- Hai người cùng sửa bản 4: người lưu trước tạo `covers/5`, người sau bị từ chối vì mã đã có. App giữ lựa chọn của người sau trong Room và hỏi giữ bìa nào. Mất phản hồi mà bìa mới đúng là ảnh mình chọn thì coi là xong.
- Phiếu nhiều nhất không tự thành bìa, cũng không cho quyền in. Quyền in gắn với một ảnh, một bản bìa, một mục đích. Đổi bìa thì xin lại.
- Không xem được bìa thì app hiện ảnh mới nhất xem được, giống hệt khi chưa chọn bìa.
- Album đóng: chủ ảnh vẫn từ chối hoặc rút quyền in, không cho mới.
- Rules đọc bìa dùng hết 10/10 lượt truy cập tài liệu. Không thêm `get` hay `exists` vào đường này.
- Trang sách (mẫu 03) do app tự xếp: bìa, mỗi chặng một trang tối đa 4 ảnh, lưu bút, trang kết. Không lưu bố cục lên máy chủ. Chưa xuất hay in.

### Chuyển chủ và đóng album

- Chủ đề nghị một thành viên, đúng lần vào hiện tại của người đó. Trong lúc chờ, hoặc khi bị từ chối, chủ không đổi. Người nhận đồng ý thì một giao dịch đổi `T.ownerId`, hai vai trò (chủ cũ thành editor) và trạng thái đề nghị. Album đang khoá vẫn chuyển được.
- Lời mời chỉ có hiệu lực khi `ownerId` của nó là chủ hiện tại. Chuyển chủ xong, mọi mã cũ và yêu cầu vào bằng mã cũ hết hiệu lực.
- `state=CLOSED` kèm `closedAt` là vĩnh viễn. Còn xem được ảnh, tác giả vẫn rút ảnh, rút quyền xem và rời. Không góp ảnh, sửa album, đổi vai trò, mời, cấp quyền hay chuyển chủ.
- Giới hạn: quyền xem album kiểm tra chặn với chủ hiện tại. Thành viên đang chặn nhau với chủ mới sẽ mất album khi chuyển chủ.
- Chủ chỉ được liệt kê `trips` theo `ownerId` của chính mình, dùng để kiểm trước khi xoá tài khoản.

### Xoá tài khoản khi có Chuyến đi

- Còn làm chủ album chưa đóng thì không xoá được. App kiểm trước khi hỏi mật khẩu và kiểm lại lúc xoá. Relay trả 409 `owns_trips` trước khi xoá bất cứ thứ gì. App không được lùi về tự xoá khi relay từ chối.
- Người từng xin vào hoặc tham gia chuyến đi chỉ xoá được tài khoản qua relay, vì rules không cho app dọn biên nhận và tư cách thành viên. Relay không chạy được thì app dừng và báo thử lại.
- Máy chủ xoá xong, app xoá nháp, tệp ảnh và các dòng của UID đó trong `collab.db`. Đăng xuất thì vẫn giữ.
- Giới hạn: rules không đếm được album, nên không chặn được app bị sửa tự xoá hồ sơ.

### Ảnh và biên nhận

- Một lần gửi ghi nguyên tử `J/photos/{mediaId}` và `tripUsers/{uid}/receipts/{mediaId}`. Chỉ UID đó tra trực tiếp biên nhận, không liệt kê hoặc sửa. Ghi `tripId, joinId, intakeId, stageId, submittedAt`, không có URL. Sau khi rút ảnh vẫn còn biên nhận. Ảnh do app gửi có thêm `batchId, position` để xếp đúng thứ tự trong lô, độc lập thứ tự hoàn tất.
- `T/uploads/{mediaId}` giữ chỗ cho chữ ký. Sau khi đã thử gửi, luôn đọc biên nhận từ máy chủ trước khi thử lại. Nếu chưa nhận, giữ mediaId khi cùng chặng và đợt, chỉ đổi mã khi đổi chặng, xác nhận đợt mới hoặc gửi lại theo lần vào mới. Kết quả không xác định thì dừng hoặc thử lại. Khi ghi, giao dịch đọc lại thành viên và album.
- `tripUsers/{uid}/kept/{mediaId}` giữ riêng tripId, joinId của ảnh do tác giả chọn giữ. Đọc ảnh trực tiếp khi còn active, keepOnLeave và đúng tác giả. Sau khi rời, tác giả có thể rút ảnh này, xoá URL hiển thị và chỉ mục cùng giao dịch. Không mở danh sách ảnh, lịch trình hoặc album cho người đã rời.

### Studio ký ức (Đợt 3)

Sách riêng chỉ nằm trên máy. Sách nhóm nằm dưới chuyến đi `T`. Nội dung sách chỉ có mã ảnh, mã người viết câu kể và chữ của chủ biên, không có URL, uid hay câu kể. Ảnh và câu kể luôn đọc theo quyền hiện tại, nên rút là mất ngay trong sách.

| Đường dẫn | Dữ liệu và luật |
|---|---|
| `T/books/{b}` | `title, template (1–4), templateVersion, version, final, recipients, createdAt, updatedAt`. Chủ và chủ biên đọc hết, người khác chỉ đọc khi lần vào của mình nằm trong `recipients` (tối đa 200 joinId). `version` tăng đúng một, cùng giao dịch với `versions/{n}`. `final` chỉ nhận bản mới nhất. Album đóng thì không sửa. |
| `T/books/{b}/versions/{n}` | `content` (JSON ≤ 300.000 ký tự), `by, at`. Chỉ tạo. Người nhận chỉ đọc được bản đã chốt. |
| `T/printRequests/{id}` | `bookId, title, number, kind (PHOTO, WORD), item, join, ownerId, purpose (PRINT, EXPORT_FILE), page, paper, recipients, state, updatedAt`. Mã là SHA-256 của phạm vi, nên bị từ chối thì không xin lại đúng phạm vi đó. Rules kiểm `ownerId` đúng tác giả. Chỉ tác giả đổi `state`. Album đóng vẫn từ chối và rút được. |
| `T/words/{joinId}` | `authorId, text (≤ 280), updatedAt`. Mỗi lần vào một câu kể, người xem không viết. Tác giả rời nhóm hoặc hai bên chặn nhau thì không đọc được. Người vào sau cũng đọc được. |

- Quyền gắn với đúng nội dung trang, khổ giấy, mục đích và người nhận. Trang không đổi thì bản sau vẫn dùng lại quyền.
- Rules không biết ảnh nào nằm trong `content`. App kiểm quyền từ máy chủ trước khi vẽ, sau khi vẽ và lúc giao tệp. Tệp PDF đã giao thì không thu lại được.
- Xoá tài khoản: relay xoá `words` và `printRequests` gửi cho người đó. Sách giữ lại.
- QR của sách là `lokap:book:{tripId}:{bookId}`, không có tên hay ảnh. Mở vẫn qua rules.

`StudioDatabase` dùng `studio.db` phiên bản 1, mọi truy vấn lấy UID hiện hành. Ảnh sách riêng và PDF tạm nằm trong `noBackupFilesDir/studio/{uid-base64url}`.

| Bảng | Nội dung |
|---|---|
| `books` | Khoá (uid, id). `title, template, version, updatedAt` và lịch chụp lại của mẫu 06: `anchor, anchorDay, every, start`. |
| `versions` | Khoá (uid, book, number). Không sửa dòng đã có. |
| `photos` | Khoá (uid, id). Sách chứa ảnh, ngày giờ chụp và kích thước. Tệp đã bỏ EXIF. |
| `drafts` | Khoá (uid, book). Bản đang sửa của cả sách riêng và sách nhóm, kèm số bản gốc. |

### Room và WorkManager cho Chuyến đi

`CollabDatabase` dùng `collab.db` phiên bản 3 (bản 2 thêm `boundJoin`, `asked`; bản 3 thêm `trip_covers`), độc lập với LokapDatabase. Mọi truy vấn lấy UID hiện hành. Tệp JPEG đã qua ImageProcessor nằm trong `noBackupFilesDir/trip_pending/{uid-base64url}/{key}.jpg`. File trung gian của bộ chọn dùng newImageDraft và được dọn khi thoát thao tác hoặc đăng xuất.

| Bảng | Nội dung |
|---|---|
| `trip_outbox` | Khoá (uid, key) cố định theo nháp. Một dòng gộp thông tin nháp, tệp và lần gửi. Gồm đích, joinId, intake, stage, thời điểm nhập và chụp, batch, position, media, boundStage, boundIntake, url trả về, attempts, lastAttempt, status, generation. Không chứa token. |
| `trip_targets` | Khoá (uid, trip). Lưu lần vào, đợt nhận, múi giờ và các ID chặng theo thứ tự khi đã xác nhận quyền góp. Dùng để chọn đích ngoại tuyến bằng mã và số thứ tự. Không dùng làm bằng chứng còn quyền. |
| `trip_covers` | Khoá (uid, trip). Bìa đã chọn mà máy chủ chưa nhận: `base, photo, authorJoin, author`. |
| `trip_orphans` | Khoá (uid, media). Giữ tham chiếu trip, joinId của mã đã thử nhưng bị bỏ hoặc đổi trước khi có biên nhận. Cần đối soát với dịch vụ có quyền trước khi dọn tệp. |

`LOCAL → QUEUED → SENDING → CONFIRMING → SENT`. Việc duy nhất dùng UID, key và generation. Tác vụ cần mạng, chỉ nhận mã, kiểm UID xuyên suốt và chỉ cập nhật khi bản Room vẫn khớp. Nếu lỗi mạng, WorkManager giãn cách, tối đa 5 lần trước FAILED. Với LOCKED hoặc REMOVED, giữ nháp cá nhân và dừng gửi tự động. Mở lại không tự chuyển đợt. Đăng xuất huỷ việc theo UID và giữ nháp. Khi mở lại app hoặc đăng nhập đúng tài khoản, đối soát các tác vụ dở. Gửi xong dọn bản JPEG riêng, không xoá ảnh gốc.

## Thành phố đổi thay · phần 4a (15/12/2026)

Tư liệu ảnh cũ của địa danh. Rules ở khu THÀNH PHỐ, test ở `firebase/tests/city.rules.test.js`.

| Đường dẫn | Trường và luật |
| --- | --- |
| `reviewers/{uid}` | Tạo tay trên Firebase Console. Mỗi người chỉ `get` được document của chính mình; app dùng để hiện nút "Duyệt tư liệu". |
| `landmarks/{landmarkId}/history/{historyId}` | `landmarkId, authorId, author{username, displayName, avatarUrl}, imageUrl, imagePublicId (lokap/history/<uid>/<historyId>), yearKind (exact, approx, range, unknown), yearFrom, yearTo, angle, story, originalAuthor, source, edition (original, restored, colorized), allowReshoot, status (pending, needs_info, approved, withdrawn), version, reviewedVersion, reviewNote, reviewedBy, reviewedAt, submittedAt, updatedAt, withdrawnBy, withdrawReason`. Không có trường vị trí nào. `historyId` là UUID bỏ gạch (32 ký tự hex) và cũng là public_id của ảnh. |
| `landmarks/{landmarkId}/history/{historyId}/historyReports/{uid}` | `landmarkId, historyId, reporterId (= uid, từ 15/12), reason, createdAt`. Báo sai tư liệu đã duyệt: mỗi người một phiếu, không báo tư liệu của mình, không tự ẩn. Người duyệt đọc theo nhóm và xoá phiếu sau khi xử lý. Người báo tìm (`reporterId == uid`, index nhóm) và rút được phiếu của mình. |
| `cityQuota/{uid}` | `windowStart, count, lastLandmarkId, lastHistoryId, updatedAt`. Tối đa 10 tư liệu mỗi 24 giờ, tăng trong cùng lệnh ghi tạo tư liệu. |

Vòng đời một tư liệu:

- **Gửi**: app chép ảnh chọn từ máy ra file tạm (`newImageDraft`), vẽ lại thành JPEG mới trong `filesDir/city/<uid>/` (giữ tỉ lệ, cạnh dài ≤ 1600, không còn EXIF/GPS). Nháp nằm trong Room riêng `city.db` (không đổi `LokapDatabase`), lọc theo `ownerUid`. Khi gửi, ảnh lên Cloudinary ở `lokap/history/<uid>/<historyId>`, rồi một giao dịch ghi tư liệu `pending, version 1` cùng hạn mức. Bài đăng gốc (nếu có) không đổi.
- **Duyệt**: chỉ người có `reviewers/{uid}`, không duyệt tư liệu của mình. Lệnh duyệt ghi `reviewedVersion` = phiên bản đang xem; rules ép bằng `version` hiện tại nên tác giả vừa gửi bản mới thì lệnh duyệt bản cũ bị từ chối. `needs_info` phải có `reviewNote`.
- **Bổ sung**: chỉ từ `needs_info`, tác giả sửa năm, nguồn, câu chuyện…, `version + 1`, về lại `pending`. Không đổi được ảnh (đổi ảnh thì góp tư liệu mới).
- **Đã duyệt**: tác giả không sửa được nữa, chỉ rút được.
- **Rút**: tác giả rút bất cứ lúc nào; người duyệt ẩn phải ghi lý do. Trạng thái cuối, không quay lại.

Ai đọc được (`match /{path=**}/history/{historyId}`, áp cả cho truy vấn nhóm):

- Đã duyệt: ai đăng nhập cũng đọc, trừ người bị chặn hai phía khi mở một tư liệu (`get`). Truy vấn danh sách không kiểm được chặn theo từng tác giả nên app lọc lại theo `SocialGraph.excludedUserIds`.
- Chờ duyệt, cần bổ sung, đã rút: chỉ tác giả và người duyệt. Đã rút thì người ngoài bị từ chối ngay, kể cả khi mở từ liên kết cũ.
- Thanh năm, bìa theo năm, so sánh và số đếm chỉ tính tư liệu đã duyệt (`TimeMap` trong `domain/city`). Năm trống hiện "Chưa có ảnh năm …" và gợi ý năm gần nhất, không lấy ảnh năm khác bù vào. Ảnh "Chưa rõ năm" ở nhóm riêng. Tải tối đa 200 tư liệu, nhiều hơn thì hiện "200+".

Index: `history (status, submittedAt)` phạm vi COLLECTION_GROUP cho hàng chờ, `fieldOverrides` cho `history.authorId` phạm vi COLLECTION_GROUP cho "Tư liệu của tôi" (giống `comments.authorId`).

Relay `sign-upload` nhận thêm `kind: history` và `kind: reshoot` (public_id là UUID bỏ gạch). Chưa deploy relay thì bản có relay sẽ báo "yêu cầu không hợp lệ" khi gửi tư liệu; chế độ Firebase Emulator dùng preset Unsigned như ảnh bài.

Xoá tài khoản (15/12, xem mục "Xoá tài khoản · dữ liệu Thành phố" ở phần 4c). Để sau: thông báo kết quả duyệt; làm mờ khuôn mặt hoặc biển số trong ảnh trước khi công khai.

## Thành phố đổi thay · phần 4b (15/12/2026)

Nơi cũ, tên cũ và gợi ý địa danh sau khi chụp.

| Đường dẫn | Trường |
| --- | --- |
| `placeProfiles/{landmarkId}` | `names[{name, searchName, fromYear, toYear}] (≤ 10), status (open, closed, demolished, relocated, unverified), closedFrom, closedTo, successorId, predecessorId, source, radiusM (30–2000, mặc định 150), lastChangeId, updatedBy, updatedAt`. Ai đăng nhập cũng đọc; chỉ người duyệt ghi. Không có hồ sơ = đang mở, bán kính 150 m. |
| `placeProfiles/{landmarkId}/changes/{changeId}` | `by, at, status, note`. Mỗi lần ghi hồ sơ phải kèm đúng một dòng lịch sử cùng lệnh ghi (rules ép `lastChangeId` mới và `existsAfter` / `getAfter`). Chỉ người duyệt đọc. |
| `landmarks/{id}/history/{historyId}.placeNote` | Tuỳ chọn, ≤ 200 ký tự: người góp báo "nơi này đã đổi tên hoặc đóng cửa". Hiện trong hàng chờ duyệt; người duyệt tự sửa hồ sơ nơi, không có gì tự đổi. |

- **Đóng cửa và nơi kế tiếp**: người duyệt đánh dấu nơi cũ đã đóng cửa (kèm năm), rồi "Tạo hồ sơ nơi kế tiếp" tạo một địa danh mới cùng địa chỉ (mã VietMap gốc + `#2`, nên không trùng id), và nối hai hồ sơ bằng `successorId` / `predecessorId` trong một lệnh ghi. Tư liệu cũ vẫn ở nơi cũ. Màn địa danh hiện nhãn "Đã đóng cửa từ 2019", tên theo thời kỳ, liên kết "Nay là" / "Trước đây"; nơi đã đóng không có nút mời ghé.
- **Nơi cũ** (nút trên bản đồ): danh sách nơi đã đóng cửa, phá dỡ, chuyển đi hoặc có tên cũ; tìm không dấu theo tên hiện tại và tên cũ. Đọc tối đa 500 hồ sơ.
- **Gợi ý địa danh sau khi chụp**: thẻ dưới nhãn vị trí ở màn soạn. Không gọi GPS thêm: dùng lại vị trí màn soạn vừa lấy (`LocationRepository.lastFix`, có `fixElapsedMs`). Chỉ hiện khi vị trí ≤ 2 phút, sai số ≤ 100 m, mức vị trí khác "Việt Nam", ảnh chưa gắn địa danh và không gửi riêng. Ứng viên: `khoảng cách − sai số ≤ radiusM`, bỏ nơi đã đóng cửa/phá dỡ/chuyển đi, tối đa 3, gần nhất trước. Không tự gắn, kể cả khi chỉ có một ứng viên. Bỏ qua thì các ứng viên đó ẩn tới khi tắt hẳn app. Tắt hẳn bằng công tắc "Gợi ý địa danh" trong Cài đặt (lưu trên máy). Chọn một ứng viên thì màn soạn chuyển sang chế độ địa danh như khi mở từ màn Địa danh (ảnh công khai).

Để sau: người duyệt chưa có màn xem lịch sử `changes`; chưa gộp hai địa danh trùng; thông báo cho người góp khi hồ sơ nơi đổi theo ghi chú của họ.

## Thành phố đổi thay · phần 4c (15/12/2026)

"Chụp tiếp góc này" trên tư liệu đã duyệt: Tự chụp hoặc Nhờ bạn.

| Đường dẫn | Trường |
| --- | --- |
| `reshootRequests/{requestId}` | `fromId, toId, pairId (= id friendships), fromName, landmarkId, landmarkName, historyId, message (≤ 120), status (pending, accepted, later, declined), createdAt, respondedAt`. Không có trường vị trí nào (rules `hasOnly`). `requestId` là UUID bỏ gạch. |
| `reshootRequests/{requestId}/replies/{uid}` | `authorId, imageUrl, imagePublicId (lokap/reshoot/<uid>/<requestId>), angle (same, other), note (≤ 120), createdAt`. Mỗi người một ảnh. |

- **Gửi**: chỉ cho bạn đang còn (`friendships` accepted) và không chặn nhau; tư liệu phải `approved` và `allowReshoot`. Tư liệu không cho chụp tiếp thì màn "Chụp tiếp góc này" chỉ hiện nguồn.
- **Đọc**: chỉ hai người, và chỉ khi còn là bạn. Mở một lời nhờ (`get`) và ảnh trả lời kiểm cả quan hệ bạn lẫn chặn. Hộp thư liệt kê bằng `pairId in [...]` (tối đa 10 cặp mỗi truy vấn vì rules đọc `friendships` của từng cặp); luật chặn bắt buộc xoá quan hệ bạn trong cùng lệnh ghi, nên "đang là bạn" đã kéo theo "không chặn nhau". Huỷ bạn thì người kia không đọc tiếp được lời nhờ và ảnh.
- **Trả lời**: người được nhờ nhận, để sau hoặc từ chối trong 7 ngày (rules so với `createdAt` bằng giờ server). Gửi ảnh thì nhận luôn trong cùng lệnh ghi. Người nhờ nối được ảnh thứ ba sau khi đã có ảnh trả lời. Hết hạn thì không đổi gì được, vẫn đọc được.
- **Không tạo tư liệu công khai**: ảnh trả lời chỉ nằm trong `replies`. "Tự chụp" có nút "Góp làm tư liệu": tạo nháp ở `city.db` rồi đi qua 3 bước góp và hàng duyệt như 4a.
- **Camera**: CameraX riêng trong `feature/city` (không đụng màn Camera chính): ảnh cũ chồng lên với thanh độ mờ, "Góc khác" tắt ảnh chồng. Ảnh chụp ghi vào file tạm (`newImageDraft`), vẽ lại bỏ EXIF/GPS trước khi tải lên.
- **Hộp thư**: dòng "Nhờ chụp tiếp" (số lời nhờ cần trả lời) phía trên danh sách hội thoại, không đổi `InboxViewModel`. Không có push cho lời nhờ ở bản đầu.

Để sau: rút lời nhờ chỉ xoá document lời nhờ, ảnh trả lời trên Cloudinary và document `replies` của người kia còn lại (không ai đọc được nữa); đăng bản ghép nhiều ảnh (cần xin phép các chủ ảnh) chưa làm.

### Xoá tài khoản · dữ liệu Thành phố (15/12/2026)

| Dữ liệu | Relay (`account-deletion.js`, bước `city`) | App tự xoá (relay không trả lời) |
| --- | --- | --- |
| Tư liệu của mình | Xoá cả cây, kèm phiếu người khác báo về tư liệu đó | Xoá document (truy vấn nhóm `history.authorId`); phiếu của người khác còn lại, người duyệt bỏ qua được |
| Phiếu mình đã gửi | Theo `reporterId`, rồi quét thêm phiếu cũ chưa có trường này (id = uid) | Theo `reporterId` |
| Lời nhờ "Chụp tiếp" | Lời nhờ mình gửi hoặc nhận: xoá cả lời nhờ lẫn mọi ảnh trả lời | Chạy **trước** khi xoá quan hệ bạn (chỉ liệt kê được theo cặp bạn còn): xoá ảnh trả lời của mình, xoá lời nhờ mình gửi; ảnh trả lời của bạn dưới lời nhờ đó còn lại nhưng không ai mở được |
| `cityQuota/{uid}` | Xoá | Cùng giao dịch xoá hồ sơ (rules chỉ cho xoá khi hồ sơ biến mất) |
| Ảnh Cloudinary | `lokap/history/<uid>/`, `lokap/reshoot/<uid>/`; ảnh của bạn bè giữ nguyên | Không xoá được (chưa có quyền quản trị) |

Giữ lại: `reviewers` và `placeProfiles` kèm lịch sử sửa `changes` (hồ sơ nơi chung, không thuộc riêng ai). Phiếu gửi từ bản app cũ (không có `reporterId`) bị rules từ chối sau khi deploy rules 15/12.

## TwinShot · phần 5a, 5b và 5c (15/12/2026)

Hai người bạn hẹn giờ chụp, gửi mỗi người một ảnh và cùng quyết định có đưa buổi hẹn vào sách hay không.
Luật nằm trong khu `TWINSHOT` của `firebase/firestore.rules`. Bộ kiểm thử nằm ở `firebase/tests/twinshot.rules.test.js`.

`p` ghép hai UID theo thứ tự tăng dần, ngăn cách bằng dấu gạch dưới, trùng mã quan hệ bạn bè.
`s` là mã lịch gồm 32 chữ số hex thường. `day` có dạng `yyyy-MM-dd` theo múi giờ lịch. `sid` ghép `s`, dấu gạch dưới và `day`.
Trong bảng, các đường dẫn bắt đầu bằng dấu `/` nằm dưới `twinPairs/{p}`.

| Đường dẫn | Dữ liệu và điều kiện chính |
| --- | --- |
| `twinActive/{uid}` | `pairId, generation`. Một người chỉ được có một khoá. Mở khoá cùng giao dịch kết thúc liên kết hoặc khi khoá đã cũ. |
| `twinPairs/{p}` | `members, inviterId, status, generation, friendSince, scopeVersion, invitedAt, acceptedAt, endedAt, endedBy, endReason`. Chuyển từ `invited` sang `active` hoặc `ended`. Mời lại tăng `generation`. |
| `/schedules/{s}` | `generation, activity, title, prompt, mode, startLocal, zoneId, startAt, durationMin, relayHours, repeat, version, proposedBy, awaiting, acceptedVersion, status, replaces, fromDay, endDay, replacedBy, createdAt, updatedAt, updatedBy`. Lặp `none/daily/weekly`. Hai người phải đồng ý cùng phiên bản. |
| `/schedules/{s}/overrides/{day}` | `startLocal, startAt, cancelled, version, proposedBy, awaiting, acceptedVersion, status, updatedAt, updatedBy`. Đổi giờ hoặc huỷ một lần trước khi có phòng. |
| `/sessions/{sid}` | `generation, scheduleVersion, activity, title, mode, windowSec, startAt, durationMin, relayHours, deadline, ready, armedAt, submitted, withdrawn, switchVotes, status, createdAt`. Trạng thái lưu gồm `waiting, armed, done, withdrawn`. Ứng dụng tự suy ra hết hạn. |
| `/sessions/{sid}/shots/{uid}` | `imageUrl, imagePublicId, capturedAtDevice, clockOffsetMs, utcOffsetMin, submittedAt, message, cityLabel`. Tác giả chỉ tạo một lượt. Ảnh nằm ở `lokap/twinshot/{uid}/{requestId}` trên Cloudinary. |
| `/journal/{sid}` | `generation, day, activity, title, members, createdAt, exportConsent`. Tạo cùng lượt thứ hai. Đọc ảnh và lời nhắn từ hai lượt gốc. Rút ảnh xoá mục nhật ký cùng các lựa chọn in và xuất. |
| `twinClock/{uid}` | Chỉ chủ tài khoản ghi và đọc mốc giờ máy chủ `at` để ước lượng độ lệch đồng hồ. |

- **Quyền đọc.** Cặp đang mở khi trạng thái là `active`, quan hệ bạn bè còn `accepted` và `acceptedAt` khớp `friendSince`. Khi ngừng liên kết, huỷ bạn hoặc chặn, nhật ký chung đóng. Người gửi vẫn đọc được ảnh của chính mình. Kết bạn và liên kết lại không mở lại nhật ký cũ.
- **Lịch.** “Từ hôm nay” tạo lịch thay thế. Khi người kia đồng ý, lịch trước nhận `endDay` và `replacedBy` trong cùng giao dịch. WorkManager nhắc trên từng máy, mặc định trước 15 phút. Thiết bị ngoại tuyến hoặc tiết kiệm pin có thể nhận nhắc trễ.
- **Phòng.** Đồng thời đếm từ `armedAt + 5 giây`. Bí mật chỉ cho đọc ảnh bên kia sau khi đã gửi ảnh mình. Tiếp nối hết hạn sau `relayHours`. “Hẹn lần khác” tạo đề xuất một lần với mã mới. Giờ địa phương tính từ giờ chụp, độ lệch đồng hồ nếu có và `utcOffsetMin`. Chỉ người dùng tự điền tên thành phố. TwinShot không thu thập GPS.
- **Gửi ảnh.** Cả hai lượt đều xoá `switchVotes.{uid}` của người gửi trong giao dịch ghi ảnh và `submitted.{uid}`. Rules giữ nguyên phiếu của người kia và từ chối lượt Bí mật còn phiếu của người gửi. Muốn mở ảnh bằng cách đổi chế độ, người gửi phải đồng ý lại sau khi gửi. Khi liên kết lại, chỉ tác giả được xoá lượt của mình thuộc lần liên kết cũ.
- **Sách Yêu xa.** Mỗi lần ghi chỉ cập nhật `exportConsent.{uid}.{PRINT|EXPORT_FILE}` của chính người đăng nhập, gồm `state` (`GRANTED` hoặc `DECLINED`), `scopeVersion = 1` và `updatedAt` của máy chủ. Quyền áp dụng cho cả ảnh và lời nhắn. Studio kiểm tra lại cả hai người cho đúng mục đích trước và sau khi dựng PDF, rồi kiểm tra lần nữa khi giao tệp.
- **Trên máy.** Room `twinshot.db` tách ảnh chờ gửi, ảnh đã gửi, lựa chọn và lịch nhắc theo UID. Hết hạn giữ bản nháp. Sau khi đóng liên kết, tác giả có thể lưu ảnh đã gửi từ danh sách trên máy này. Rút ảnh không thu hồi bản đã lưu bên ngoài hay vô hiệu hoá URL Cloudinary đã biết.
- **Truy vấn.** Lời mời dùng `members array-contains uid`. Lịch, buổi hẹn và nhật ký lọc theo `generation`, sắp xếp trên máy. Đọc từng ảnh theo UID, không liệt kê cả bộ ảnh. Không cần index ghép mới.
- **Thông báo.** Ba loại `TWINSHOT_INVITE`, `TWINSHOT_SCHEDULE`, `TWINSHOT_READY` chỉ mang mã nguồn và thông tin thông báo chung. Push TwinShot đang tắt ở ứng dụng. Relay dùng câu cố định, không gửi URL ảnh hay lời nhắn.
