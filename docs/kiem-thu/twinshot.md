# TwinShot · kết quả kiểm thử và bàn giao Đợt 5

Ngày 15/12/2026, nhánh `dot5-twinshot` tại `45e4c03` cùng các thay đổi chưa commit. Chưa push, chưa deploy. Đã kiểm tra một phần trên Samsung SM-S901E với hai tài khoản thử. Còn chờ nghiệm thu P0 trên hai điện thoại.

## Kết quả lần chạy cuối

| Bộ kiểm tra | Đạt | Hỏng | Bỏ qua | Ghi chú |
| --- | ---: | ---: | ---: | --- |
| Android `:app:testDebugUnitTest --rerun` | 964 | 0 | 0 | Đếm từ XML, 0 lỗi thực thi |
| Firestore Rules | 314 | 0 | 0 | 203 ca cũ và 111 ca TwinShot. Firestore Emulator cục bộ, `demo-lokap`, cổng 8181 |
| Relay `firebase/functions` | 118 | 0 | 0 | `npm test` và kiểm tra cú pháp `npm run check` thành công |

`:app:assembleDebug` thành công. SHA-256 của `app/build/outputs/apk/debug/app-debug.apk` là `b129a52792ea586e277e7889f571494f26fe9e67fb42d6104cec7b66629676d7`.

Log rules còn 70 dòng chạm giới hạn 1.000 biểu thức, đều tại `posts` update, bằng mốc trước TwinShot. 125 dòng phát sinh ở các yêu cầu bị từ chối của TwinShot đã về 0. Test từ chối của TwinShot kiểm tra cả nguyên nhân để tránh coi việc vượt giới hạn là đạt. Luật cập nhật `posts` giữ nguyên.

Đã thử hai truy vấn cập nhật hàng chờ Room bằng SQLite trong bộ nhớ. Chỉ đúng chủ sở hữu thay đổi được hàng QUEUED hoặc UPLOADING. Hàng đã xoá, BLOCKED, EXPIRED hoặc FAILED không quay về hàng chờ. Vẫn cần thử huỷ trong lúc có mạng thật, nhất là khi giao dịch đã gửi tới Firestore.

## Phần hoàn thành sau bàn giao

- **Nhật ký đôi.** Dùng `data/twinshot/FirestoreTwinShotRepository.kt`, `TwinFirestore.kt`, `FirestoreTwinJournalReader.kt`, `TwinJournalPlan.kt`, `domain/twinshot/TwinStudio.kt` và `feature/twinshot/journal/`. Lọc đúng cặp, thế hệ và tình bạn. Buổi hoàn tất hiện hai ảnh, hai lời nhắn và giờ chụp địa phương. Lỗi lấy ảnh có thể thử lại. Khi đóng cặp, người dùng còn xem và lưu ảnh chính mình đã gửi trên máy.
- **Quyền dùng ảnh và lời nhắn.** Hai công tắc in và xuất PDF ghi riêng từng mục đích của người đăng nhập. Nút làm sách mở Studio khi có ít nhất một buổi hai bên cùng duyệt cho một mục đích. Trong Studio chọn sách cá nhân, mẫu 05 “Yêu xa”. Mỗi lần xuất phải đủ quyền đúng mục đích. Gỡ ảnh về khay mà còn lời nhắn trên trang vẫn cần quyền.
- **Phòng và lịch.** “Hẹn lần khác” mở trình soạn lịch một lần, cấp mã mới và giữ nguyên buổi cũ. Đã sửa kiểm tra UID để khớp rules. `TwinUploadWorker.kt` và `TwinShotDatabase.kt` dùng cập nhật có điều kiện để tránh khôi phục hàng đã huỷ hoặc chặn.
- **Test Android.** So với mốc 924, thêm 40 ca gồm 12 ca `TwinJournalPlanTest`, 5 ca `twinshot/TwinStudioTest`, 7 ca `TwinJournalViewModelTest`, 13 ca `studio/TwinStudioTest`, 2 ca `TwinShotHomeViewModelTest` và 1 ca `MessagingLogicTest`. Bổ sung kiểm tra UID trong `TwinIdsTest` và dữ liệu giả trong `FakeTwinShotRepository`.

## Các file dùng chung

Các đường dẫn Android dưới đây tính từ `app/src/main/java/vn/nhom2/lokap/`, trừ test. Danh sách bao gồm cả thay đổi có sẵn trong worktree khi nhận bàn giao.

| File | Thay đổi |
| --- | --- |
| `core/navigation/CollabNavGraph.kt` | Nối màn chính, phòng hẹn, Studio, đích push và trả kết quả “Hẹn lần khác”. Không đổi kiểu route. |
| `domain/model/AppNotification.kt`, `data/repository/FirestoreContentRepository.kt` | Thêm ba loại thông báo TwinShot và câu hiển thị. |
| `feature/notifications/NotificationsContract.kt`, `NotificationsViewModel.kt`, `NotificationsScreen.kt` | Thêm biểu tượng, sự kiện và điều hướng sau khi đánh dấu đã đọc. Thông báo sẵn sàng có mã hợp lệ mở phòng. Các trường hợp còn lại mở TwinShot. |
| `data/repository/FirestoreSocialRepository.kt`, `FirebaseAuthRepository.kt` | Nối `TwinPairCloser` khi huỷ bạn, chặn hoặc xoá tài khoản. |
| `data/remote/CloudinaryUploader.kt` | Tải ảnh TwinShot vào thư mục của người gửi. |
| `domain/studio/Autofill.kt` | Thêm hai lời nhắn mặc định rỗng, điền dòng 3 và 4, giữ nguồn lời nhắn qua `Line.word`. |
| `feature/studio/StudioViewModel.kt`, `BookViewModel.kt`, `TwinBook.kt` mới | Đọc cặp đủ quyền cho mẫu 05, nạp URL vào `Material`, kiểm server khi xuất và giao tệp, chặn khi thiếu quyền, ảnh hoặc đã đổi bản. Reader mặc định là `TwinJournalReader.None`. |
| `app/src/test/.../feature/MessagingLogicTest.kt`, `app/src/test/.../studio/TwinStudioTest.kt` mới cho Studio | Kiểm điều hướng, điền mẫu, thay đổi quyền, thiếu URL, thu hồi khi đang xuất, trước lúc lưu và sau khi sửa trang. |
| `firebase/firestore.rules`, `firebase/tests/twinshot.rules.test.js` | Khu TWINSHOT, kiểm nguồn thông báo trong `validSource` theo tiền tố và kiểm các chuyển trạng thái cặp. Không thêm index ghép. |
| `firebase/functions/src/push.js`, `sign-upload.js`, `account-deletion.js` | Câu thông báo cố định, ký ảnh `twinshot`, dọn ảnh chính chủ và kết thúc liên kết khi xoá tài khoản. |
| `firebase/functions/test/{push,relay,sign-upload,account-deletion}.test.js`, `firebase/functions/README.md`, `docs/database.md` | Kiểm và mô tả thay đổi relay, dữ liệu và quyền đọc ghi. |

## Kiểm tra trên Samsung SM-S901E

Ngày 15/12/2026, 22:56–23:04 (UTC+7), Android 16 API 36, màn hình 1080 × 2340. Bản debug riêng **Lokap Đợt 5** (`vn.nhom2.lokap.dot5`, SHA-256 `bccafc88b787a81841418bc319726fcee0beb8c9fcece35456885fe4ecf810d2`) cài cạnh bản release. Mã Kotlin và tài nguyên chính giống worktree. Tên ứng dụng, application ID và cấu hình dịch vụ tách riêng cho lần thử này. Firebase Auth và Firestore chạy trên Mac với dự án giả `demo-lokap`, dùng rules của worktree và chuyển tiếp cổng qua USB. An dùng Samsung, Bình dùng Firebase JS client trên Mac. Dùng dữ liệu tạo sẵn cho quan hệ bạn bè, lịch đã chốt và buổi đã hoàn thành. Hai ảnh trong nhật ký là logo thử lưu riêng trong ứng dụng.

| Phạm vi | Kết quả quan sát và ảnh |
| --- | --- |
| C01 · Mời | Từ Hộp thư vào TwinShot, gửi [lời mời](../screenshots/twinshot-dot5/pending.png) rồi mở lại. Chưa có nút lên lịch, vẫn chỉ có một khoá và một thông báo. Khi Bình nhận qua client, cặp chuyển sang active và có hai khoá. |
| C02 · Tạo lịch | Gửi [lịch một lần](../screenshots/twinshot-dot5/schedule.png) lúc 00:00 ngày 16/12 giờ Việt Nam. Firestore lưu trạng thái đề xuất và một thông báo. Trong nhật ký, cùng thời điểm hiển thị 22:58 ngày 14/12 ở Đà Nẵng và 00:58 ngày 15/12 ở Tokyo theo UTC offset của từng lượt thử. |
| C04 · Quyền camera | [Phòng hẹn](../screenshots/twinshot-dot5/room.png) yêu cầu cấp quyền, chưa hiện Sẵn sàng. Firestore có một phiên chờ với danh sách gửi trống. |
| C05 · Bí mật | Khi Bình [đề nghị đổi](../screenshots/twinshot-dot5/vote.png), phòng vẫn ở Đồng thời. Sau khi An đồng ý, phòng chuyển sang Bí mật. Bình gửi một bản ghi lượt chụp giả qua rules. Samsung [chỉ báo đã gửi](../screenshots/twinshot-dot5/secret.png), không hiện ảnh, lời nhắn hay bản ghép. |
| C08 · Quyền làm sách | Khi chỉ An cho xuất PDF, hoặc Bình chỉ cho in, nút làm sách bị khoá. [Cùng cho xuất PDF](../screenshots/twinshot-dot5/allowed.png) thì mở được Studio và chọn được [mẫu Yêu xa](../screenshots/twinshot-dot5/yeuxa.png). [Bình rút quyền PDF](../screenshots/twinshot-dot5/revoked.png) thì nút khoá lại dù Bình vẫn cho in. Chưa chọn ảnh từ thư viện, tạo tệp hay in. |
| C09 · Hẹn lần khác | Đặt hạn của phiên Bí mật đã mở về quá khứ trong Emulator. Từ [phòng hết hạn](../screenshots/twinshot-dot5/expired.png), chọn Hẹn lần khác. [Trình soạn](../screenshots/twinshot-dot5/retry.png) giữ tiêu đề và câu hỏi của lịch gốc, chọn [một lần](../screenshots/twinshot-dot5/retry-options.png). [Gửi đề xuất](../screenshots/twinshot-dot5/sent.png) cho 01:00 ngày 16/12 tạo mã lịch mới, `repeat=none`. Phiên cũ vẫn có một lượt của Bình. |

**Các lần đóng ứng dụng.** Lịch sử Android ghi 5 lần dừng từ 22:56:49 đến 22:57:32, một lần bắt đầu và bốn lần kết thúc instrumentation. Ba ca tự động đầu đạt. Ca thứ tư chọn nhầm nhãn trạng thái “Mở phòng” trùng chữ với nút, hết thời gian đợi. Khi chọn đúng nút trên bản chạy thường đã mở được phòng. Sau đó ứng dụng giữ cùng tiến trình từ 22:58 đến 23:04, qua các màn phòng hẹn, nhật ký, Studio và hẹn lại. Không ghi nhận crash hoặc ANR trong phiên này. Đã gỡ gói chạy test tạm.

## Nghiệm thu tiếp trên hai máy

Dùng hai tài khoản thử, một máy giờ Việt Nam và một máy giờ Tokyo. Ghi bản dựng, hệ điều hành, múi giờ, thời điểm và kết quả từng ca. Dùng ảnh thử và che mã, URL, thông tin đăng nhập khi lưu bằng chứng. Các ca dưới đây cần chạy trọn vẹn trên hai thiết bị. C03, C06 và C07 chưa thử trên Samsung.

| Ca | Thao tác và kết quả cần đối chiếu |
| --- | --- |
| C01 · P0 | Mời trùng và thử mở lịch khi chưa nhận. Chỉ có một lời mời hiệu lực, chưa đọc được lịch, không có GPS. |
| C02 | Tạo lịch 19 giờ ở Việt Nam. Máy Tokyo hiện 21 giờ. Đề xuất giờ khác rồi thử xác nhận bản cũ. |
| C03 | Sửa một lần trong chuỗi, tắt quyền thông báo. Lịch vẫn xem được, các lần khác không đổi. |
| C04 | Một máy từ chối camera, máy còn lại nhấn sẵn sàng hai lần. Chỉ đếm ngược sau khi cả hai đủ điều kiện, chỉ có một mốc. |
| C05 · P0 | Trong Bí mật, gửi một lượt. Kiểm ảnh, hình thu nhỏ, thông báo máy còn lại và lúc hết hạn. Không lộ ảnh hoặc tạo bản ghép sớm. |
| C05 · Phiếu cũ | Trong Bí mật, An đề nghị chuyển sang Tiếp nối. Bình chưa trả lời. An gửi ảnh, rồi Bình thử đồng ý đề nghị cũ. Buổi vẫn ở Bí mật và Bình chưa xem được ảnh hay lời nhắn. Nếu An đề nghị lại, máy An phải cảnh báo ảnh sẽ hiện khi đổi. |
| C06 | Gửi muộn khi chưa xác minh được giờ chụp. Không gắn nhãn Đồng thời và chỉ chuyển Tiếp nối khi cả hai xác nhận. |
| C07 | Mất mạng khi xác nhận, gửi lại và thử huỷ lúc đang tải. Mỗi bên tối đa một lượt. Khi đủ hai ảnh chỉ có một mục nhật ký. Hàng huỷ không tự xuất hiện lại. |
| C08 · P0 | Cùng duyệt PDF nhưng một người từ chối in. Kiểm bản in bị chặn. Thử thu hồi khi dựng và trước lúc lưu PDF. Rút ảnh, huỷ bạn hoặc ngừng liên kết. Xác nhận đóng nhật ký, dừng nhắc và chỉ lưu được ảnh của mình. |
| C08 · Lưu PDF | Khi cả hai vẫn cho phép xuất PDF, mở hộp chọn chỗ lưu và đợi khoảng một phút rồi bấm Lưu. Kiểm tra tệp có nội dung và mở được. |
| C09 | Để buổi Tiếp nối hết hạn. Giữ bản nháp trên máy. Chọn “Hẹn lần khác” từ phòng mở qua lịch và qua thông báo. Kiểm ngày giờ mới, không lặp, không gia hạn buổi cũ. |

Push TwinShot vẫn tắt bằng `TwinFlags.PUSH_ENABLED`. Cài đặt chưa có công tắc `notifyMessages`. Chưa thử FCM, chụp ảnh thật, upload Cloudinary, tác vụ nền và lưu PDF trên máy thật. Rút ảnh không thu hồi URL Cloudinary hoặc bản đã lưu ra ngoài. Khi ghép với nhánh xoá tài khoản đợt 4d, cần đối chiếu hai chỗ đếm ảnh của `account-deletion.test.js` theo tài liệu bàn giao.
