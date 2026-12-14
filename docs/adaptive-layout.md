# Bố cục thích ứng (27/11)
Mã: `core/designsystem/adaptive/WindowClass.kt`, `core/navigation/AppNavHost.kt`, `core/navigation/DetailPane.kt`.

## Ngưỡng
- Bề rộng: < 600dp Compact, < 840dp Medium, ≥ 840dp Expanded. Chiều cao: < 480 / < 900 / ≥ 900dp.
- Cờ trong `WindowClass`: `useRail` (rộng không Compact, hoặc cao Compact), `isExpanded`, `isShort` (cao < 480dp), `isNarrow` (rộng < 360dp). Chữ lớn: `isLargeFont()` khi fontScale ≥ 1.3.

## API cho màn mới
- `LokapTheme.windowClass`: không đọc `LocalWindowInfo` trực tiếp, kể cả trong Dialog.
- `LocalTabBarSpace`: chỗ chừa cho thanh tab (68dp, 0 khi có rail). Thay mọi số 64/68/76dp.
- `PhotoGridCells`: số cột = bề rộng thật của lưới / 122dp, kẹp 3–6.
- `Modifier.centeredMaxWidth(...)` với `FormMaxWidth` 480, `CardMaxWidth` 560, `ListMaxWidth` 640dp.
- `LokapCircleIconButton`: nút chỉ icon, vùng chạm ≥ 48dp, icon ≥ 24dp.
- `@LokapAdaptivePreviews`: 320dp, 320dp chữ 1.5, chữ 2.0, ngang, tablet.
- Hai cột: NavHost lồng bắt đầu ở `Route.PaneEmpty`, mở bằng `paneNav.openInPane(route)`; `PaneHandoffEffect` trao màn ra NavController ngoài khi rời Expanded. Mẫu: `InboxScreen.kt`, `MapScreen.kt`.

## Quy tắc
- Không `.height` cố định cho nút, ô nhập, thanh; dùng `heightIn(min = ...)`.
- Màn có ô nhập: `.imePadding()` trước, `.verticalScroll(...)` sau.
- Khung ảnh dùng `aspectRatio`; `widthIn` đặt trước `aspectRatio`.
- Chữ trang trí trên ảnh dùng `dp.toSp()` để không phóng theo cỡ chữ hệ thống.
- Mỗi màn có một preview `@LokapAdaptivePreviews`.

## Vỏ và hai cột
| | Compact | Medium | Expanded |
|---|---|---|---|
| Điều hướng | thanh dưới 68dp | `LokapNavRail` 80dp, chỉ icon | rail |
| Hộp thư | 1 cột | 1 cột ≤ 640dp | danh sách 360dp + Chat |
| Bản đồ | chừa thanh tab | cao hết màn | + Album 400dp khi chọn vùng |

- Chỉ Hộp thư + Chat và Bản đồ + Album có hai cột, và chỉ ở Expanded. Điện thoại ngang (`isShort`) cũng dùng rail.
- Rail ẩn ở: Onboarding, Đăng nhập, Đăng ký, Quên mật khẩu, Xác minh email, Thiết lập hồ sơ, `Route.Composer`, `Route.LandmarkCamera`, `Route.ScanFriendCode`.

## Cách thử (chỉ emulator)
- CLAUDE.md quy định không tự bật emulator: phải hỏi người dùng trước. Không bao giờ đổi `wm` hay `font_scale` trên điện thoại thật; mọi lệnh đều có `-s emulator-5554`.
- Chỉ cài APK release để giữ phiên: `adb -s emulator-5554 install -r app/build/outputs/apk/release/app-release.apk`.
- Trước `adb -s emulator-5554 shell input`: `adb -s emulator-5554 shell dumpsys window | grep mCurrentFocus` phải là `vn.nhom2.lokap`.
- Mỗi cấu hình bắt đầu từ trạng thái đã trả về. Mặc định: 448×997dp, Compact.
```sh
adb -s emulator-5554 shell wm size 960x1704     # 320×568dp, isNarrow
adb -s emulator-5554 shell wm size 1800x2992    # Medium 600dp, rail
adb -s emulator-5554 shell wm density 240       # Expanded 896dp, rail + hai cột
adb -s emulator-5554 shell wm size 2560x1600 ; adb -s emulator-5554 shell wm density 320   # tablet ngang 1280×800
adb -s emulator-5554 shell settings put system font_scale 1.5   # hoặc 2.0
adb -s emulator-5554 shell settings get system accelerometer_rotation   # xoay thật: ghi lại giá trị này trước
adb -s emulator-5554 shell settings put system accelerometer_rotation 0 ; adb -s emulator-5554 shell settings put system user_rotation 1   # 997×448dp, isShort
```
- `wm size` có thể không dựng lại Activity; `wm density` và xoay thì có. Màn phải đúng theo cả hai đường.
- Muốn thử máy ngang thấp thì xoay thật (`wm size 960x1704` + `user_rotation 1` → 568×320dp). `wm size 1704x960` không xoay nên vẫn giữ thanh trạng thái cao của màn dọc (~56dp), rail chỉ còn ~212dp: kết quả không giống máy thật.
- Bản đồ VietMap trên emulator cần 5–8 giây mới có ô nền; chụp sớm sẽ thấy nền đen.

## Lệnh trả về (bắt buộc sau mỗi phiên)
```sh
adb -s emulator-5554 shell wm size reset ; adb -s emulator-5554 shell wm density reset
adb -s emulator-5554 shell settings put system font_scale 1.0 ; adb -s emulator-5554 shell settings put system user_rotation 0
adb -s emulator-5554 shell settings put system accelerometer_rotation <giá trị đã ghi>
```

## Chưa làm
- `FitText` ở chữ 2.0 chỉ thêm "…" khi tràn; tab "Bạn bè" ở 320dp chữ 2.0 vẫn sát mũi tên và mất dấu chấm của "ạ". `PickerRingLabel` còn 16.sp cố định.
- Mã chết: `PhotoCard`, `EmojiBar`, `FriendSearchTabContent`, `ProvincePickerBottomSheet`, `PlaceholderScreen`.
- Composer chưa có bố cục ngang. Hồ sơ, Album, Tìm kiếm chưa hai cột. Push ở Expanded vẫn mở Chat toàn màn cạnh rail.
