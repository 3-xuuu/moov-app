# Nhóm 10 — Lập trình sáng tạo: ScratchJr, nâng cấp Sân khấu Khối và Xưởng App

## Context

Sếp hỏi 8/12: ScratchJr, Scratch, App Inventor đã vào moov-app hết chưa, và nên nâng cấp gì.

Hiện trạng (kiểm code + `moov-app/AGENTS.md`):

| Công cụ gốc | Trong moov-app | Trạng thái | Còn thiếu |
|---|---|---|---|
| Scratch | `BLOCK_STAGE` "Sân khấu Khối" (TurboWarp tự host, iframe cách ly, V88, Nhóm 9 S1–S4) | Xong, đã commit | Điện thoại chỉ chơi được. Chỉ có extension pen và music. Chưa có trưng bày, remix, link chơi trên điện thoại |
| App Inventor | `APP_BUILDER` "Xưởng App" (B28, V73) + xuất bản PWA (V86) | Xong | Chỉ có 9 thành phần (`model.ts:6`). Chỉ có `Screen1`. Không có khối thủ tục, TinyDB, Canvas/Sprite, Notifier, đọc chữ thành tiếng |
| ScratchJr | Không có | **Chưa có** | `CODE_GRID` (Robot) chỉ là giải mê cung bằng Blockly có chữ. Không có khối icon cho bé chưa biết đọc, không tự tạo nhân vật hay trang |

Sếp chốt 8/12:
- ScratchJr: port bản gốc (BSD-3), tự host giống TurboWarp. Phải qua spike S0-Jr trước.
- Làm cả 4 hướng: Xưởng App mở rộng, Phòng trưng bày + remix, Lộ trình + xem code chữ, AI gợi ý cho dự án mở.

Cách chạy: từng lát theo [[slice-review-fix-commit]]: xong lát thì `/code-review`, sửa hết, kiểm lại, commit (không push). Đề xuất làm sau B29/U21, sếp chốt thứ tự.

## Thứ tự lát

S0-Jr (spike ScratchJr, là cổng) chạy song song với A1, A2 → L1 → A3, A4 → J0 (bộ hình) song song J1 (chỉ làm nếu S0-Jr đạt) → kiểm máy thật (iPad Safari, tablet Android, chạm, offline) → J2 → J3 → G1–G3 → H1, H2.

---

## S0-Jr. Spike port ScratchJr (cổng)

Mục tiêu: chứng minh trình soạn ScratchJr gốc chạy được trên web trong iframe cách ly.

- Tạo `moov-app/tools/jr-build/` theo mẫu `tools/stage-build/` (`build.sh`, `patches/`, `files/`, `README.md`). Clone `scratchfoundation/scratchjr` ở một commit ghim.
- Mã gốc gọi native qua lớp `OS` (`src/tablet/OS.js` → iOS/Android): SQLite, đọc ghi file, phát và thu âm, camera. Viết lớp shim web thay lớp này:
  - DB: giữ JSON trong bộ nhớ, nạp và lưu qua `postMessage` với trang cha (cùng cách `moov.jsx` và `moov-paper-loader.js` của Sân khấu Khối).
  - Âm thanh: phát bằng WebAudio, thu bằng MediaRecorder (có thể tắt thu âm ở bản đầu).
  - Camera: tắt ở bản đầu.
  - Tham khảo bản port Electron ScratchJr-Desktop (cùng giấy phép BSD), vì nó đã làm shim cho lớp `OS`.
- Kiểm giấy phép: mã nguồn là BSD-3. **Hình nhân vật và nền phải kiểm riêng.** Không rõ giấy phép thì thay bằng hình của Moov. Không dùng tên và logo "ScratchJr" ở nơi người dùng thấy (tên tạm "Sân khấu Bé").
- Đạt khi: soạn, chạy, lưu và nạp lại được trên Chrome máy tính, iPad Safari và máy tính bảng Android (máy Nokia qua adb). Bundle gzip dưới khoảng 5 MB. Chạy được offline khi đã cache.
- Kết quả: báo cáo ngắn gồm việc đã làm, vấn đề gặp và ước lượng J1–J3. Gửi sếp quyết. Nếu không đạt thì đề xuất tự làm "Khối Bé" (scratch-blocks chế độ ngang + bộ chạy riêng).

## J. "Sân khấu Bé" (loại bài `BLOCK_JR`) — chỉ làm khi S0-Jr đạt

- **J0 bộ hình**: repo ScratchJr chỉ kèm 1 nhân vật và 1 nền, nên cần bộ SVG nhân vật, nền và âm thanh riêng của Moov trước khi học sinh dùng (nguồn chưa chốt).

Làm giống hệt Sân khấu Khối, chỉ đổi định dạng dự án.

- **J1 api**: thêm `ActivityType.BLOCK_JR` và `ActivityContent.Jr` (đề, dự án mẫu, rubric: số nhân vật, số trang tối thiểu, khối bắt buộc như `onflag`, `forward`, `message`, số khối tối thiểu). Migration V90 (V89 đã dùng cho L2) thêm bảng `jr_projects` theo mẫu `stage_projects`. Validator dự án: danh sách trắng opcode, trần số tài sản và dung lượng. Đọc `facts` lúc lưu, chấm qua `learning.ProjectAttempts.submit` (cùng luồng `StageProjectController`). Snapshot `schema: 14`.
- **J2 web**: `features/activities/jr/` gồm Editor (iframe sandbox) và Player, ưu tiên máy tính bảng. Điện thoại soạn được hay chỉ chơi thì theo kết quả S0-Jr. Ghim gói bằng `jr.lock.json` và chép gói theo mẫu `web/stage.lock.json` và `scripts/copy-stage.mjs`.
- **J3 Studio + giáo viên**: soạn bài trong Studio, giáo viên xem bài làm, trang giấy phép BSD (mẫu `StageLicense.tsx`), cache `/jr/`.

## A. Xưởng App mở rộng

Các file chính: `web/src/features/workshop/{model.ts,blocks.ts,interpreter.ts,Designer.tsx,RunnerView.tsx,BlocksWorkspace.tsx}` và `api/.../workshop/internal/AppProjects.java` (kiểm và dựng lại dự án). Dự án cũ phải đọc được, không cần migrate dữ liệu: bộ đọc tự coi `design` cũ là một màn `Screen1`.

- **A1 Nhiều màn hình**: thêm `design.screens[]` (tối đa 5 màn), khối `open_screen` và `close_screen`, Designer có tab chọn màn. Bản xuất bản (`app_publications`) chụp cả các màn.
- **A2 Khối thủ tục và thành phần mới**: khối `proc_def` và `proc_call` (có tham số, tối đa 3). Thêm Notifier (báo, hỏi chọn), Slider, CheckBox, TextToSpeech (Web Speech API, giọng vi-VN, máy không hỗ trợ thì cảnh báo).
- **A3 TinyDB**: lưu khoá-giá trị bằng `localStorage`, tách theo dự án (khi chạy thử) và theo publication (app đã cài). Đặt trần dung lượng.
- **A4 Canvas, ImageSprite, Ball** để làm game: vẽ, kéo, sự kiện chạm, va chạm, chạm cạnh; thuộc tính hướng và tốc độ. Chuyển đồng hồ 100 ms sang `requestAnimationFrame` cho sprite, giữ trần bước mỗi sự kiện.
- Rubric (`requiredComponents`, `requiredEvents`) tự nhận loại mới. Prompt sinh bài APP_BUILDER phía ai-service do bên AI làm: ghi vào plan mục 7.

## L. Lộ trình + xem code chữ

- **L1 "Xem code"**: hàm thuần `toJavaScript(project)` và `toPython(project)` sinh từ cây khối trong `model.ts`, chỉ đọc, có tô màu. Thêm nút "Xem code" ở Xưởng App và Robot (`robotBlocks.ts` `toProgram`). Có golden test cho từng loại khối.
- **L2 Lộ trình**: khoá mẫu "Lập trình 5–14" trong Kho Moov theo thứ tự Sân khấu Bé → Robot → Sân khấu Khối → Xưởng App → `CODE_TEXT`. Thêm huy hiệu "cấp lập trình" khi xong mỗi chặng (dùng `student_badges`). Phần nội dung khoá cần người soạn, code chỉ làm khung.

## G. Phòng trưng bày + remix

- **G1 api**: bảng `showcase_items` gồm loại (STAGE, APP, JR), bản chụp dự án (cùng cách chụp của `app_publications`), học sinh, trung tâm, trạng thái `PENDING`, `APPROVED` hay `HIDDEN`, và số lượt thích. Giáo viên duyệt trước khi hiện. Chỉ hiện trong cùng trung tâm. Tên hiện dạng "Tên + chữ đầu họ". Không có bình luận chữ tự do, chỉ có emoji (an toàn trẻ em). Có nút báo cáo.
- **G2 web**: màn trưng bày cho học sinh, màn duyệt cho giáo viên. Thêm link chơi Sân khấu Khối trên điện thoại (trang chỉ có player, PWA) theo mẫu `PublishDialog` và `app_publications`.
- **G3 Remix**: chép bản chụp thành "dự án tự do" của em (không chấm, tối đa N dự án mỗi em, setting), ghi "Remix từ dự án của X". Làm ở V92 (`free_projects`): chỉ xem và chạy thử, sửa dự án tự do là việc sau (G3b).

## H. AI gợi ý cho dự án mở

- **H1**: endpoint gợi ý cho `BLOCK_STAGE`, `APP_BUILDER`, `BLOCK_JR`.
  - Phần tất định chạy ở server, miễn phí, không cần AI: so `facts` với rubric rồi báo còn thiếu gì (ví dụ "Còn thiếu sự kiện Button.Click").
  - Phần AI: lời gợi ý từng bước, đi qua `AiPipeline` (công tắc `ai.hint_enabled`, trừ credit), hiện trong khung "Gợi ý từng bước" sẵn có. Chỉ gửi rubric và tóm tắt khối, không gửi file dự án.
  - Cần bên ai-service thêm loại prompt: ghi vào plan mục 7.
- **H2**: giữ 10 bản lưu gần nhất của mỗi dự án (bảng lịch sử, dọn bằng purger). Giáo viên xem dòng thời gian các bản lưu và mở lại một bản bất kỳ.

## Cần sếp xác nhận (ghi vào plan GĐ3 mục 8)

1. Tên sản phẩm: "Sân khấu Bé" (tạm).
2. Điện thoại có được soạn Sân khấu Bé không, hay chỉ chơi (chốt sau S0-Jr).
3. Trưng bày chỉ trong trung tâm và giáo viên duyệt trước (mặc định đề xuất).
4. Số dự án tự do mỗi em (mặc định 10).
5. Thứ tự Nhóm 10 so với B29/U21.

## Tài liệu cần cập nhật

`moov-app/AGENTS.md` (mục mới "Sân khấu Bé", cập nhật "Xưởng App", "Sân khấu Khối"), `docs/MOOV_APP_GIAI_DOAN_3_PLAN.md` (thêm mục 4.11 Nhóm 10, Tiến độ, mục 7 và mục 8), `docs/MOOV_APP_LAP_TRINH_FILE_THAM_CHIEU.md`.

## Kiểm tra

- Api: test mới theo mẫu sẵn có: `AppProjectsTest` và `WorkshopIT` (nhiều màn, thủ tục, thành phần mới, đọc dự án cũ), `JrProjectIT` (kiểm file, facts, chấm, 409 khi chưa lưu), `ShowcaseIT` (duyệt, ranh giới trung tâm, remix), test gợi ý tất định. Chạy `ModularityTests`. Chạy `npm run gen:api` khi đổi DTO.
- Web: `npm run lint`, `typecheck`. E2e: `app-builder.spec.ts` (thêm màn, thủ tục, TinyDB, game Ball), `stage.spec.ts`, `jr.spec.ts` (cỡ máy tính và máy tính bảng), `showcase.spec.ts`. Golden test cho `toJavaScript` và `toPython`.
- Kiểm tay: iPad Safari và Android (adb Nokia, xem [[adb-text-input-adb-keyboard]]) cho Sân khấu Bé và PWA. Chụp bằng Playwright theo viewport theo [[local-ui-visual-check]].
- Mỗi lát: `/code-review`, sửa hết, kiểm lại, commit (không push).
