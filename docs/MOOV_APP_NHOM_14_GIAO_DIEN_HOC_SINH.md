# Nhóm 14: Giao diện học sinh (map, làm bài, tuỳ chỉnh cho trung tâm)

> Lập 25/12/2026. Chủ dự án duyệt plan 25/12. Mockup: `docs/design/v8/70-giao-dien-hoc-sinh.html`.

## Đã chốt với chủ dự án (25/12)

- Map: nút mới to hơn, có số và tên bài; vẽ lại đủ 8 ảnh với đường uốn rộng; duyệt MỘT thế giới mẫu (Robot) trước.
- Nền cảnh sau thẻ câu hỏi ở cả bài học và phòng thi. Bài lập trình toàn màn hình giữ nguyên.
- Khung gợi ý ẩn, bấm mới mở, không tự bung sau câu sai.
- Trung tâm tuỳ chỉnh thêm: bộ giao diện sẵn, kiểu và màu nút map, bật tắt và sắp xếp trang chủ, menu, kiểu map, kiểu màn làm bài. Học sinh tự chọn hình nền.
- Không làm: kéo thả bố cục tự do; trung tâm tải ảnh nền làm bài riêng.
- Flyer chỉ là mẫu về cách bố trí. Ảnh, nhân vật, hình nút đều vẽ mới.

## Tiến độ

| Lát | Nội dung | Trạng thái |
|---|---|---|
| U1 | Nút bóng đèn, khung gợi ý ẩn tới khi bấm | Code xong 25/12 |
| U2 | Mockup và ảnh mẫu Robot | Mockup, nền làm bài và ảnh map mẫu Robot xong 25/12; chờ duyệt |
| U3 | Map: nút, bố cục, 8 ảnh mới | Chưa làm |
| U4 | Nền cảnh khi làm bài và thi, học sinh chọn nền | Chưa làm |
| U5 | Bộ giao diện sẵn, kiểu nút map (migration) | Chưa làm |
| U6 | Tab "Bố cục app" | Chưa làm |
| U7 | AGENTS.md, gen:api, kiểm lần cuối | Chưa làm |

## Điều phải giữ khi làm tiếp

- U1 (`student/ui/ai/HintToggle.tsx`): `LessonScreen` giữ trạng thái mở vì cột phải chỉ có khi khung mở; sang câu khác thì đóng. Sau lần mở đầu, đóng chỉ là ẩn, không gỡ `HintPanel` (lượt đang xin và đồng hồ chờ nằm trong đó).
- U3: không ghi đè ảnh map cũ. Trung tâm đã chép mẫu trỏ tới `<slug>/tile` với chấm cũ. Ảnh mới dùng khoá `<slug>/road`; khoá cũ giữ trong danh sách cho phép ở cả api và web.
- U3: Bầu Trời chuyển sang đường mòn thì mất đồ sưu tầm ẩn trên map; đồ em đã nhặt vẫn còn.
- U3: chủ dự án muốn nút theo bố cục của Flyer (25/12): số nằm trong đầu nhân vật, tên bài nằm trên tấm bảng liền bên dưới. Bản của Moov (`sign()` trong mockup v8) là đầu robot ôm bảng tên, vẽ mới bằng SVG; thế giới khác đổi đầu nhân vật, giữ bảng. Chữ trên bảng trắng, nền từ 4,5:1. Ba kiểu gọn (tròn, lục giác, phím vuông, `node()`) để trung tâm chọn ở U5.
- U3: bảng tên rộng nên ở điện thoại ảnh map phóng 1,25 lần rồi cắt hai mép, không thì bảng của hai bài kề nhau đè lên nhau.
- U5: `PUT /api/admin/branding` ghi đè toàn bộ. Hai trường nút map vắng là GIỮ NGUYÊN, chuỗi rỗng là về mặc định.

## Ảnh AI

- Mô hình `gpt-image-2.5-sunburst` qua ElevenLabs, kèm `mascot-wave` làm ảnh tham chiếu cho robot. Nền làm bài 1920×1088: 502 credit một ảnh.
- Tài khoản đang dùng là gói free: phải kiểm quyền dùng thương mại của gói trước khi đưa ảnh lên prod.
- Ảnh mẫu nền Robot: `docs/design/assets/scene-robot.jpg` (webp 129KB, bản nhỏ 49KB).
- Ảnh map: KHÔNG để AI tự vẽ đường. `web/scripts/trail-road-guide.mjs` vẽ khuôn đường và in 6 vị trí chấm; đưa khuôn cho AI vẽ cảnh quanh nó; `build-trail-tile.py` nối mép. Bảy thế giới còn lại dùng chung khuôn, nên chung một bộ chấm. Ảnh mẫu Robot lệch khuôn tối đa 1 px (đo ở 29 hàng); ảnh nào ra cũng phải đo lại.
- Ảnh map mẫu Robot vẽ qua CoDesign (IMG.LY), mô hình `openai/gpt-image-2.5-sunburst-edit`, 204 credit (tạm tính, 1 credit = 0,001 USD). Ảnh gốc: `docs/design/assets/trail-robot-road-goc.png`. ElevenLabs gói free lúc đó bận; Canva bị quản trị viên team tắt tạo ảnh.
