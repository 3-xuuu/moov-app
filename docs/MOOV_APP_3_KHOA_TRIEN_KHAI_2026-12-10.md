# Ba khoá Moov App trên prod — trạng thái 10/12/2026

Trung tâm: `future-education-group` — https://future-education-group.app.moovpark.com

## Đã tạo và xuất bản

| Khoá | Course ID | Bản xuất bản | Cấu trúc |
|---|---|---|---|
| Lập trình tư duy sáng tạo với Scratch Jr | `1fdd60f2-1d1b-4ba9-b66e-f030eafaceb9` | v2 | 5 chặng / 24 bài / 131 bài tập |
| Lập trình Game & Hoạt hình với Scratch 3.0 | `1a39ac7e-b31d-466b-a027-c25d0c88791d` | v4 | 5 chặng / 24 bài / 131 bài tập |
| Lập trình Ứng dụng Di động với MIT App Inventor | `8db60e79-5408-453f-ac56-d7252e01d3f0` | v3 | 5 chặng / 24 bài / 131 bài tập |

Mỗi khoá đúng khung 20 + 2 + 1 + 1:

- 4 chặng × 5 dự án = 20 bài, mỗi bài có 3 bài tập AI (CONTENT, MCQ, FILL_BLANK) và 1 bài dự án (`BLOCK_JR`, `BLOCK_STAGE`, `APP_BUILDER`).
- Chặng 5 "Thi thử & Tốt nghiệp": Thi thử 1 (MOCK, 15 câu), Thi thử 2 (MOCK, 15 câu), Thi chứng chỉ (CERT, 20 câu), Dự án tốt nghiệp (đánh dấu `capstone`, có 1 bài dự án).
- Luật thi: MOCK đạt 70%, không giới hạn lần; CERT đạt 80%, tối đa 3 lần, chờ 24 giờ, cần xong 20 bài và đã nộp ít nhất 1 thi thử.
- Scratch Jr bật `readAloud` tự động vì có bài `BLOCK_JR`.

## Cửa hàng

| SKU | Loại | Giá bán | Giá niêm yết | Hạn | Khoá |
|---|---|---|---|---|---|
| `SCRATCHJR-6M` | SINGLE | 599.000đ | 999.000đ | 6 tháng | Scratch Jr |
| `SCRATCH3-6M` | SINGLE | 599.000đ | 999.000đ | 6 tháng | Scratch 3.0 |
| `APPINV-6M` | SINGLE | 599.000đ | 999.000đ | 6 tháng | App Inventor |
| `COMBO3-12M` | COMBO | 1.650.000đ | 2.997.000đ | 12 tháng | cả 3 khoá |

Sản phẩm đang bật, trang bán công khai đã trả 4 sản phẩm.

## Việc còn lại trước khi coi là bán được

1. **Bản dịch tiếng Anh**: nội dung hiện chỉ có tiếng Việt (`languages = [vi]`). Job AI dịch tính vào hạn mức 3 job/ngày của trung tâm; hôm nay đã dùng đủ 3 slot để tạo 3 khoá. Cần chạy `POST /api/admin/ai/translate` với `{courseId, targetLanguage: "en"}` cho từng khoá (mỗi khoá 1 job, 1 ngày/lượt) rồi `apply`, hoặc nâng `ai.studio_course_jobs_per_day`.
2. **Dự án mẫu**: đã gắn 20 dự án Jr, 20 dự án Scratch 3.0, 20 giao diện App và 12 media mẫu (xem `output/moov-app-starters/`). Hình là placeholder hình học, cần đội nội dung thay tranh thật; `.aia` chỉ là vỏ trống vì nền tảng dùng JSON riêng.
3. **Rà nội dung máy sinh**: 60 bài text/khoá đã được kiểm bằng script (không còn chữ Hán, không còn mã opcode thô ở khoá Scratch 3.0), nhưng vẫn cần giáo viên đọc lại nhất là câu hỏi thi.
4. **Âm thanh đọc to cho Scratch Jr**: cờ `readAloud` đã bật; audio TTS dựng sau khi xuất bản theo `ReadAloudText`.
5. **Nhãn hiệu**: tên khoá/sản phẩm đang dùng "Scratch Jr", "Scratch 3.0", "MIT App Inventor" theo đặc tả. Kế hoạch Nhóm 11 từng chốt chỉ dùng tên Moov khi chưa có ý kiến luật sư; cần chốt lại trước khi quảng cáo rộng.
6. **Thi thử/chứng chỉ**: câu hỏi đang soạn theo mẫu bám sát 20 dự án, cần giáo viên duyệt ngân hàng câu và có thể bổ sung luật bốc đề (`examDraw`).

## Đường dẫn quản trị

- Khoá: `/admin/courses/<courseId>`
- Duyệt dự án tốt nghiệp: `/admin/capstones`
- Chứng chỉ: `/admin/certificates`
- Cửa hàng: `/admin/shop`
