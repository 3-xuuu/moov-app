# Phòng của bản đồ thế giới (plan GĐ3, C7)

Mỗi thế giới có một **gói cảnh**: danh sách phòng, mỗi phòng một ảnh nền (khung 360×540, dọc), vài đồ vật tách nền (PNG trong suốt, cạnh dài 128px) và một món sưu tầm giấu trong một đồ vật. Bộ máy ở `web/src/features/student/ui/map/rooms/`; gói cảnh khai ở `scenes.ts` (id phòng, nền, ảnh, đồ vật, chỗ đặt bài). Chủ dự án duyệt từng phòng trước khi đưa vào.

## Quy cách ảnh

- Phòng: 720×1080 (gấp đôi khung thiết kế), `.webp` chất lượng 80, kèm bản `-sm` 360×540. Đặt ở `web/public/site/rooms/<thế giới>/<id>.webp`.
- Đồ vật: PNG trong suốt, 256px, chuyển `.webp`. Mỗi phòng 3 đồ vật trang trí và 1 đồ vật giấu món sưu tầm (cùng phong cách, không khác biệt lộ liễu).
- Chừa vùng giữa-dưới trống cho đường đi và nút bài (các nút to 64px, sáu nút xếp zigzag từ dưới lên).
- Phong cách: minh hoạ 3D mềm, bảng màu theo `WORLD_MAP_THEME` của thế giới, không chữ trong ảnh, không nhân vật (nhân vật là avatar của em, đặt bằng mã).
- Tải: phòng chỉ tải ảnh khi gần màn hình; ảnh phòng đầu (cổng) ưu tiên, tổng ảnh khi mở bản đồ dưới 1,2MB (e2e `rooms.spec.ts` đo).

## Trạng thái ảnh (1/12)

Lâu Đài đã có **ảnh nền 8 phòng sinh bằng AI ở Figma** (file Moov App v3, các khung 438:2 đến 438:9 ở trang "Tài sản · Ảnh AI"; model gpt-image-2.5-flare, 1024×1536), nén thành `web/public/site/rooms/castle/<id>.webp` (720×1080) và `<id>-sm.webp` (360×540), tổng khoảng 550KB. CHỜ chủ dự án duyệt từng phòng; phòng nào chưa đạt thì sinh lại (cùng prompt ở bảng dưới, hoặc sửa prompt) và thay file ảnh cùng tên, không đổi mã. Đồ vật nhỏ trong phòng (đồng xu, ngôi sao, rương...) vẫn là icon 3D tạm: khi phòng có `art`, đồ vật trang trí tạm bị ẩn, chỉ còn đồ vật giấu món sưu tầm. Prompt đã dùng: "Vertical mobile game background, soft 3D storybook illustration, pastel purple, pink and mint palette ... The lower middle area is calm and uncluttered so game buttons can sit on top. No text, no characters, no people, no UI." kèm mô tả phòng ở cột "Gợi ý cho ảnh".

Ảnh gốc trên Figma tải về qua link hết hạn sau 7 ngày: bản gốc nằm trong file Figma, đã chép bản nén vào repo. Món sưu tầm đã có khoá cố định ở api (`Collectibles.CATALOG`); đổi tên món chỉ cần sửa `student.collectibles.items` ở `messages`.

## Lâu Đài Cổ Tích (`castle`) — 8 phòng, đã có gói cảnh

| # | id | Phòng | Gợi ý cho ảnh (prompt) | Món sưu tầm |
|---|----|-------|------------------------|-------------|
| 1 | `gate` | Cổng lâu đài | Cổng đá lớn vòng cung, cầu treo gỗ, hai tháp cờ, cỏ xanh, trời sáng | `castle-crown` Vương miện |
| 2 | `courtyard` | Sân trong | Sân lát đá tròn có đài phun nước, hàng rào hoa, cây trang trí | `castle-key` Chìa khoá vàng |
| 3 | `hall` | Đại sảnh | Sảnh cao, cột đá, thảm đỏ, đèn chùm, cửa sổ kính màu tím | `castle-throne` Mảnh ngai vàng |
| 4 | `library` | Thư viện phép thuật | Kệ sách tận trần, thang trượt, sách bay, đèn ma thuật xanh tím | `castle-book` Cuốn sách phép |
| 5 | `kitchen` | Bếp kẹo | Bếp lò kẹo, kệ bánh, kẹo mút khổng lồ, nồi sô-cô-la | `castle-candy` Viên kẹo thần |
| 6 | `garden` | Vườn cầu vồng | Vườn hoa, cầu vồng bắc ngang, bướm phát sáng, hồ nhỏ | `castle-rainbow` Viên đá cầu vồng |
| 7 | `tower` | Tháp chuông | Cầu thang xoắn lên đỉnh tháp, chuông lớn, trời hoàng hôn, mây | `castle-bell` Chuông bạc |
| 8 | `throne-room` | Phòng ngai vàng (đích) | Phòng cuối rực vàng, ngai vàng trên bục, bay đầy sao, ánh sáng từ trên | `castle-star` Ngôi sao cung điện |

## Bảy thế giới còn lại (đã có ảnh AI 1/12, chờ chủ dự án duyệt; món sưu tầm khoá `<thế giới>-1..8` theo thứ tự phòng)

Mỗi thế giới 8 phòng, phòng đầu là lối vào, phòng cuối là đích. Ảnh ở `web/public/site/rooms/<thế giới>/<tên>.webp` (+ `-sm`), tên tệp theo thứ tự phòng dưới đây (xem `artScene` trong `scenes.ts`); sinh lại ảnh thì thay file cùng tên. Thêm thế giới mới: thêm gói cảnh vào `SCENES`, khoá món vào `Collectibles.CATALOG` và i18n.

- **Vườn Trên Mây (`sky`)**: bãi cất cánh khinh khí cầu; đảo mây nhỏ; cầu vồng; vườn hoa bay; xưởng gió; tháp đồng hồ mây; đài quan sát sao; đảo thiên đường (đích).
- **Rừng Phiêu Lưu (`jungle`)**: bìa rừng; cầu dây; thác nước; hang đá; nhà trên cây; đầm sen; đền cổ; thung lũng kho báu (đích).
- **Đại Dương Xanh (`ocean`)**: bãi cát; rạn san hô; rừng tảo; xác tàu đắm; hang sứa phát sáng; thành phố sò; cung điện trai; ngai ngọc trai (đích).
- **Kim Tự Tháp Số (`pyramid`)**: lều đường sa mạc; ốc đảo; chợ cổ; hành lang chữ tượng hình; phòng gương; hầm xác ướp hiền lành; đài thiên văn; phòng kho báu (đích).
- **Trạm Vũ Trụ (`space`)**: bệ phóng; khoang tàu; vườn trọng lực; đài radar; mặt trăng; vành đai thiên thạch; tinh vân; trung tâm chỉ huy (đích).
- **Thành Phố Robot (`robot`)**: cổng nạp điện; xưởng lắp ráp; đường ray; phòng điều khiển; vườn bánh răng; tháp ăng-ten; phòng dữ liệu; lõi năng lượng (đích).
- **Vương Quốc Băng (`ice`)**: bờ băng; hang tinh thể; hồ đóng băng; làng tuyết; cầu băng; đài sao băng; lâu đài tuyết; phòng ngai băng (đích).
