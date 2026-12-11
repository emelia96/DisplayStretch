# Display Stretch (experimental LSPosed module)

**English** | [Tiếng Việt](#display-stretch-module-lsposed-thử-nghiệm)

Forces Android to stretch the picture to fill the whole panel instead of keeping the aspect ratio
when the resolution is changed, to compensate for replacement panels that make the picture look
distorted. Includes a settings screen to set the resolution right inside the app
(instead of `adb shell wm size`).

## Build

1. Open this folder in Android Studio (File > Open). If asked about the Gradle wrapper, choose to create a new one.
2. Build > Build APK(s), then install `app-debug.apk` on a rooted device with LSPosed.

## Usage

1. In LSPosed, enable the module and tick the **System Framework** scope, then reboot.
2. Open the Display Stretch app and grant root access when asked.
3. Enter the display area size (mm), tap **Calculate width**, then **Apply**.
   Or enter width × height (px) directly.
4. Tap **Keep this setting** within 15 seconds. If you don't, the device reverts to default automatically.

Quick check that the module is working: set a clearly off width (for example 900).
If the picture is stretched to fill the screen and icons look wider, it works. If there are still
black bars, check the log in LSPosed, filtered by `DisplayStretch`.

## Undo

- Tap **Reset to default** in the app, or run `adb shell wm size reset`.
- Disable the module in LSPosed, then reboot.

## Notes

The hook runs inside system_server. All errors in the hook are caught, but you should still
know in advance how to disable the module if the device won't boot (for example, disable
LSPosed via Magisk/KernelSU safe mode or via ADB).

---

# Display Stretch (module LSPosed thử nghiệm)

[English](#display-stretch-experimental-lsposed-module) | **Tiếng Việt**

Ép Android kéo hình đầy tấm màn thay vì giữ tỉ lệ khi đổi độ phân giải,
để bù tấm màn linh kiện làm hình bị méo. Có màn hình cài đặt để đặt
độ phân giải ngay trong app (thay cho `adb shell wm size`).

## Build

1. Mở thư mục này bằng Android Studio (File > Open). Nếu được hỏi về Gradle wrapper, chọn tạo mới.
2. Build > Build APK(s), rồi cài `app-debug.apk` lên máy đã root có LSPosed.

## Dùng

1. Trong LSPosed, bật module và tick phạm vi **System Framework**, rồi khởi động lại máy.
2. Mở app Display Stretch và cấp quyền root khi được hỏi.
3. Nhập số đo vùng hiển thị (mm), bấm **Tính chiều rộng**, rồi **Áp dụng**.
   Hoặc nhập thẳng rộng × cao (px).
4. Bấm **Giữ thiết lập này** trong 15 giây. Nếu không bấm, máy tự trả về mặc định.

Kiểm tra nhanh module có chạy không: đặt một chiều rộng lệch hẳn (ví dụ 900).
Hình kéo đầy màn, icon bè ngang là được. Nếu vẫn có viền đen, xem log trong
LSPosed, lọc theo `DisplayStretch`.

## Hoàn tác

- Bấm **Trả về mặc định** trong app, hoặc `adb shell wm size reset`.
- Tắt module trong LSPosed rồi khởi động lại.

## Lưu ý

Phần hook chạy trong system_server. Mọi lỗi trong hook đều được bắt lại, nhưng vẫn
nên biết trước cách tắt module khi máy không lên (ví dụ tắt LSPosed qua
Magisk/KernelSU ở chế độ an toàn hoặc qua ADB).
