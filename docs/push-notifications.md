# Thông báo đẩy Lokap

## Luồng hoạt động

Sau khi đăng nhập đã xác minh và hoàn tất hồ sơ, `FirebaseAuthRepository` tự gọi
`PushRegistrationManager`. Không có màn hình đăng ký thiết bị và người dùng không
cần nhập token. Android 13 trở lên vẫn cần người dùng cấp quyền thông báo.

1. App tạo ID cài đặt riêng, đăng ký FCM và ghi
   `users/{uid}/devices/{installationId}` bằng WorkManager.
2. Document gồm `token`, `platform: android`, `enabled` và `updatedAt`. `enabled`
   phản ánh quyền thông báo Android. WorkManager thử lại khi mất mạng; app đồng bộ
   khi token thay đổi, khôi phục phiên hoặc trở lại từ Cài đặt hệ thống.
3. Ghi xong thông báo `users/{uid}/notifications/{notificationId}`, app (`PushTrigger` →
   `PushTriggerWorker`) gọi relay `api/push.js` trên Vercel kèm ID token của người ghi.
   Relay chỉ nhận đúng người ghi (`actorId`), rồi kiểm tra lựa chọn thông báo, chặn người
   dùng, tình trạng đã đọc và các thiết bị đang bật thông báo. Lên Blaze thì Cloud Function
   `sendNotificationPush` chạy cùng logic này (`src/dispatch.js`).
4. FCM gửi dữ liệu ưu tiên cao. `LokapMessagingService` kiểm tra tài khoản nhận
   rồi tạo thông báo hệ thống ngay cả khi Activity không mở.
5. Bấm thông báo mở đúng tin nhắn, bạn bè hoặc bài viết; app chờ đăng nhập/thiết lập
   hồ sơ hoàn tất và chỉ mở nội dung thuộc tài khoản nhận. Thông báo được đánh dấu
   đã đọc theo cơ chế Firestore hiện có.

Đăng xuất vô hiệu hóa nhận push trên máy ngay, xóa thông báo đang hiện, hủy công
việc đăng ký và thử xóa đăng ký/token trên server. Nếu mất mạng, lần đăng nhập
tiếp theo làm mới token trước khi đăng ký lại. Đổi tài khoản không dùng thông báo
của tài khoản trước. ID cài đặt và lịch sử chống trùng không được sao lưu sang máy khác.

## Cấu hình Android

- Giữ Firebase BoM `34.12.0` tương thích Kotlin của dự án; thêm `firebase-messaging`.
- `app/google-services.json` phải thuộc Firebase project của backend và package
  `vn.nhom2.lokap`. `FIREBASE_SENDER_ID` được lấy từ `project_info.project_number`
  hoặc phần project number trong Firebase app ID; chỉ cần điền `.env` để ghi đè.
- Các kênh: `lokap_messages` (tin nhắn, mức cao), `lokap_social` (kết bạn, mức cao),
  `lokap_activity` (ảnh/tương tác, mức mặc định).
- Quyền được xin tối đa một lần tự động sau đăng nhập nếu chưa xin ở onboarding.
  Nếu đã từ chối, người dùng có thể bật lại trong Cài đặt của Lokap/hệ thống.
- Màn hình khóa dùng nội dung công khai chung; FCM không mang nội dung tin nhắn
  hoặc bình luận riêng, chỉ thông báo có hoạt động mới.
- Các bản cấu hình `FIREBASE_EMULATOR_HOST` không đăng ký FCM thật.

## Bật backend thật (miễn phí, gói Spark)

Kiểm tra ngày 19/11/2026: project `lokap-1933c` chưa bật billing nên không chạy được
Cloud Functions. FCM không thu phí, nên push đi qua relay HTTP miễn phí trên Vercel Hobby
(`firebase/functions/api/push.js`). Firestore rules cho đăng ký thiết bị đã triển khai
ngày 19/11/2026; relay không cần sửa rules.

Các bước deploy relay ở [README Functions](../firebase/functions/README.md), mục
"Free deployment on Vercel (Spark)". Xong thì điền `PUSH_RELAY_URL` vào `.env` rồi build lại
app; để trống thì app không gọi relay (thông báo trong app vẫn có). Khoá service account chỉ
nằm trong biến môi trường `FIREBASE_SERVICE_ACCOUNT` của Vercel, không nằm trong app hay git.

### Khi lên Blaze

Sau khi chủ project bật Blaze và cho phép triển khai lên Firebase thật:

```sh
cd firebase
npm ci
npm --prefix functions ci
npm run test:push
npm test
npm run deploy:push -- --project lokap-1933c
```

Lệnh cuối cập nhật Firestore rules, indexes/TTL và Functions. Rules chỉ cho chủ
tài khoản đọc/ghi đăng ký thiết bị; ledger gửi push dành riêng cho Admin SDK.
Function ở `asia-southeast1`, Node.js 22, tối đa 3 instance. Chi tiết payload,
quyền service account và cơ chế thử lại ở [README Functions](../firebase/functions/README.md).

Nếu cổng 8080 đang dùng, chạy kiểm thử rules với cấu hình emulator riêng ở cổng
khác; không dừng emulator của công việc khác. Emulator Functions không gửi FCM thật.

## Kiểm tra trên điện thoại

Kiểm thử tự động ngày 19/11/2026: 287 Android unit tests, 11 backend tests và
59 Firestore Rules tests đều đạt. `lintDebug` và build release thành công;
`apksigner verify` xác nhận APK release có chữ ký hợp lệ. Chưa thử nhận FCM thật
vì Functions còn chờ Blaze và chưa có điện thoại USB kết nối.

1. Build/cài bản release đã ký bằng khóa hiện có để cập nhật bản Lokap đã cài:
   `./gradlew :app:assembleRelease`. Không gỡ app chỉ để đổi sang chữ ký debug.
2. Đăng nhập tài khoản B, cho phép thông báo. Xác nhận document thiết bị của B có
   `enabled: true`; không sao chép hoặc công khai token.
3. Về màn hình chính hoặc khóa máy B. Dùng tài khoản bạn bè A gửi tin nhắn cho B.
   Kiểm tra thông báo hệ thống xuất hiện và bấm vào mở đúng cuộc trò chuyện.
4. Thử lời mời kết bạn, ảnh, cảm xúc; tắt từng lựa chọn để xác nhận server tôn trọng.
5. Thử từ chối quyền, tắt kênh, mất mạng rồi nối lại, đăng xuất và đổi tài khoản.
   Thông báo của B không được hiện khi máy đã chuyển sang A.
6. Kiểm tra link mời `lokap://add/...` vẫn mở được khi app đang hoạt động.

Không dùng Firebase Console notification composer để kiểm tra luồng này: payload
notification của Console có thể được Android hiển thị trực tiếp. Hãy phát sinh
sự kiện trong Lokap để kiểm tra đủ trigger, quyền nhận và điều hướng.

App phải được mở và đăng nhập ít nhất một lần. Android **Buộc dừng** chặn nhận push
cho tới khi mở lại app. Mạng, Không làm phiền và giới hạn pin của hãng có thể ảnh
hưởng thời điểm/kiểu hiển thị; không cần giữ Activity hoặc dịch vụ foreground chạy liên tục.
