# Đề mẫu luyện Nói, Viết (Nhóm 15, lát P7)

**Trạng thái: CHƯA có giáo viên đọc lại, chưa có hình** (chỉ có 2 biểu đồ IELTS Academic).

26 đề, 140 câu, 13 mẫu x 2 đề. Toàn bộ tự viết; tên người, công ty, địa danh trong đề và mọi số liệu là giả định để luyện tập.

- `<TEMPLATE>-<n>.json`: `title` và `questions` theo đúng thứ tự câu của mẫu. `task` là chữ thay cho chỗ "[Chưa soạn]" (câu dẫn tiếng Anh do mẫu tự thêm); `requiredPoints` thành ý bắt buộc cho AI chấm nháp; `visualFacts` tả hình; `imageBrief` là yêu cầu vẽ hay tìm ảnh, không gửi lên hệ thống.
- `hinh/*.svg`: biểu đồ IELTS Academic Task 1.

## Danh sách đề

| Mẫu | Đề 1 | Đề 2 | Câu thiếu hình (mỗi đề) |
|---|---|---|---|
| MOVERS_WRITING | Một ngày ở công viên | Ở nhà | 1 đến 6 |
| FLYERS_WRITING | Chú chó con đi lạc | Bánh sinh nhật tặng bà | 1 (truyện 3 khung) |
| KET_WRITING | Hẹn chơi cầu lông | Trường mới | 2 (truyện 3 khung) |
| PET_WRITING | Bạn đến chơi, nơi thư giãn | Chuyến đi câu lạc bộ, học điều mới | không |
| IELTS_WRITING_ACADEMIC | Đi làm và giao thông | Nơi công cộng và thư viện | 1 (đã có SVG, đổi sang PNG) |
| IELTS_WRITING_GENERAL | Đồ để quên ở nhà trọ | Xin đổi giờ học | không |
| TOEIC_WRITING | Công sở và khách hàng | Đời sống công sở và thành phố | 1 đến 5 |
| MOVERS_SPEAKING | Công viên và quả bóng | Phòng ngủ và bông hoa | 1 (hai tranh A, B), 2 (truyện 4 khung) |
| FLYERS_SPEAKING | Hội thể thao, quyển sách | Bãi biển, vườn trường | 1 (hai tranh A, B), 2 (truyện 4 khung) |
| KET_SPEAKING | Gia đình, thời gian rảnh | Đi học, kỳ nghỉ | 5 |
| PET_SPEAKING | Quà chia tay | Giúp đỡ cộng đồng | 5 |
| IELTS_SPEAKING | Kỹ năng học ngoài trường | Được người khác giúp | không |
| TOEIC_SPEAKING | Tập thể dục, hội thảo | Bữa trưa, lịch công tác | 3, 4 |

Tổng 44 câu cần hình, trong đó 42 câu còn phải vẽ hoặc tìm ảnh. Ảnh phải có quyền sử dụng (tự vẽ, tự chụp hoặc kho ảnh cho phép), không logo, không lấy từ sách hay đề thi.

## Kiểm và đưa vào một trung tâm

Cần: api đã có Nhóm 15, một khoá và một chương ở dạng nháp, tài khoản giáo viên của trung tâm.

**Nên tạo một khoá riêng cho đề mẫu.** Đề còn thiếu hình sẽ chặn xuất bản cả khoá chứa nó.

1. `node scripts/de-mau.mjs check`
2. Đăng nhập Studio ở `https://<slug>.<tên-miền>`, chép cookie `moov_at` (DevTools, mục Application) vào một file ngoài repo. Cookie sống 15 phút và là chìa khoá đăng nhập: xoá file sau khi dùng.
3. Chạy thử, không gọi máy chủ, rồi chạy thật:

```bash
node scripts/de-mau.mjs apply --base https://<slug>.<tên-miền> --course <id> --module <id> --cookie-file <file> --dry-run
node scripts/de-mau.mjs apply --base https://<slug>.<tên-miền> --course <id> --module <id> --cookie-file <file>
```

Thêm `--only KET_WRITING-1` để chỉ tạo một đề. Script chỉ tạo bản nháp, không xuất bản. Chạy lại thì bỏ qua đề mà chương đã có bài cùng tên. Lỗi giữa chừng thì script in mã bài dở dang: xoá bài đó trong Studio rồi chạy lại.

Đã chạy thử trên máy chủ dev riêng ngày 26/12/2026: tạo đủ 26 đề. Chưa chạy trên prod.

## Việc giáo viên cần làm trước khi xuất bản

- Đọc lại toàn bộ tiếng Anh: ngữ pháp, độ khó đúng cấp, đề trả lời được trong số chữ và số giây của mẫu.
- Chuẩn bị hình theo `imageBrief`, tải vào đề của từng câu. Hình khác mô tả thì sửa mô tả tranh (`visualFacts`) cho khớp: AI chấm nháp và giáo viên dựa vào đó.
- Với bài tìm điểm khác nhau, đếm lại số điểm khác trên hình thật.
- TOEIC câu 8 đến 10: đối chiếu câu hỏi với bảng thông tin.
- IELTS Academic: đối chiếu số trên biểu đồ với mô tả số liệu.
- Xem thử từng đề như học sinh (bảng, xuống dòng, giờ) rồi mới xuất bản.
