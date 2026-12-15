# Nhóm 13: Hành trình của bé (bản đồ cuộn dọc, bài dẫn chuyện, Bí kíp, xem lại bài)

Chủ dự án duyệt plan 15/12/2026. Bản đầy đủ: `~/.claude-partner/plans/encapsulated-bubbling-valiant.md`. Mockup: `docs/design/v7/60-hanh-trinh-be.html` (9 khung V7-01 đến V7-09, dựng bằng `docs/design/tools/build.py`, chụp bằng `shot.mjs`).

## Chốt với chủ dự án (15/12)

- Viết lại nội dung dẫn chuyện cho cả 3 khoá (Scratch Jr, Scratch 3.0, App Inventor).
- Khoá node: khoá mềm ở web, server không đổi.
- Ảnh nền chặng: AI tạo, chủ dự án duyệt phong cách trước khi làm hàng loạt.
- Truyện mở đầu: theo từng khoá, soạn ở Studio; khoá chưa có thì dùng truyện chung của thế giới.

## Tiến độ

| Phase | Việc | Trạng thái |
|---|---|---|
| G0 | Bug Jr tablet: gốc là cổng sửa chỉ xét bề ngang >= 768 (`jr/jrDevice.ts`), thẻ báo theo máy, thẻ rỗng, parser đọc to, thẻ Thế giới lưới từ 640px, 3 khổ Playwright tablet | Xong (f318c92). Chưa đo trình soạn ScratchJr ở 744/600 px dọc; iPad Safari thật chưa kiểm |
| P1 | Mockup v7 | Xong, chờ chủ dự án duyệt. Ảnh nền AI mẫu chưa làm (cần đăng nhập IMG.LY); mockup dùng `map-desert.jpg` làm chỗ giữ |
| P2 | API: V119, snapshot 17, SAY/STEP/phase, `guide`, `LessonState` mới, endpoint review | Chưa |
| P3 | Bản đồ cuộn dọc | Chưa |
| P4 | Truyện mở đầu, cảnh truyện, zoom vào bài | Chưa |
| P5 | Bí kíp + bậc gợi ý, Studio | Chưa |
| P6 | Xem lại bài | Chưa |
| P7 | Nội dung 3 khoá + ảnh nền; xuất bản prod (hỏi trước) | Chưa |

## Việc cần chủ dự án quyết ở P1

1. Duyệt bố cục mockup (bản đồ 3 khổ, popup neo cạnh node, bottom sheet, Hành trang, Dành cho ba mẹ, truyện, Bí kíp, xem lại).
2. Duyệt phong cách ảnh nền AI (sẽ tạo sau khi đăng nhập IMG.LY).
3. Xác nhận thời lượng khoá (tuần) để hiện trên thẻ Thế giới.
