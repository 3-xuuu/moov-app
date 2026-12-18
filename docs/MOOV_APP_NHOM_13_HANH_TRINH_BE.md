# Nhóm 13: Hành trình của bé (bản đồ đường mòn kiểu Flyer, bài dẫn chuyện, Bí kíp, xem lại bài)

> Cập nhật 17/12: T1 đến T4 xong, T5 xong mẫu dọc, T6 xong code (P2, P4, P5, P6), đã commit trên main. `gen:api` xong 17/12. Còn: P7 (nội dung 3 khoá), mẫu ngang cho 6 thế giới (hoãn). Bản nháp gốc (15/12): chưa viết code. Phần bản đồ thay thế plan cũ (`AdventureMap` mới): làm TRÊN world editor và rooms engine đã có, không viết lại.

## Chốt với chủ dự án (15/12)

- Bản đồ kiểu A (Flyer): MỘT ảnh "tile" mỗi thế giới, nhìn từ trên xuống, con đường vẽ sẵn trong ảnh, mép trên khớp mép dưới; lặp ảnh theo chiều dọc. Chấm bài do code đặt. Banner chặng dính ở trên.
- Trung tâm (bán phần mềm) tải ảnh riêng hoặc dùng ảnh mẫu của Moov, rồi đặt chấm bài. Chấm đặt THEO THỨ TỰ: chấm 1, 2, 3… trên một ảnh; hết chấm thì ảnh lặp lại. Một thế giới dùng được cho nhiều khoá.
- Giữ cả hai kiểu: kiểu mới `trail` thành mặc định cho mẫu mới; thế giới phòng (`rooms`) cũ chạy nguyên.
- Làm Kim Tự Tháp trước (Figma `gpt-image-2.5-sunburst`). Hướng đi từ trên xuống như Flyer. Ảnh tạm phóng 2048px bằng thuật toán thường; sau thay file bằng ảnh phóng AI không cần đổi code.
- Mockup đã duyệt: `output/moov-app-trail-map/mockup/` (artifact "Bản đồ Kim Tự Tháp").

## Hiện trạng (đã đọc code)

- Cảnh thế giới riêng `{rooms: [...]}` kiểm ở `WorldScenes.java` và `web/src/shared/worldScene.ts` (chung `cases.json`); lưu ở `center_worlds.draft_scene/published_scene` (jsonb ≤ 64 KB); ảnh ở `center_world_assets` (`kind` ROOM|STICKER, CHECK `ck_center_world_assets_kind`); `WorldArtProcessor` cắt ảnh phòng 2:3.
- Học sinh đọc cảnh qua `GET /api/student/worlds/{id}` (`CenterWorldReader`, `WorldScenes.view`); `CourseMap.tsx` dùng `RoomsPath` cho thế giới riêng ở mọi khổ, `WorldStage` ≥lg và `RoomsPath` dưới lg cho 8 mẫu Moov.
- `RoomsPath` đã có: khoá mềm, robot đi, đồ sưu tầm, tự cuộn tới phòng hiện tại, lazy load, giảm chuyển động. `placeLessons(modules, slotsPerRoom[])` đặt bài vào chỗ.
- Migration kế tiếp: V119.

## Thiết kế

### Dữ liệu cảnh (`kind`)

Cảnh có thêm trường `kind`: `"rooms"` (mặc định, thiếu là rooms: cảnh cũ không đổi) hoặc `"trail"`.

```json
{ "kind": "trail",
  "tile": { "art": {"moov":"trail/pyramid"} | {"asset":"<uuid>"}, "ratio": [1024, 1184],
            "sky": "#fcc15e", "pins": [[50,6],[48,30],...], "chest": [x,y] } }
```

- `pins`: 1 đến 12 điểm `[x%, y%]` (phần trăm của ảnh, 0 đến 100, một chữ số lẻ), THỨ TỰ là thứ tự bài. Bài thứ n dùng `pins[(n-1) % len]` ở tile thứ `floor((n-1)/len)`; mọi tile lặp lại cùng ảnh.
- Không còn rooms/objects/collectibles trong `trail` (bản đầu): đồ sưu tầm giữ ở rooms.
- `ratio` do api chuẩn hoá từ ảnh đã xử lý (không tin client). `sky` màu nền khi ảnh chưa tải và hai bên khi màn rộng hơn 1440px.
- `WorldScenes.normalize` rẽ nhánh theo `kind`; `view` đổi ảnh ra `{src, srcSm}`; chấm `WorldScenes`/`worldScene.ts`/`cases.json` thêm ca mẫu (cả hai bên). Cỡ cảnh trail rất nhỏ (<2 KB).

### Ảnh tile (`WorldArtProcessor.tile`, asset `kind = 'TILE'`)

- V119: nới `ck_center_world_assets_kind` thêm `TILE`; `url_sm` có cả ở TILE; thêm cột `ratio_w`, `ratio_h` (smallint).
- Tải lên PNG/JPEG, ≥ 720 rộng, tỉ lệ cao/rộng 0,8 đến 1,6; không cắt, chỉ thu về tối đa 2048 rộng; ra WebP q86 + bản nhỏ 512 rộng (giữ cách đặt key `center-worlds/<center>/<sha32>/tile.webp|tile-sm.webp`; WebP cần thư viện ghi: nếu JDK chưa có thì giữ JPEG q86, quyết ở lát T1).
- Làm liền mạch tự động (`SeamBlender`, hàm thuần): trộn 96 hàng cuối vào 96 hàng đầu bằng đường cong smoothstep rồi cắt đuôi (đúng cách đã làm cho Kim Tự Tháp, kết quả tốt khi hai đầu có đường cùng vị trí và bề rộng). Trả thêm `seamScore` (độ lệch trung bình hai mép) để editor cảnh báo "mép chưa khớp, nên sửa ảnh" khi cao.
- Hạn mức dùng lại `world.uploads_per_hour`, `world.max_assets_per_center`; Caddy `@world_upload` đã cho 5MB.

### Ảnh mẫu Moov

- `api/src/main/resources/worlds/trail-<slug>.json` + bản y hệt ở `web/.../rooms/templates/` (cùng test byte-identical); ảnh ở `web/public/site/trail/<slug>/tile.webp` + `tile-sm.webp`. `WorldTemplates` thêm `trailArt()` (danh sách cho phép) và `slugs` mẫu trail. Làm Kim Tự Tháp trước, 7 thế giới còn lại theo bộ ảnh Figma (mỗi thế giới 1 đến 2 lần gọi).

### Api

- `WorldScenes` (rẽ nhánh `kind`), `WorldArtProcessor.tile`, `WorldAdminService` (POST asset `tile`, tạo thế giới từ mẫu trail, nhân đôi/publish giữ nguyên), `CenterWorldReader/view`. Endpoint admin giữ nguyên; thêm `POST /api/admin/worlds/assets/tile`.
- `courses.world` vẫn là mẫu gốc (theme, đồ sưu tầm, hành tinh); thế giới trail gắn khoá như thế giới rooms (kiểm `base_world` như cũ).
- Không đổi snapshot khoá (cảnh không nằm trong snapshot).

### Student `TrailMap` (`web/src/features/student/ui/map/trail/`)

- Dùng khi `scene.kind === 'trail'` (thế giới riêng, và mẫu Moov trail làm mặc định). Thay `WorldStage` + `CoursePanel` cố định cho kiểu này; rooms vẫn dùng `RoomsPath`.
- `layoutTrail(lessons, pins, tiles)` (hàm thuần, có unit test): chấm bài, chấm Thử thách chặng, vị trí banner/milestone.
- `TrailMap`: nền `repeat-y`, `container-type:inline-size`, nút cỡ `clamp()` theo `cqi`, 4 trạng thái (khoá mềm, hiện tại, đang làm dở, xong + sao), robot, popover cạnh nút ≥640px / bottom sheet <640px (Esc, focus trap), banner chặng dính, nút "Về bài đang học", tự cuộn tới bài hiện tại, FAB "Hành trang" và "Dành cho ba mẹ" (thay panel khoá). Ảnh `<img>` lazy từng tile; tile của bài đang học ưu tiên. Giảm chuyển động tắt nhịp, cuộn mượt.
- Máy rộng >1440px: map dừng ở 1440px, hai mép mờ dần vào màu `sky` (đã chạy ổn ở mockup). Nút Hành trang, Ba mẹ làm đúng như mockup.
- Dùng lại: `placeLessons`, `nodeState` logic của `RoomsPath` (tách hàm thuần dùng chung), nhân vật robot, tiến độ, khoá mềm, `CapstoneCard`, `CoursePanel` (đưa vào sheet Hành trang).

### Editor (`/admin/worlds`)

- `WorldsScreen`: nút tạo "Bản đồ đường mòn" (mặc định) hoặc "Bản đồ phòng" (kiểu cũ).
- `TrailEditor` (mới, theo mockup tab "Trung tâm cắm chấm"): chọn ảnh mẫu Moov hoặc tải ảnh lên; chấm đánh số kéo bằng Pointer Events (đã có mẫu ở `RoomCanvasEditor`) + bàn phím (mũi tên 1%, Shift 5%); "+ Thêm chấm", "− Bớt chấm", "Rải đều theo đường" (lấy đường từ ảnh bằng dò màu đường: gợi ý, chủ trung tâm sửa tay); xem trước ghép 2 tile cạnh nhau để thấy chỗ nối; xem trước student map thu nhỏ; cảnh báo `seamScore`; hướng dẫn tải ảnh (đường thẳng đứng, ở giữa, cùng bề rộng hai mép, chừa cát hai đầu). Tự lưu nháp, xung đột version, xuất bản: dùng lại khung `WorldEditorScreen`.

## Thứ tự làm

| Lát | Nội dung | Kiểm |
|---|---|---|
| T0 | Duyệt plan này; chủ dự án quyết hai việc cuối trang | ⏸ |
| T1 | V119, `kind` trong `WorldScenes` + `worldScene.ts` + `cases.json`, `WorldArtProcessor.tile` + `SeamBlender` (+ test: ảnh mẫu, mép), endpoint asset tile; `gradlew test` | /code-review |
| T2 | Mẫu trail Kim Tự Tháp (ảnh phóng 2048, 2 file json), `WorldTemplates.trail`, byte-identical test | |
| T3 | Student `TrailMap` + `layoutTrail` + unit test; rẽ nhánh `CourseMap`; so với mockup; chụp 375/820/1440/1920 | /code-review | ✅ xong 15/12 (dd04d38) |
| T4 | Editor `TrailEditor` trên `/admin/worlds`; e2e (cắm chấm, lưu, publish, học sinh thấy) | /code-review | ✅ xong 15/12 (chưa chụp 1920; học sinh thấy: có ở trail-map.spec) |
| T5 | 7 mẫu trail còn lại (Figma, mỗi cái duyệt ảnh), mẫu thành mặc định cho khoá mới | 🔄 15/12: đủ 7 mẫu dọc (Rừng, Đại dương, Vũ trụ, Robot, Băng giá, Lâu đài công chúa tím; Kim Tự Tháp làm lại nhiều chi tiết hơn) + mẫu NGANG cho Kim Tự Tháp (`dir: "h"`, mỗi thế giới một hướng); khoá không gắn thế giới riêng dùng đường mòn mẫu của thế giới gốc (`builtinTrail`); bản đồ phòng chỉ còn ở thế giới riêng. Ngang cho 6 thế giới còn lại: hoãn (chủ dự án 15/12) |
| T6 | Phần còn lại của Nhóm 13 (intro, bài dẫn chuyện, Bí kíp, xem lại bài): giữ nguyên plan P2, P4–P6 đã duyệt, chỉ đổi chỗ gắn vào `TrailMap` | ✅ code xong 15/12, đã commit: P2 api `0f2899b` (`V120__kid_journey.sql`, snapshot 17, khối `SAY`/`STEP`/`phase`, `guide`, `LessonState`, `GET .../lessons/{l}/review`, đọc to và dịch cho chữ mới); P4, P5, P6 web `a63733f` (`features/activities/story/`, `StageBar`, `CourseIntro`, Bí kíp và bậc gợi ý, Studio hành trình, `LessonReviewScreen`); sửa tiếp `ebd5b32`, `fa597ff`, `cd6a3db` (xem AGENTS.md mục "Hành trình (Nhóm 13)"). `gen:api` xong 17/12 (`schema.d.ts` có `examRole`, `modulesTotal`). **Còn:** P7 nội dung 3 khoá. Kiểm khoá Scratch 3.0 cho bản global (17/12): chữ trung tính văn hoá, nhưng chưa có bản EN trên prod; bài học chỉ có khối `TEXT`, không có ảnh; 16/20 dự án mẫu `.sb3` có tên nhân vật tiếng Việt và mọi ảnh nền có chữ Việt vẽ cứng trong SVG; 141 chỗ tên khối dạng "tên Việt (tên Anh)" cần đối chiếu nhãn EN của Scratch sau khi dịch; đáp án FILL_BLANK cần biến thể EN; nhãn hiệu tên khoá chưa chốt |

Ghi chú 17/12: T5 ngang cho 6 thế giới còn lại vẫn hoãn.

Mỗi lát: lint, typecheck, i18n, test:unit, build, e2e (+ `gradlew test`), cập nhật AGENTS.md mục "Thế giới riêng", commit `main`, không push, không deploy.

## Rủi ro

- Ảnh AI khó ra đường khớp hai đầu: đã chứng minh được với prompt ép đường thẳng đứng ở hai mép (chi phí 2 lần Figma). Ảnh tải lên của trung tâm khác mép sẽ có `seamScore` cao: chỉ cảnh báo, không chặn.
- Ảnh 1024px hiện mềm ở 1440px: thay bằng ảnh 2048px (T2, đổi file).
- WebP ghi bằng JDK có thể chưa có: fallback JPEG q86 (nặng hơn ~2x, vẫn dưới 400 KB).
- Số bài một chặng lớn hơn số chấm: bài dồn lên tile kế tiếp, đường lặp đúng như Flyer; chặng quá dài không có điểm dừng: banner chặng vẫn dính nên không mất ngữ cảnh.
- Không còn đồ sưu tầm trên trail ở bản đầu (mất một niềm vui nhỏ): thêm sau nếu chủ dự án muốn (chấm ẩn theo thứ tự).

## Việc cần chủ dự án quyết

1. Duyệt cách làm trên (T1 đến T5), hay sửa.
2. (Đã xong) Hai commit `f318c92` và `8f0d0a6` đã nằm trong lịch sử main và đã push; không còn việc dọn.

## P7: khoá bán toàn cầu (làm từng khoá, bắt đầu từ Scratch 3.0)

Phạm vi hiện tại (chủ dự án chốt 17/12): chỉ tiếng Việt và tiếng Anh; các ngôn ngữ khác (Pháp, Trung...) bổ sung sau bằng cùng quy trình.

**Kiểm khoá Scratch 3.0 trên prod 17/12 (chỉ đọc):** 32 bài học, 342 hoạt động. Khoá khai `extra_languages = {en}` nhưng chưa có bản dịch nào (0 hoạt động, 0 bài học có bản `en`). 296 ảnh khác nhau (319 lượt dùng, `khung-N.M.png`) ở 30 bài, chú thích ảnh (alt) chỉ có tiếng Việt, khoảng 107 chú thích nói về phần giao diện (khối, bảng, thẻ, nút). Không có dự án mẫu `.sb3` (không `starterMediaId`). Chưa xem được ảnh thật (bucket riêng tư), nên chưa biết ảnh nào có chữ Việt.

**Chỗ chấm điểm và đáp án phụ thuộc chữ Việt:**
- Rubric hai bài đòi tên nhân vật bằng tiếng Việt: "Phim hoạt hình song ngữ" (`Mèo`, `Robot`) và "Thám hiểm hệ Mặt Trời" (`Tàu vũ trụ`, `Sao Mộc`): em học bản Anh đặt tên khác sẽ bị chấm sai.
- 47 câu điền chỗ trống có đáp án chữ Việt; 86 câu trắc nghiệm, xếp thứ tự, nối cặp nhắc tên khối bằng chữ Việt.

**Nguyên tắc:** tách phần không đổi theo ngôn ngữ khỏi phần đổi, máy sinh phần đổi; không chụp lại tay cho từng ngôn ngữ.
1. Ảnh cảnh chạy (không có chữ giao diện): dùng chung mọi ngôn ngữ; nhân vật và nền không có chữ trong ảnh.
2. Ảnh kịch bản, khối lệnh: thay bằng khối nội dung `SCRIPT` (danh sách opcode kèm giá trị) vẽ bằng bộ vẽ khối của Scratch theo ngôn ngữ người học (Sân khấu Khối đã có bản dịch khối nhiều ngôn ngữ). Thêm ngôn ngữ thì không thêm ảnh.
3. Ảnh giao diện (4 khu, thẻ Trang phục...): kịch bản Playwright tự chụp với `?lang=xx` theo một bảng khai báo (bài, bước, vùng cắt); thêm ngôn ngữ thì chạy lại lệnh.
4. Chữ và tên khối: mã `{{block:opcode}}` hiện đúng tên khối của ngôn ngữ người học (danh mục `student.learn.stage.opcode`), AI dịch không phải đoán tên khối.
5. Đáp án điền chỗ trống: ưu tiên số hay mã (không phụ thuộc ngôn ngữ); câu nào cần chữ thì bản dịch có đáp án riêng.
6. Rubric chỉ dùng điều kiện không phụ thuộc ngôn ngữ: opcode, sự kiện, số khối, số nhân vật.

**Quy trình thêm một ngôn ngữ:** bấm dịch AI cho khoá, chạy lệnh chụp ảnh giao diện, người bản ngữ (hay AI) rà một lượt, xuất bản.

**Tiến độ (17/12):**
- Xong: rubric `minSprites` (số nhân vật tối thiểu, đếm không so tên) cho Sân khấu Khối: api (`ActivityContent.Stage.Rubric`, `ActivityScorer`, `ActivityDelivery`, `HintContexts`; bài cũ thiếu trường đọc ra 0), Studio (ô "Số nhân vật tối thiểu"), màn học sinh (dòng "Có ít nhất N nhân vật"); test `ActivityScorerTest`, `StageIT`. Xong: mã `{{block:opcode}}` ở `RichText` (`features/activities/blockTokens.ts`, test `e2e/block-tokens.spec.ts`); chỉ ở chữ Markdown, KHÔNG dùng trong bài điền chỗ trống.
- Xong trên prod (17/12, Scratch 3.0, khoá v13 rồi v14): hai rubric đã đổi sang `minSprites` = 2; dịch AI cả khoá sang tiếng Anh (342 bài tập, 32 bài học, 5 chương; nâng tạm `ai.studio_course_max_activities` lên 400 rồi trả về 100) cộng bản dịch tay cho 31 bài AI bỏ qua; đã thống nhất tên khối và hiệu ứng theo Scratch 3 tiếng Anh (`when () key pressed`, `whirl`, `pixelate`, `space key`), sửa hai tên bài dịch sai.
- Lỗi tìm ra khi dịch: so khung bản dịch với bài gốc đã lưu báo lệch oan mọi bài Sân khấu Khối cũ (bài gốc thiếu `rubric.minSprites`, bản dịch qua bộ kiểm thì có), nên AI bỏ qua 26 bài dự án. Sửa ở `CourseTextService.normalizedBase` (test `CourseLanguagesIT`, commit 5996e11; chưa deploy). Trên prod đã lưu lại từng bài gốc (nội dung không đổi) để lách.
- Ảnh theo ngôn ngữ (17/12, commit 1fc909f và c24f11d, đã deploy): bản dịch được dùng ảnh riêng của chính trung tâm. `ActivitySkeletons` không so `mediaId` của khối `IMAGE` (audio và dự án mẫu vẫn phải giống hệt); `CourseTextService` kiểm ảnh là `IMAGE` của trung tâm chủ khoá (cả đường sửa tay lẫn AI dịch), ghi ảnh bản dịch vào `activity_media` (bản xuất bản gom, xoá media bị chặn; lưu bài gốc không làm mất liên kết); `ProjectTexts.overlay` ghép cả ảnh và chú thích của bài dự án. Scratch 3.0: 316 ảnh tiếng Anh đã tải lên (239 ảnh ghép khối dựng bằng editor `?lang=en` từ DSL đã dịch, 45 ảnh kết quả đổi chữ SVG, 32 ảnh giao diện chụp lại), gắn vào 123 bài, xuất bản v15. Chưa xem thử trên giao diện học sinh tiếng Anh. Quy trình thêm ngôn ngữ mới: dịch từ điển chuỗi, dựng lại ảnh bằng `lang=xx`, tải và gắn.
- Khoá Scratch Jr mới (18/12, chủ dự án chốt: làm khoá mới giống Scratch 3.0, nội dung cũ bỏ): nguồn ở `output/moov-app-viet-lai-giao-trinh-2026-12-15/` (`BUOC1-scratchjr.md` khung 24 bài đã duyệt, `BUOC2-scratchjr-chang1.md` xong). Ảnh làm KHÔNG CHỮ dùng chung mọi ngôn ngữ (khối của Sân khấu Bé chỉ có hình; chữ hướng dẫn nằm trong bài và chú thích ảnh nên dịch AI là đủ; ảnh buộc có chữ trên sân khấu thì làm bản vi và bản en, ngôn ngữ khác dùng bản en). Thứ tự: viết chặng 2 đến 4 (3 agent song song) → đề chứng chỉ và thi thử → tự kiểm → bộ chuyển md sang JSON nhập và dựng ảnh bằng Sân khấu Bé thật (`web/public/jr`, kiểu `test/run-check.cjs`) → dự án mẫu `.json` cho `BLOCK_JR` → nhập vào Studio THAY khoá Scratch Jr cũ (chủ dự án chốt 18/12; sao lưu cây khoá cũ trước khi ghi, như đã làm với Scratch 3.0) → dịch en.
- Scratch Jr 18/12 đã lên prod, xuất bản v6 (thay khoá cũ id 1fdd60f2…, sao lưu ở `output/moov-app-viet-lai-giao-trinh-2026-12-15/backup-prod-truoc-khi-ghi-de-scratchjr-2026-12-18/`): 5 chương, 36 bài và đề, 351 hoạt động; ảnh dựng bằng chính Sân khấu Bé (`anh-jr/render.mjs`, SPEC.md): 530 ảnh dùng chung, 115 ảnh tiếng Anh cho hình có chữ, 30 dự án mẫu `.moov-jr.json`; công cụ nhập `nhap/khoa_jr.py`; bản dịch en (AI và 2 trang dịch tay) kèm chú thích ảnh en. Còn mở: hình đánh dấu `needs-manual` (xem `anh-jr/specs/*/_manifest.json`), khoảng 24 mục `[CẦN KIỂM TRA]` cần chạy thật Sân khấu Bé (`BUOC4-scratchjr-bao-cao-tu-kiem-tra.md`), 23 câu "tìm và sửa lỗi" có phương án sai do máy viết cần giáo viên xem lại, chưa kiểm bằng giao diện học sinh.
- Chưa làm: đổi tên khối bằng chữ trong 86 câu hỏi và các bài nội dung sang mã `{{block:...}}` (cần sửa dữ liệu prod, và mã tên khối ở `PromptText`/đường chữ thường chưa hiện, chỉ `RichText`); khối `SCRIPT` (api, Studio, bộ vẽ); kịch bản chụp ảnh giao diện; phân loại 296 ảnh (cần xem ảnh); dịch AI cả khoá sang tiếng Anh và rà đáp án điền chỗ trống; hai khoá còn lại (Scratch Jr, App Inventor).

