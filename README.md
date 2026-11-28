# Display Stretch (module LSPosed thử nghiệm)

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
