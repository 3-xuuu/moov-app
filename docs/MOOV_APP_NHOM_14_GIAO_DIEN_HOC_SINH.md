# Nhóm 14: Giao diện học sinh (map, làm bài, tuỳ chỉnh cho trung tâm)

> Lập 25/12/2026. Chủ dự án duyệt plan 25/12. Mockup: `docs/design/v8/70-giao-dien-hoc-sinh.html`.

## Đã chốt với chủ dự án (25/12)

- Map: nút mới to hơn, có số và tên bài; Robot và Bầu Trời dùng ảnh mới đường uốn rộng, sáu thế giới còn lại giữ ảnh đang có (đổi 25/12: chủ dự án muốn tự làm, không tốn phí; trước đó định vẽ lại đủ 8). Nền làm bài dựng từ tranh đang có.
- Nền cảnh sau thẻ câu hỏi ở cả bài học và phòng thi. Bài lập trình toàn màn hình giữ nguyên.
- Khung gợi ý ẩn, bấm mới mở, không tự bung sau câu sai.
- Trung tâm tuỳ chỉnh thêm: bộ giao diện sẵn, kiểu và màu nút map, bật tắt và sắp xếp trang chủ, menu, kiểu map, kiểu màn làm bài. Học sinh tự chọn hình nền.
- Không làm: kéo thả bố cục tự do; trung tâm tải ảnh nền làm bài riêng.
- Flyer chỉ là mẫu về cách bố trí. Ảnh, nhân vật, hình nút đều vẽ mới.

## Tiến độ

| Lát | Nội dung | Trạng thái |
|---|---|---|
| U1 | Nút bóng đèn, khung gợi ý ẩn tới khi bấm | Code xong 25/12 |
| U2 | Mockup và ảnh mẫu Robot | Xong, chủ dự án duyệt 25/12 |
| U3 | Map: nút, bố cục, ảnh mới Robot và Bầu Trời | Xong 25/12, đã review và sửa |
| U4 | Nền cảnh khi làm bài và thi, học sinh chọn nền | Xong 25/12, đã review và sửa |
| U5 | Bộ giao diện sẵn, kiểu nút map (migration, từ V169: V168 đã dùng trên main) | Xong 25/12, đã review và sửa |
| U6 | Tab "Bố cục app": trang chủ, thanh dưới, menu, kiểu map, thẻ làm bài (`centers.app_layout`, luật chung ở `AppLayouts` và `shared/appLayout.ts`) | Xong 25/12, đã review |
| U7 | AGENTS.md, gen:api, kiểm lần cuối (test api đủ 200 lớp, e2e toàn bộ, sửa các e2e cũ kẹt ở truyện mở đầu) | Xong 25/12 |

## Điều phải giữ khi làm tiếp

- U1 (`student/ui/ai/HintToggle.tsx`): `LessonScreen` giữ trạng thái mở vì cột phải chỉ có khi khung mở; sang câu khác thì đóng. Sau lần mở đầu, đóng chỉ là ẩn, không gỡ `HintPanel` (lượt đang xin và đồng hồ chờ nằm trong đó).
- U3: không ghi đè ảnh map cũ. Trung tâm đã chép mẫu trỏ tới `<slug>/tile` với chấm cũ. Ảnh mới (Robot, Bầu Trời) dùng khoá `<slug>/road`; khoá cũ giữ trong danh sách cho phép ở cả api và web.
- U3: Bầu Trời chuyển sang đường mòn thì mất đồ sưu tầm ẩn trên map; đồ em đã nhặt vẫn còn.
- U3: chủ dự án muốn nút theo bố cục của Flyer (25/12): số nằm trong đầu nhân vật, tên bài nằm trên tấm bảng liền bên dưới. Bản của Moov (`sign()` trong mockup v8) là đầu robot ôm bảng tên, vẽ mới bằng SVG; thế giới khác đổi đầu nhân vật, giữ bảng. Chữ trên bảng trắng, nền từ 4,5:1. Ba kiểu gọn (tròn, lục giác, phím vuông, `node()`) để trung tâm chọn ở U5.
- U3: bảng tên rộng nên ở điện thoại ảnh map phóng 1,25 lần rồi cắt hai mép, không thì bảng của hai bài kề nhau đè lên nhau.
- U5: `PUT /api/admin/branding` ghi đè toàn bộ. Hai trường nút map vắng là GIỮ NGUYÊN, chuỗi rỗng là về mặc định.

## Ảnh AI

- Bầu Trời: `web/scripts/build-sky-trail.mjs` ghép từ đảo và robot có sẵn, dùng chung hình đường và bộ chấm với Robot. 0đ.
- Nền làm bài: `web/scripts/build-scene.py` làm mờ và phủ sáng `world-map-<slug>.webp`. Mỗi ảnh dưới 45KB, bản nhỏ dưới 22KB. 0đ.
- KHÔNG dùng ảnh tạo bằng ElevenLabs gói free: gói này không cho dùng thương mại, nâng gói sau cũng không gỡ được cho ảnh đã tạo. Ảnh nền Robot thử nghiệm đã bỏ khỏi repo hiện tại.
- Điều khoản CoDesign (IMG.LY, mục 5.1) cho dùng thương mại, không cần ghi nguồn. Tiền trừ vào số dư USD nạp trước.
- Ảnh map: KHÔNG để AI tự vẽ đường. `web/scripts/trail-road-guide.mjs` vẽ khuôn đường và in 6 vị trí chấm; đưa khuôn cho AI vẽ cảnh quanh nó; `build-trail-tile.py` nối mép. Thế giới nào sau này vẽ lại thì dùng chung khuôn, nên chung một bộ chấm. Ảnh mẫu Robot lệch khuôn tối đa 1 px (đo ở 29 hàng); ảnh nào ra cũng phải đo lại.
- Ảnh map mẫu Robot vẽ qua CoDesign (IMG.LY), mô hình `openai/gpt-image-2.5-sunburst-edit`, 204 credit (tạm tính, 1 credit = 0,001 USD). Ảnh gốc: `docs/design/assets/trail-robot-road-goc.png`. ElevenLabs gói free lúc đó bận; Canva bị quản trị viên team tắt tạo ảnh.
