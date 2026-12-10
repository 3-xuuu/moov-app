# Luồng test mua + học 3 khoá Moov App

Trung tâm: `future-education-group`
Host: https://future-education-group.app.moovpark.com

## 0. Chuẩn bị

- Tài khoản admin: `ceo.vptp@gmail.com` (OWNER).
- Email test nên dùng email thật mở được hộp thư. Gmail: `ceo.vptp+test1@gmail.com` vẫn vào hộp thư `ceo.vptp@gmail.com`.
- Trình duyệt test nên dùng cửa sổ riêng, giữ nguyên tab đơn mua đến hết luồng.
- Trang bán: https://future-education-group.app.moovpark.com/buy
- Quản trị đơn: https://future-education-group.app.moovpark.com/admin/shop
- Tài khoản nhận tiền: https://future-education-group.app.moovpark.com/admin/shop/payments

## 1. Tạo đơn không cần chuyển tiền thật

1. Mở `/buy`.
2. Chọn `Scratch Jr - Lập trình tư duy sáng tạo (6 tháng)` — 599.000đ.
3. Email phụ huynh: `ceo.vptp+test1@gmail.com`.
4. Tên của bé: `Bé Test`.
5. Cách thanh toán: `Chuyển khoản ngân hàng (VietQR)`.
6. Tick đồng ý điều khoản.
7. Bấm nút `Chuyển khoản 599.000đ`.

Kết quả: sang trang đơn mua, thấy mã QR, số tiền, nội dung chuyển khoản, mã đơn. **Không chuyển tiền.**

## 2. Giả lập đã nhận tiền

1. Mở `/admin/shop`.
2. Tìm đơn vừa tạo theo mã đơn hoặc email.
3. Bấm `Đã nhận tiền`.
4. Xác nhận `Đã nhận tiền`.

Hệ thống tạo mã kích hoạt và gửi email cho phụ huynh.

5. Quay lại tab đơn mua, tải lại trang.
6. Trạng thái đổi thành `Đã nhận được tiền`.
7. Thấy `Mã kích hoạt của bé`.

Nếu không thấy mã: bấm `Gửi lại mã` ở `/admin/shop`, hoặc mở email.

## 3. Kích hoạt và đăng nhập

1. Trên trang đơn, bấm `Kích hoạt cho bé`.
2. Hệ thống mở `/activate` với mã điền sẵn.
3. Đăng nhập bằng email phụ huynh ở trên.
4. Nhận mã OTP 6 số trong email, nhập vào.
5. Đồng ý điều khoản, bấm `Kích hoạt`.
6. Màn `Mở khoá thành công` hiện ra.
7. Bấm vào khoá để vào bản đồ.

Khoá có hạn 6 tháng, tính từ lúc kích hoạt.

## 4. Học vài bài đầu

1. Vào trang chủ app: https://future-education-group.app.moovpark.com/
2. Thẻ `Học tiếp` mở khoá Scratch Jr.
3. Bản đồ có 5 chặng, 24 bài.
4. Mở Bài 1: `Chuyến xe buýt đến trường`.
5. Làm 3 bài text:
   - `Lý thuyết`: đọc, bấm tiếp.
   - `Trắc nghiệm`: chọn đáp án.
   - `Điền từ`: gõ đáp án.
6. Làm bài dự án `Sân khấu Bé` bên dưới.
7. Làm tiếp Bài 2–5 để test tiến độ, XP, chuỗi ngày.

## 5. Test 3 dạng bài lập trình

### 5.1. Scratch Jr — `BLOCK_JR` / Sân khấu Bé

Bài 1 cần đạt:

- Ít nhất 1 nhân vật.
- Ít nhất 1 trang.
- Dùng khối: `onflag` (Cờ xanh), `forward` (đi sang phải), `hop` (nhảy), `right` (quay phải).
- Ít nhất 5 khối.

Cách test:

1. Mở bài dự án `Dự án: Chuyến xe buýt đến trường`.
2. Editor tải dự án mẫu: nền thành phố, xe buýt, bé.
3. Kéo khối:
   - `Khi bấm cờ xanh`
   - `Đi sang phải`
   - `Nhảy`
   - `Quay phải`
   - `Đi sang phải`
4. Bấm `Lưu`.
5. Xem bảng `Em cần làm được`: các tiêu chí phải chuyển `Đạt`.
6. Bấm `Nộp bài`.
7. Xem điểm/kết quả.

Lưu ý: điện thoại chỉ xem; dùng máy tính hoặc tablet để kéo khối. Nút `Tải bản của em về máy` tải file `.json` `moov-jr v1`, không phải `.sb3`.

### 5.2. Scratch 3.0 — `BLOCK_STAGE` / Sân khấu Khối

Bài 1 cần đạt:

- Sự kiện `event_whenflagclicked`.
- Khối `motion_glide`.
- Khối `looks_switchcostumeto`.
- Khối `looks_changeeffectby`.
- Ít nhất 8 khối.

Cách test:

1. Mở bài `Tên em biết nhảy múa`.
2. Editor TurboWarp tải file `.sb3` mẫu: nền + nhân vật.
3. Ghép 8 khối, ví dụ:
   - `Khi bấm cờ xanh`
   - `Glide 1 giây tới x: 0 y: 0`
   - `Đổi trang phục`
   - `Đổi hiệu ứng`
   - `Di chuyển 10 bước`
   - `Đợi 1 giây`
   - `Nói "Xin chào"`
   - `Đổi hiệu ứng` lần nữa
4. Bấm `Lưu`.
5. Kiểm tra bảng tiêu chí `Đạt`.
6. Bấm `Nộp bài`.
7. Bấm `Tải bản của em về` để lấy `.sb3` đã lưu.

### 5.3. MIT App Inventor — `APP_BUILDER` / Xưởng App

Bài 1 cần đạt:

- Có thành phần `Button`.
- Có thành phần `Label`.
- Có sự kiện `Button.Click`.
- Ít nhất 2 khối.

Cách test:

1. Mở bài `Danh thiếp số cá nhân`.
2. Editor Xưởng App tải giao diện mẫu: 2 nhãn, 1 nút, 1 nhãn số điện thoại.
3. Sang tab `Khối`.
4. Tạo sự kiện `Khi Button1.Click`.
5. Thêm lệnh `Đặt Label1.Text = "Xin chào"`.
6. Bấm `Lưu`.
7. Chạy thử app trong khung điện thoại.
8. Bấm `Nộp bài`.

Đây là Xưởng App của Moov, không phải MIT App Inventor thật. Không có file `.aia` trong luồng học.

## 6. File `.sb3` là gì

`.sb3` là file dự án Scratch 3. Nó là một file ZIP chứa:

- `project.json`: danh sách nhân vật, trang phục, âm thanh, khối lệnh.
- Các file hình/âm thanh mà dự án dùng.

Dùng trong khoá Scratch 3.0:

- Là **dự án mẫu** giáo viên gắn vào bài, học sinh mở ra làm tiếp.
- Là **file học sinh lưu** sau khi sửa trong Sân khấu Khối.
- Server không chạy `.sb3`; TurboWarp trong trình duyệt chạy.
- Server mở ZIP, đọc `project.json`, đếm sprite/opcode/khối để chấm rubric.

Cách xem thử:

1. Tải một file trong `output/moov-app-starters/stage/`.
2. Đổi đuôi `.sb3` thành `.zip`.
3. Giải nén, mở `project.json`.
4. Hoặc mở trực tiếp bằng Scratch/TurboWarp.

Các file `.aia` trong `output/moov-app-starters/aia/` chỉ là vỏ trống để mở bằng MIT App Inventor. Nền tảng Moov dùng JSON riêng, không đọc `.aia`.

## 7. Test thi thử, thi chứng chỉ, capstone

1. Vào khoá, mở `Phòng thi`.
2. `Thi thử 1`: 15 câu, đạt 70%, không giới hạn lần.
3. `Thi thử 2`: 15 câu.
4. `Thi chứng chỉ`: 20 câu, đạt 80%, tối đa 3 lần, chờ 24 giờ, cần xong 20 bài + 1 thi thử.
5. `Dự án tốt nghiệp`: làm dự án, lưu, nộp kèm mô tả ít nhất 10 ký tự.
6. Admin chấm tại `/admin/capstones`.
7. Đạt thi chứng chỉ + capstone được duyệt thì phụ huynh nhận chứng chỉ trong chế độ phụ huynh.
8. Kiểm tra trang xác thực: `https://app.moovpark.com/verify/<mã>`.

## 8. Học thử miễn phí

Hiện 4 gói đang bán chưa có gói `TRIAL`. Muốn test học thử:

1. Vào `/admin/shop/products`.
2. Tạo sản phẩm loại `Học thử`, giá 0, chọn 1 khoá, thời hạn 1 tháng.
3. Trang `/buy` hiện mục `Học thử miễn phí`.

Lưu ý: mã học thử hiện mở **cả khoá trong thời hạn gói**, không tự giới hạn 2 bài. Muốn đúng đặc tả “2 bài đầu” thì phải tạo một khoá học thử riêng hoặc bổ sung giới hạn bài.

## 9. Checklist kết quả

- [ ] `/buy` mở, thấy 4 gói.
- [ ] Tạo đơn BANK_QR thành công.
- [ ] Admin `Đã nhận tiền` tạo mã.
- [ ] Email nhận mã kích hoạt.
- [ ] Học sinh đăng nhập OTP, kích hoạt khoá.
- [ ] Vào được bản đồ 24 bài.
- [ ] Làm được bài text.
- [ ] Lưu + nộp được bài Jr.
- [ ] Lưu + nộp được bài `.sb3`.
- [ ] Lưu + nộp được bài App.
- [ ] Thi thử trả điểm.
- [ ] Capstone nộp + chấm được.
