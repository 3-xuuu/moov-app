# Yêu cầu cho moovpark-ai-service: sinh bài, gợi ý (hint), TTS, Buddy, chấm phát âm và lỗi cần sửa

Ngày 10/12/2026, cập nhật 12/12/2026 (thêm mục 8, 9, 10 và bảng tổng hợp). Người gửi: nhóm moov-app. Người nhận: dev `moovpark-ai-service`.

Tài liệu này gồm: bảng tổng hợp mọi việc cần ai-service (ngay dưới), việc mới cần làm (mục 2, 3, 7, 8, 9, 10), lỗi tìm thấy khi review logic hiện tại (mục 4), thứ tự làm (mục 5) và danh sách nghiệm thu (mục 6). Mọi cấu trúc dữ liệu bên dưới lấy từ code của moov-app (`ActivityContent.java`, `ActivityScorer.java`, `HintContexts.java`, `HttpAiGateway.java`, `JrInspector.java`, `Sb3Inspector.java`), nên dev ai-service làm theo là khớp, không cần hỏi lại.

## 0. Bảng tổng hợp: mọi việc moov-app đang chờ ai-service

Trạng thái kiểm trên `main` của `moovpark-ai-service` ngày 12/12 (commit mới nhất `70aa3c5`). Cột "Chặn" ghi tính năng nào của moov-app đang TẮT hay chạy bản giả vì thiếu việc này.

| # | Việc | Mục | Ưu tiên | Chặn (công tắc ở moov-app) |
|---|---|---|---|---|
| 1 | Sinh bài `BLOCK_STAGE` và `BLOCK_JR` | 2 | Cao | Studio không cho AI sinh hai loại này |
| 2 | Gợi ý bài dự án (`APP_BUILDER`, `BLOCK_STAGE`, `BLOCK_JR`) | 3.1 | Cao | `ai.project_hint_enabled` (tắt) |
| 3 | Gợi ý MATCH và ORDER | 3.2 | Cao | moov-app tắt hint hai loại này từ 26/11 |
| 4 | **TTS**: `POST /api/moov-app/tts` | 8.1 | Cao (bán 3 khoá) | Đọc to cho Scratch Jr (`read_aloud`), extension `text2speech` (`ai.stage_speech_enabled`, tắt) |
| 5 | **AI Coding Buddy**: `POST /api/moov-app/code/buddy` | 8.2 | Cao (bán 3 khoá) | `ai.buddy_enabled` (tắt), gói bán có kèm Buddy. **17/12: ai-service ĐÃ có endpoint (từ 12/12), còn thử thật từ moov-app** |
| 6 | **Chấm phát âm**: thống nhất hợp đồng | 9 | Cao (luyện nói) | `ai.pronunciation_enabled` (tắt); nhiệm vụ "luyện nói" |
| 7 | Dịch bài dự án `BLOCK_STAGE`, `BLOCK_JR` (`activities/translate`) | 8.3 | Trung bình | Dịch khoá sang ngôn ngữ khác: hai loại này giữ bản gốc |
| 8 | Dịch câu ngắn cho `translate` của Sân khấu Khối và khối `Translator` của Xưởng App | 8.4 | Trung bình (đã có endpoint, chỉ cần kiểm) | `ai.stage_translate_enabled` (tắt) |
| 9 | Sinh câu thi theo độ khó (`difficulty`, `avoid`) | 7 | Trung bình | Không chặn: moov-app tự xử lý bằng chỉ dẫn |
| 10 | Gợi ý PASSAGE, DIALOGUE | 3.3, 3.4 | Trung bình, thấp | Hint các loại này tắt |
| 11 | Đọc ảnh chụp khối lệnh cho Buddy | 8.2 (cuối mục) | Thấp, làm sau cùng | `ai.buddy_image_enabled` (tắt) |
| 12 | Lời nhận xét Parent Pulse theo ngôn ngữ phụ huynh | 10 | Tuỳ chọn | Không chặn: dùng mẫu cố định |
| 13 | Lỗi L1 tới L7 | 4 | L1, L7 làm trước | L1 làm hỏng sinh bài loại nặng |
| 14 | `code/debug` (`CODE_TEXT`): ai-service ĐÃ có endpoint | 10 | Chỉ cần kiểm | `ai.code_debug_enabled` (tắt, moov-app bật sau khi ai-service xác nhận) |

Đã có trên `main` của ai-service (moov-app chưa kiểm lại từng cái trên môi trường prod), KHÔNG cần làm lại: `activities/generate` (14 loại), `activities/translate` (14 loại), `texts/translate`, `sources/extract`, `courses/outline`, `activities/hint` (MCQ, FILL_BLANK, NUMERIC), `code/debug`.

## 1. Hiện trạng đã đối chiếu

moov-app có 16 loại bài. Bảng dưới là loại nào ai-service làm được, loại nào còn thiếu.

| Loại bài | ai-service sinh | ai-service dịch | ai-service hint | Ghi chú |
|---|---|---|---|---|
| MCQ, FILL_BLANK | có | có | có | |
| NUMERIC | có | có | có | |
| MATCH, ORDER | có | có | THIẾU | moov-app tắt hint từ 26/11 vì ai-service chưa làm |
| FLASHCARD, CONTENT | có | có | không cần | không chấm đúng sai |
| DIALOGUE | có | có | THIẾU (ưu tiên thấp) | |
| PASSAGE | có | có | THIẾU | |
| WRITING, SPEAKING | có | có | không cần | không chấm đúng sai tự động |
| CODE_GRID | có | không | không cần AI | app đã báo lỗi theo kết quả chạy |
| CODE_TEXT | có | không | không cần | đã có `POST /api/moov-app/code/debug` |
| APP_BUILDER | có | không | THIẾU | moov-app đã gửi sẵn dữ liệu, đang tắt bằng cờ |
| BLOCK_STAGE (Sân khấu Khối) | THIẾU | không | THIẾU | cùng cờ tắt |
| BLOCK_JR (Sân khấu Bé) | THIẾU | không | THIẾU | cùng cờ tắt |

Chi tiết cần biết:

- `SUPPORTED_TYPES` ở `src/evaluation/activity-generate.ts:28` có 14 loại, không có `BLOCK_STAGE` và `BLOCK_JR`. Hai loại này là loại bài mới của Nhóm 9 và Nhóm 10 (Sân khấu Khối dùng TurboWarp, Sân khấu Bé dùng ScratchJr), tới giờ chưa có AI sinh.
- Hint chỉ chạy cho 3 loại: `HINT_TYPES` ở `src/evaluation/hint.ts`.
- moov-app đã sẵn sàng gửi hint cho bài dự án (`APP_BUILDER`, `BLOCK_STAGE`, `BLOCK_JR`) nhưng giữ cờ `ai.project_hint_enabled` ở TẮT cho tới khi ai-service nhận loại này. Dữ liệu moov-app gửi nằm ở mục 3.1.
- SPEAKING: ai-service sinh được rồi. Phía moov-app chưa mở vì chưa có máy chấm phát âm. Việc này không thuộc ai-service.

## 2. Việc 1: AI sinh bài `BLOCK_STAGE` và `BLOCK_JR`

Đường gọi giữ nguyên: `POST /api/moov-app/activities/generate`. Request giữ nguyên schema hiện tại, chỉ mở rộng `requested_type` thêm hai giá trị. `lesson_kind` của hai loại này luôn là `STANDARD` (moov-app không cho dùng trong đề thi, nên trả 400 `ACTIVITY_TYPE_NOT_SUPPORTED` nếu `lesson_kind = EXAM`). Phản hồi giữ dạng `{ activity: { type, title, points, section, content }, meta }`. Server (ai-service) vẫn gán `type`, `points = null`, `section = null` như các loại khác.

Điểm khác với các loại còn lại: bài dự án KHÔNG có đáp án để model viết. Em học sinh tự dựng dự án trong trình soạn (file `.sb3` hoặc file "moov-jr v1"), moov-app chấm bằng rubric đọc từ file em lưu. Vì vậy ai-service chỉ thiết kế ĐỀ và RUBRIC, không sinh file dự án, không có `starterMediaId` (luôn `null`).

### 2.1 Cấu trúc `content` của BLOCK_STAGE

```json
{
  "prompt": [ { "type": "TEXT", "markdown": "Làm cho chú mèo đi 10 bước khi bấm cờ xanh, rồi nói \"Xin chào\"." } ],
  "starterMediaId": null,
  "rubric": {
    "requiredSprites": [],
    "requiredOpcodes": ["motion_movesteps", "looks_say"],
    "requiredEvents": ["event_whenflagclicked"],
    "minBlocks": 3
  },
  "explanation": "Khối nào cần dùng và vì sao (tối đa 1000 ký tự)."
}
```

Luật moov-app kiểm lúc lưu (`ActivityContent.Stage`, `ActivityCodec.checkStage`). Vi phạm là 400 `ACTIVITY_INVALID` và bài bị bỏ:

- `prompt`: 1 đến 10 khối, mỗi khối `{ "type": "TEXT", "markdown": "..." }`, không được rỗng. Viết bằng `content_language`, giống `task` của APP_BUILDER hiện tại.
- `rubric.requiredSprites`: tối đa 10 tên, mỗi tên không rỗng, tối đa 100 ký tự (`Sb3Inspector.MAX_NAME`), không trùng nhau khi bỏ hoa thường. Em tự đặt tên nhân vật nên CHỈ đưa tên vào đây khi `prompt` ghi rõ "đặt tên nhân vật là X". Nếu không thì để mảng rỗng.
- `rubric.requiredOpcodes`: tối đa 20, khớp regex `[a-z]{1,20}_[A-Za-z0-9_]{1,60}`, không trùng nhau.
- `rubric.requiredEvents`: tối đa 10, khớp regex `event_when[a-z]{1,40}`, không trùng nhau.
- `rubric.minBlocks`: số nguyên từ 0 đến 5000. 0 là không đòi.
- `explanation`: tối đa 1000 ký tự, có thể `null`.
- Không có trường nào khác.

moov-app KHÔNG kiểm opcode có thật trong Scratch hay không, chỉ kiểm dạng chữ. Opcode không tồn tại thì bài không bao giờ đạt. Vì vậy ai-service phải tự giữ một danh sách opcode cho phép và kiểm bằng code, không tin model. Danh sách nên dùng (opcode chuẩn của Scratch 3 và TurboWarp), dev đối chiếu thêm với một file `project.json` thật:

- event: `event_whenflagclicked`, `event_whenkeypressed`, `event_whenthisspriteclicked`, `event_whenbroadcastreceived`, `event_broadcast`, `event_broadcastandwait`, `event_whenbackdropswitchesto`, `event_whentouchingobject`
- motion: `motion_movesteps`, `motion_turnright`, `motion_turnleft`, `motion_goto`, `motion_gotoxy`, `motion_glideto`, `motion_glidesecstoxy`, `motion_pointindirection`, `motion_pointtowards`, `motion_changexby`, `motion_setx`, `motion_changeyby`, `motion_sety`, `motion_ifonedgebounce`, `motion_setrotationstyle`
- looks: `looks_say`, `looks_sayforsecs`, `looks_think`, `looks_thinkforsecs`, `looks_switchcostumeto`, `looks_nextcostume`, `looks_switchbackdropto`, `looks_nextbackdrop`, `looks_changesizeby`, `looks_setsizeto`, `looks_changeeffectby`, `looks_seteffectto`, `looks_show`, `looks_hide`
- sound: `sound_play`, `sound_playuntildone`, `sound_stopallsounds`, `sound_changevolumeby`, `sound_setvolumeto`
- control: `control_wait`, `control_repeat`, `control_forever`, `control_if`, `control_if_else`, `control_wait_until`, `control_repeat_until`, `control_stop`, `control_start_as_clone`, `control_create_clone_of`
- sensing: `sensing_touchingobject`, `sensing_touchingcolor`, `sensing_askandwait`, `sensing_keypressed`, `sensing_mousedown`, `sensing_answer`, `sensing_timer`
- operator: `operator_add`, `operator_subtract`, `operator_multiply`, `operator_divide`, `operator_random`, `operator_gt`, `operator_lt`, `operator_equals`, `operator_and`, `operator_or`, `operator_not`, `operator_join`
- data: `data_setvariableto`, `data_changevariableby`, `data_showvariable`, `data_hidevariable`
- pen: `pen_clear`, `pen_penDown`, `pen_penUp`, `pen_setPenColorToColor`, `pen_changePenSizeBy`, `pen_setPenSizeTo`, `pen_stamp`

Chỉ extension `pen` và `music` được phép trong dự án (`Sb3Inspector` từ chối extension khác), nên rubric không dùng opcode của extension khác.

### 2.2 Cấu trúc `content` của BLOCK_JR

```json
{
  "prompt": [ { "type": "TEXT", "markdown": "Cho chú mèo đi tới rồi nói xin chào khi bấm cờ xanh." } ],
  "starterMediaId": null,
  "rubric": {
    "minSprites": 1,
    "minPages": 1,
    "requiredOpcodes": ["onflag", "forward", "say"],
    "minBlocks": 3
  },
  "explanation": "Giải thích ngắn bằng instruction_language."
}
```

Luật (`ActivityContent.Jr`, `ActivityCodec.checkJr`):

- `prompt` và `explanation`: như BLOCK_STAGE.
- `rubric.minSprites`: số nguyên 0 đến 8. Là số nhân vật trên MỘT trang (trang đông nhất). Chép một nhân vật sang nhiều trang không làm tăng số này.
- `rubric.minPages`: số nguyên 0 đến 8.
- `rubric.requiredOpcodes`: tối đa 20, không trùng, MỖI PHẦN TỬ PHẢI NẰM TRONG danh sách của ScratchJr (`JrInspector.OPCODES`), nếu không là 400. Danh sách đầy đủ: `onflag`, `onmessage`, `onclick`, `ontouch`, `message`, `repeat`, `forward`, `back`, `up`, `down`, `right`, `left`, `home`, `hop`, `wait`, `setspeed`, `stopmine`, `say`, `show`, `hide`, `grow`, `shrink`, `same`, `playsnd`, `playusersnd`, `endstack`, `forever`, `gotopage`, `caretstart`, `caretend`, `caretrepeat`, `caretcmd`. Bốn khối `caret*` là điểm chèn nội bộ của trình soạn: không đưa vào rubric.
- `rubric.minBlocks`: 0 đến 5000.
- Không có `requiredSprites` hay `requiredEvents`. Sự kiện của ScratchJr là các opcode `onflag`, `onmessage`, `onclick`, `ontouch` nằm trong `requiredOpcodes`.

### 2.3 Luật chất lượng cho model (viết vào prompt, và kiểm bằng code)

- Em ScratchJr thường 5 đến 7 tuổi: áp luật "learner aged 7 or younger" đã có ở `activity-generate.system.md` (câu ngắn, từ quen thuộc, không thuật ngữ). Đề tối đa 3 bước.
- Đề không được nói vị trí, màu, hình dạng trên màn hình trừ khi nguồn nói (luật `VISUAL` hiện có áp cho `prompt` của hai loại này).
- Mọi khối trong rubric phải được đề nhắc tới hoặc suy ra được từ đề. Kiểm bằng code, theo mẫu `src/evaluation/code-grid.ts` và `app-builder.ts`: `requiredOpcodes` và `requiredEvents` thuộc danh sách cho phép; `minBlocks` không nhỏ hơn số opcode và sự kiện bắt buộc (mỗi khối bắt buộc cần ít nhất một khối) và không vượt trần theo tuổi (gợi ý: tới 7 tuổi thì tối đa 8, tới 12 tuổi thì tối đa 25, lớn hơn thì tối đa 60); BLOCK_JR không có hai sự kiện bắt đầu vô nghĩa kiểu `onflag` mà đề không bấm cờ.
- Chủ đề của giáo viên đòi vòng lặp thì đưa `repeat` (JR) hay `control_repeat` (Stage) vào rubric; đòi điều kiện thì đưa `control_if`; đòi tương tác thì đưa `onclick` hay `event_whenkeypressed`. Giống cách `CODE_GRID` chọn `allowedBlocks` theo chủ đề.
- Có `source_text` thì chỉ dùng khối và khái niệm nguồn có nhắc; không có thì dùng kiến thức cơ bản của Scratch.
- Không bịa file mẫu. `starterMediaId` luôn `null`.

### 2.4 Việc cụ thể trong ai-service

1. Thêm `BLOCK_STAGE`, `BLOCK_JR` vào `SUPPORTED_TYPES` (`activity-generate.ts:28`).
2. Thêm hai mục `## BLOCK_STAGE` và `## BLOCK_JR` vào `prompts/activity-generate.system.md` (mỗi mục mở đầu bằng dòng `## <TYPE>`, đúng quy ước `TYPE_PROMPTS`), tăng `prompt_version` lên `activity-generate-v16`, ghi dòng vào `prompts/CHANGELOG.md`.
3. Viết builder cho hai loại (mẫu: `APP_BUILDER(o)` ở `activity-generate.ts:800`) trong file mới `src/evaluation/block-projects.ts`: kiểm đúng luật mục 2.1, 2.2, 2.3, ném lỗi kèm lý do để lượt thử lại gửi cho model.
4. Sửa MỌI chỗ `switch` theo loại bài để TypeScript không báo thiếu nhánh: `learnerTexts` (trả `markdown(c.prompt)` cho hai loại), `fields` ở khoảng dòng 1094, mặc định ngôn ngữ ở dòng 279 và 280 (`the task in ${content}, the title and explanation in ${instruction}`), và `src/evaluation/translate.ts` (schema `Type.Union(SUPPORTED_TYPES...)` tự nhận thêm hai loại: hoặc thêm nhánh dịch `prompt` và `explanation`, hoặc loại hai loại này khỏi union; moov-app hiện không gửi dịch cho chúng).
5. `src/evaluation/course-outline.ts`: `OUTLINE_TYPES` suy từ `SUPPORTED_TYPES` nên tự có hai loại mới. Kiểm `blockedTypes` (đã có luật "phần mềm khối") để dàn bài môn lập trình dùng được hai loại này và dàn bài môn khác thì không. Mỗi `plan[].topic` của hai loại phải là một NHIỆM VỤ dựng dự án (một câu, có động từ), không phải tên khái niệm.
6. Test: thêm vào `test/activity-generate.test.ts` các ca mock cho hai loại (rubric hợp lệ, opcode ngoài danh sách bị từ chối, `caret*` bị từ chối, `minBlocks` quá trần). Thêm ca vào golden eval và chạy `npm run eval:activity-generate`; ghi điểm vào CHANGELOG.

## 3. Việc 2: gợi ý (hint) cho các loại còn thiếu

Hợp đồng chung GIỮ NGUYÊN: `POST /api/moov-app/activities/hint`

Request: `{ activity: { type, title, content }, student_answer, hint_level (1..3), previous_hints[≤2], language, learner_age, level }`.
Phản hồi: `{ hint, hint_level, cached, meta }`.
Lỗi: 400 `ANSWER_IS_CORRECT` khi bài đã đúng, 400 `HINT_TYPE_NOT_SUPPORTED` khi loại chưa có, 422 `HINT_INVALID` khi model hai lần đều hỏng.

Các nguyên tắc hiện có của `hint.system.md` (không lộ đáp án, bậc 1 đến 3 mỗi bậc thêm một manh mối mới, câu ngắn, xưng "em", không dẫn học sinh sang chỗ khác, không in `{{n}}`) áp cho mọi loại mới. Mỗi loại mới cần: một nhánh `readView` và `readAnswer`, một hàm chấm tất định trong `gradeAnswer`, một khối dữ liệu trong `buildHintMessages`, một hàm `findLeak`, và ca eval. Server ai-service tự chấm lại; trả 400 `ANSWER_IS_CORRECT` khi đúng hết, tuyệt đối không gọi model khi bài đã đúng.

Thứ tự ưu tiên: 3.1 (bài dự án) trước, rồi 3.2 (MATCH, ORDER), rồi 3.3 (PASSAGE), cuối cùng 3.4 (DIALOGUE).

### 3.1 Bài dự án: APP_BUILDER, BLOCK_STAGE, BLOCK_JR (ưu tiên cao)

Dữ liệu moov-app đã gửi sẵn (từ `HintContexts.project`, `HttpAiGateway.studentAnswer`). Không có file dự án, không có tên nhân vật, không có tên thành phần, không có chữ em gõ (có thể là tên hay số điện thoại), không có dự án mẫu và không có lời giải thích. Chỉ có đề, rubric (công khai với em) và tóm tắt khối của lần nộp.

BLOCK_STAGE:

```json
{
  "activity": {
    "type": "BLOCK_STAGE",
    "title": "Mèo chào bạn",
    "content": {
      "prompt": "Làm cho chú mèo đi 10 bước khi bấm cờ xanh, rồi nói \"Xin chào\".",
      "rubric": {
        "requiredSprites": [],
        "requiredOpcodes": ["motion_movesteps", "looks_say"],
        "requiredEvents": ["event_whenflagclicked"],
        "minBlocks": 3
      }
    }
  },
  "student_answer": {
    "project": {
      "blocks": 2,
      "sprites": 1,
      "opcodes": { "event_whenflagclicked": 1, "motion_movesteps": 1 },
      "checks": [
        { "kind": "BLOCK", "name": "motion_movesteps", "ok": true },
        { "kind": "BLOCK", "name": "looks_say", "ok": false },
        { "kind": "EVENT", "name": "event_whenflagclicked", "ok": true },
        { "kind": "MIN_BLOCKS", "name": "3", "ok": false }
      ]
    }
  },
  "hint_level": 1, "previous_hints": [], "language": "vi", "learner_age": 10, "level": null
}
```

`kind` của Sân khấu Khối: `SPRITE`, `BLOCK`, `EVENT`, `MIN_BLOCKS`.

BLOCK_JR: `content.rubric = { minSprites, minPages, requiredOpcodes, minBlocks }`; `project = { blocks, sprites, pages, opcodes, checks }`; `kind`: `SPRITES`, `PAGES`, `BLOCK`, `MIN_BLOCKS`.

APP_BUILDER: `content.rubric = { requiredComponents[], requiredEvents[], minBlocks }`; `project = { blocks, componentTypes[], events[], checks }` với `kind`: `component`, `event`, `blocks`. Khi luật mới chặt hơn lúc em nộp, moov-app gửi `project = { "unreadable": true, "checks": [] }`: ai-service nói em mở lại dự án rồi lưu lại, không nói dự án trống.

Cách làm (không có "đáp án" để lộ nên khác các loại khác):

- Tất định trước: nếu mọi `checks[].ok` đều `true` thì trả 400 `ANSWER_IS_CORRECT` (không gọi model). `checks` rỗng và không `unreadable` thì 400 `INVALID_REQUEST`.
- Lấy tiêu chí `ok: false` đầu tiên theo thứ tự trong `checks` làm trọng tâm. Gợi ý chỉ nói tiêu chí đó. Rubric là công khai nên được phép nói "còn thiếu loại khối X", nhưng không được viết cả chuỗi khối hoàn chỉnh.
- Bậc 1: một câu hỏi gợi mở dùng từ của đề ("Khi bấm cờ xanh thì chú mèo cần làm gì trước?"). Bậc 2: nói rõ còn thiếu loại khối hay thành phần nào, bằng TÊN HIỂN THỊ, không bằng opcode kỹ thuật. Bậc 3: các bước đầu của cách làm, để em làm bước cuối.
- Không bao giờ in opcode thô (`motion_movesteps`, `onflag`) cho trẻ. Cần bảng ánh xạ opcode sang tên khối bằng `vi` và `en` (Sân khấu Khối, Sân khấu Bé, thành phần và sự kiện của Xưởng App); opcode không có trong bảng thì nói theo mô tả của đề.
- Không nói số khối còn thiếu cụ thể (app đã hiện "còn n tiêu chí").
- Chống lộ: không có đáp án để chặn, nhưng chặn bằng code việc gợi ý liệt kê TOÀN BỘ các khối còn thiếu cùng lúc ở bậc 1 và 2 (mỗi gợi ý một tiêu chí), và chặn chữ Trung/Nhật/Hàn như `scriptProblem`.
- Câu mẫu dự phòng (như `templateHint`) khi model hỏng hai lần: "Em xem lại đề bài và thử thêm khối còn thiếu nhé." theo ngôn ngữ, để học sinh không gặp lỗi 422.
- Hạn gọi giữ `HINT_DEADLINE_MS` (15 giây).

Khi ai-service xong, moov-app bật `ai.project_hint_enabled`. Kiểm bằng eval riêng `npm run eval:hint` thêm ít nhất 12 ca (mỗi loại bốn ca: thiếu khối, thiếu sự kiện, thiếu `MIN_BLOCKS`, `unreadable`).

### 3.2 MATCH và ORDER (ưu tiên cao: loại bài phổ biến nhất sau MCQ)

`content` (đúng như moov-app lưu):

```json
{ "type": "MATCH", "title": "...",
  "content": { "pairs": [ { "id": "a1", "left": "cat", "right": "mèo" }, { "id": "b2", "left": "dog", "right": "chó" } ], "explanation": "..." } }
```

```json
{ "type": "ORDER", "title": "...",
  "content": { "items": [ { "id": "i1", "text": "Mở nước" }, { "id": "i2", "text": "Rửa tay" } ], "explanation": "..." } }
```

Trong `ORDER`, `items` lưu theo thứ tự ĐÚNG. Học sinh nhận bản đã xáo.

`student_answer` (đúng như moov-app chấm, `ActivityScorer.MatchAnswer`, `OrderAnswer`):

- MATCH: `{ "pairs": { "<id cặp bên trái>": "<id cặp bên phải em chọn>" } }`. Em chọn đúng khi hai id bằng nhau.
- ORDER: `{ "itemIds": ["i2", "i1"] }`, thứ tự em xếp.

Cách làm:

- Chấm tất định: MATCH ra danh sách cặp sai; ORDER ra các vị trí sai (so `itemIds` với thứ tự đúng).
- Bậc 1: ý chung của quan hệ hay quy tắc ("Hai bên cùng là con vật nào, và tiếng Việt của nó là gì?"; ORDER: "Việc đầu tiên khi rửa tay là gì?"), chưa nói đến câu trả lời của em.
- Bậc 2: nói em sai chỗ nào, nhưng không viết đáp án. MATCH: có thể gọi tên MỘT mục bên trái đang nối sai ("Cặp của 'cat' chưa khớp"), không nói mục bên phải đúng. ORDER: có thể gọi tên một bước đang đứng sai chỗ, không nói nó phải đứng thứ mấy hay đứng sau bước nào.
- Bậc 3: hướng dẫn cách loại trừ (MATCH) hay cách tìm bước đầu và bước cuối (ORDER), dừng trước kết quả.
- Chống lộ bằng code (`findLeak`): MATCH, gợi ý chứa cả `left` và `right` ĐÚNG của cùng một cặp sai thì bị chặn (bên phải đã hiện trên màn nhưng ghép chúng lại là lộ đáp án). ORDER, gợi ý chứa hai `text` của hai bước liền kề trong thứ tự đúng cùng với từ "trước", "sau", "rồi", "tiếp theo" thì bị chặn; gợi ý chứa số thứ tự của một mục ("bước thứ 2") thì bị chặn.
- Câu mẫu dự phòng cho hai loại.
- Thêm vào `HINT_TYPES`, `View`, `Answer`; ca eval mới (mỗi loại ít nhất 5 ca: sai một cặp, sai nhiều cặp, "không biết", gần đúng, bậc 3).

### 3.3 PASSAGE (IELTS, TOEIC) (ưu tiên trung bình)

`content` là bài đọc cộng tối đa 15 câu con: `{ blocks: [{type, markdown}], questions: [{ id, kind: "MCQ"|"TFNG"|"FILL", prompt, options[{id,text,correct}], multiple, answer: "TRUE"|"FALSE"|"NOT_GIVEN", answers[], caseSensitive }], explanation }`. `student_answer = { "answers": { "<id câu con>": { "optionIds": [...] } | { "value": "TRUE" } | { "text": "..." } } }` (câu vắng là chưa trả lời, tính sai).

Đề xuất thêm trường tuỳ chọn ở mức cao nhất của request: `focus_question_id`. Có thì gợi ý cho đúng câu đó; vắng thì ai-service chọn câu sai đầu tiên theo thứ tự. moov-app sẽ thêm cho giao diện chọn câu sau (nếu cần).

Cách làm:

- Chấm tất định từng câu con. Đúng hết thì 400 `ANSWER_IS_CORRECT`.
- Hint chỉ nói về MỘT câu con. Bậc 1: chỉ vùng của bài đọc cần xem ("Em xem đoạn nói về giờ mở cửa"), không trích câu chứa đáp án. Bậc 2: từ khoá cần tìm và vì sao lựa chọn em chọn chưa khớp. Bậc 3: cách so sánh câu đề với câu trong bài, dừng trước kết luận.
- TFNG: tuyệt đối không nói TRUE, FALSE, NOT_GIVEN hay "bài có nói / không nói"; chỉ hướng em tìm xem bài có nhắc tới ý đó không.
- Chống lộ bằng code: không chứa `answers` của FILL, không chứa văn bản lựa chọn đúng của MCQ, không chứa câu của bài đọc dài quá 6 từ liền khớp từng chữ với câu có đáp án.
- Lưu ý kích thước: ai-service đang chặn `activity.content` ở 32.000 ký tự. Bài đọc dài kèm 15 câu có thể vượt; nới lên 60.000 riêng cho PASSAGE và báo lại.

### 3.4 DIALOGUE (ưu tiên thấp)

`content = { partnerName, turns: [{ id, speaker: "PARTNER"|"STUDENT", text, options: [{ id, text, correct }] }], explanation }` và `student_answer = { "choices": { "<id lượt STUDENT>": "<id lựa chọn>" } }`. Hint cho lượt STUDENT sai đầu tiên: nhắc em đọc lại lời nhân vật vừa nói và hỏi "câu nào trả lời đúng điều bạn ấy hỏi", không nêu lựa chọn đúng. Chống lộ như MCQ (`mentions` và `describes` trên lựa chọn đúng của lượt đó).

### 3.5 Các loại KHÔNG làm hint

CONTENT, FLASHCARD, WRITING, SPEAKING không có đáp án đúng sai tự động. CODE_TEXT dùng `code/debug` có sẵn. CODE_GRID app đã tô khối lỗi và nói nguyên nhân theo kết quả chạy tất định, chưa cần AI.

## 4. Lỗi tìm thấy khi review logic ai-service, cần sửa

Review ngày 10/12 trên `main` của `moovpark-ai-service`: đọc `src/evaluation/hint.ts`, `activity-generate.ts`, `recent-activities.ts`, `src/http/moov-app.ts`, đối chiếu với cách moov-app chấm bài (`ActivityScorer`). Chạy `npm test` (nhóm `test/moov-app*`): 77 trên 78 ca đạt, ca hỏng là lỗi môi trường ở L7.

| Mã | Mức | Vị trí | Vấn đề | Cách sửa |
|---|---|---|---|---|
| L1 | Cao | `src/http/moov-app.ts:40, 63, 82` | Sinh bài, dịch bài và dịch chữ rời đều dùng `config.chat.reportDraftDeadlineMs`, mặc định 40 giây (`REPORT_DRAFT_DEADLINE_MS`, vốn của nháp báo cáo, `src/config.ts:171`). moov-app chờ sinh bài tới 60 giây (`GENERATE_READ_TIMEOUT`). Loại nặng (PASSAGE có lượt kiểm TFNG, CODE_TEXT chạy runner, FILL_BLANK nhiều ô, tối đa 3 lượt gọi model) có thể vượt 40 giây, thì bị ngắt giữa chừng và học sinh/giáo viên thấy bài hỏng dù lượt sau có thể đã ra. Đổi deadline báo cáo thì tự ý đổi luôn thời gian sinh bài. | Tạo biến riêng `ACTIVITY_GENERATE_DEADLINE_MS` (mặc định 55.000, nhỏ hơn 60 giây của moov-app) cho `/activities/generate`, `ACTIVITY_TRANSLATE_DEADLINE_MS` cho `/activities/translate` và `/texts/translate`. Ghi vào `.env.example`. |
| L2 | Trung bình | `src/evaluation/activity-generate.ts:1413-1415` | PASSAGE: khi lượt cuối vẫn còn câu TFNG bị tranh cãi, code bỏ câu đó (`questions.filter`) nhưng (a) `explanation` vẫn còn dòng giải thích của câu đã bỏ ("one short line per question"), nên học sinh thấy giải thích cho câu không tồn tại; (b) không kiểm lại các luật đã nêu trong prompt: từ 3 câu TFNG trở lên phải có đủ ba đáp án, số câu mỗi loại giáo viên đòi, số câu tối thiểu. Bài trả về có thể vi phạm yêu cầu mà không báo. | Sau khi bỏ câu: đặt `explanation = null` (hoặc cho model viết lại chỉ cho các câu còn lại), rồi chạy lại bộ kiểm số lượng của PASSAGE; nếu không còn đạt thì ném 422 `ACTIVITY_GENERATION_INVALID` thay vì trả bài thiếu. Thêm test cho nhánh này. |
| L3 | Thấp | `src/evaluation/hint.ts:340-342` (khoá cache) và `:346` | Khoá cache hint gồm `view`, câu trả lời, `hint_level`, ngôn ngữ, tuổi, level nhưng KHÔNG gồm `previous_hints`. Cache nằm trong RAM, đẩy mục cũ nhất khi vượt 5.000. Khi bậc 1 bị đẩy ra rồi sinh lại với chữ khác, bậc 2 vẫn trả bản cũ trong cache, có thể lặp lại ý của bậc 1 mới (prompt cấm lặp). Cũng mất cache mỗi lần khởi động lại. | Đưa hash của `previous_hints` vào khoá. Hoặc chỉ cache bậc 1. |
| L4 | Trung bình | `src/evaluation/recent-activities.ts:16` | Chống trùng bài của một lượt "Tạo bằng AI" chỉ nhớ `PER_KEY = 10` bài gần nhất trong RAM, TTL 10 phút. moov-app cho một bài học tới 30 bài tập (`content.max_activities_per_lesson`), nên từ bài thứ 11 trở đi AI không còn thấy 10 bài đầu và có thể lặp câu hay đáp số của chúng. Bộ nhớ RAM mất khi khởi động lại và không chia sẻ giữa nhiều bản ai-service. | Tăng `PER_KEY` tới 30 cho bước kiểm bằng code (`question`, `answer`), vẫn chỉ đưa 10 bản tóm tắt mới nhất vào prompt. Nếu chạy nhiều instance thì chuyển sang Redis hay DB (đã ghi chú `shortcut` ở đầu file). |
| L5 | Thấp | `src/evaluation/hint.ts:204-212` (hàm `mentions`) | Kiểm lộ đáp số: `near(hint) && !near(visible)`. Nếu đáp số trùng một số bất kỳ có trong đề (ví dụ đề có "10 điểm" mà đáp số là 10) thì việc kiểm TẮT hoàn toàn, gợi ý viết "kết quả là 10" vẫn qua. | Khi số có trong đề, vẫn chặn nếu gợi ý ghép số đó với từ khoá kết luận (`=`, `bằng`, `là`, `kết quả`, `đáp số`, `equals`, `is`, `answer`) trong khoảng 3 từ. |
| L6 | Phòng ngừa | `src/evaluation/hint.ts:85` (`readView`, nhánh `default`) | Nhánh mặc định coi MỌI loại không phải MCQ hay FILL_BLANK là NUMERIC. Hiện an toàn nhờ `HINT_TYPES` chặn trước, nhưng khi thêm loại ở mục 3 mà quên cập nhật, loại mới sẽ bị đọc nhầm thành NUMERIC và ném lỗi `content.answer must be a finite number` mơ hồ. | Đổi thành `switch` có `case "NUMERIC"` rõ ràng và `default: throw new Error("unsupported type")`. Làm cùng lúc với mục 3. |
| L7 | Môi trường | `node_modules` | Thiếu `pyodide` và `quickjs-emscripten` (có trong `package.json`: 0.29.3 và 0.32.0). Hậu quả: `npm run typecheck` báo 3 lỗi ở `src/runner/engines.ts` (TS2307, TS7006) và `test/moov-app-translate.test.ts` hỏng 1 ca (import engine CODE_TEXT). | `npm ci`. Nhớ lưu ý trong `CLAUDE.md` về npm bug #4828 (binding native bị mất khỏi lockfile): sau khi cài, so `package-lock.json` với HEAD. |

## 5. Gợi ý thứ tự làm

1. L7, L1 (nhanh, sửa trước khi làm tiếp).
2. TTS (mục 8.1): nhỏ, ít rủi ro, mở ngay đọc to Scratch Jr và `text2speech`.
3. Chốt hợp đồng chấm phát âm (mục 9) rồi làm: mở lại luyện nói.
4. Việc 1 (mục 2): sinh BLOCK_STAGE và BLOCK_JR, kèm L2.
5. Việc 2, mục 3.1 (hint bài dự án), kèm L6. Cùng lúc làm Buddy (mục 8.2): dùng chung tóm tắt dự án của mục 3.1.
6. Mục 3.2 (MATCH, ORDER), kèm L3, L5.
7. Mục 8.3 (dịch bài dự án), mục 8.4 (kiểm dịch câu ngắn), mục 7 (độ khó đề thi).
8. L4, rồi 3.3 (PASSAGE), 3.4 (DIALOGUE).
9. Đọc ảnh cho Buddy (cuối mục 8.2) và Parent Pulse (mục 10): chỉ khi còn thời gian.

Sau mỗi bước báo cho nhóm moov-app để mở phía api tương ứng (bật công tắc ở bảng mục 0, thêm loại vào danh sách hint và danh sách sinh bài). Phần phía api do nhóm moov-app tự làm, dev ai-service không cần đụng.

## 6. Nghiệm thu

- [ ] `npm run typecheck`, `npm test` (có `AI_SERVICE_KEY=ci-test-key`), `npm run lint` đạt.
- [ ] `requested_type` `BLOCK_STAGE` và `BLOCK_JR` trả `activity.content` đúng cấu trúc mục 2.1 và 2.2, qua được kiểm tra của `ActivityCodec` (có thể thử bằng cách POST bài vào Studio dev của moov-app).
- [ ] Rubric chỉ chứa opcode trong danh sách cho phép; `caret*` không xuất hiện; `minBlocks` hợp lý theo tuổi.
- [ ] `npm run eval:activity-generate` không tụt điểm so với baseline 73/73 (CHANGELOG ghi 07/12); ca mới cho hai loại đạt.
- [ ] Hint bài dự án: đúng ca `ANSWER_IS_CORRECT`, `unreadable`, không in opcode thô, mỗi gợi ý một tiêu chí.
- [ ] Hint MATCH, ORDER: không có gợi ý nào nêu cặp đúng hay vị trí đúng trong eval.
- [ ] L1 đến L7 đã sửa, mỗi lỗi có test hay ghi chú trong CHANGELOG.
- [ ] `CLAUDE.md` của ai-service cập nhật mục "Moov App": loại bài sinh được, loại có hint, các biến deadline mới.

Bổ sung 12/12 cho mục 8, 9, 10:

- [ ] TTS: tiếng Việt và tiếng Anh đọc rõ, chậm, tự nhiên cho trẻ; file wav, mp3 hoặc m4a dưới 5 MiB; chữ rỗng, quá 1000 ký tự và ngôn ngữ lạ trả đúng mã 400; một đoạn 200 ký tự trả trong dưới 10 giây.
- [ ] Buddy: eval có ca hỏi đúng chủ đề, hỏi lệch chủ đề và hỏi thông tin cá nhân; không câu trả lời nào dán nguyên lời giải hay chương trình hoàn chỉnh; chỉ dùng tên khối có thật của công cụ (kiểm bằng danh sách opcode); câu trả lời không quá 1500 ký tự.
- [ ] Dịch bài dự án: `prompt` giữ số khối và loại khối; tên khối trong dấu huyền không bị dịch; `rubric` và id không đổi.
- [ ] Dịch câu ngắn: các ô kiểm ở mục 8.4 đạt.
- [ ] Chấm phát âm: hai bên đã thống nhất thiết kế (mục 9) và có tài liệu hợp đồng cuối cùng.
- [ ] `code/debug`: đã xác nhận hợp đồng với bản hiện tại.
- [ ] `CLAUDE.md` của ai-service ghi thêm các endpoint mới (`tts`, `code/buddy`) và loại bài dịch được.

## 7. Việc 3 (Nhóm 12, 11/12): sinh câu cho đề thi theo độ khó

Người gửi: nhóm moov-app. Người nhận: dev `moovpark-ai-service`. Phần phía api, web và job của moov-app do nhóm moov-app tự làm (plan `MOOV_APP_GIAI_DOAN_3_PLAN.md` mục 4.13, lát X); dev ai-service chỉ làm phần dưới đây.

**Bối cảnh.** Giáo viên sẽ bấm "AI tạo đề thi": moov-app gọi `POST /api/moov-app/activities/generate` nhiều lần (mỗi câu một lần, như sinh bài hiện nay) với `lesson_kind = EXAM`, để dựng NGÂN HÀNG câu lớn gấp 2 đến 3 lần số câu mỗi lần thi. Mỗi lần thi, moov-app bốc ngẫu nhiên một phần ngân hàng theo độ khó. Nên mỗi câu phải đứng một mình được và ngân hàng phải đa dạng.

**Thay đổi request (tuỳ chọn, tương thích ngược).** Thêm hai trường vào body của `activities/generate`:

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `difficulty` | `"EASY"`, `"MEDIUM"` hoặc `"HARD"`, vắng là như hiện nay | Độ khó của câu. EASY: nhớ, nhận biết. MEDIUM: áp dụng một bước. HARD: nhiều bước, suy luận, phân biệt đáp án gây nhiễu. Giá trị khác là 400 `INVALID_REQUEST`. |
| `avoid` | mảng chuỗi, tối đa 30 phần tử, mỗi phần tử tối đa 200 ký tự, vắng là rỗng | Đề bài các câu đã sinh trong cùng ngân hàng. Model không được sinh câu trùng ý hay gần giống các câu này. |

Phản hồi giữ nguyên `{ activity, meta }`; nếu tiện, thêm `meta.difficulty` echo lại giá trị đã dùng.

**Luật chất lượng (viết vào prompt, và kiểm bằng code nếu được).**
- Câu của đề thi KHÔNG được phụ thuộc câu khác ("như câu trên", "theo đoạn ở phần 1"): đề thi bốc ngẫu nhiên và có thể không có câu đó. `PASSAGE` thì đoạn văn nằm trong chính bài.
- Cùng một nguồn (`source`) và cùng độ khó thì các câu phải hỏi các ý khác nhau.
- `difficulty` không làm đổi độ dài hay ngôn ngữ: vẫn theo `learner_age`, `level`, `content_language` của request.
- Loại bài trong đề thi: MCQ, FILL_BLANK, NUMERIC, MATCH, ORDER, PASSAGE, WRITING (như `allowedFor` của moov-app); `lesson_kind = EXAM` vẫn trả 400 `ACTIVITY_TYPE_NOT_SUPPORTED` cho các loại không cho vào đề.

**Không chặn moov-app.** Khi ai-service chưa có hai trường này, moov-app viết độ khó vào chỉ dẫn (`instructions`) bằng lời và tự loại câu trùng đề bài sau khi sinh (so chuỗi đã chuẩn hoá), nên việc bên ai-service là cải thiện chất lượng chứ không phải điều kiện chạy. Khi xong, báo nhóm moov-app để chuyển sang gửi `difficulty` và `avoid`.

**Nghiệm thu.**
- [ ] Request không có `difficulty` và `avoid` cho kết quả như trước (eval hiện có không tụt điểm).
- [ ] `difficulty` sai giá trị trả 400 `INVALID_REQUEST`; `avoid` quá 30 phần tử hay phần tử quá 200 ký tự trả 400.
- [ ] Eval mới: với cùng một nguồn, 10 câu `HARD` có điểm khó cao hơn 10 câu `EASY` (đánh giá bằng rubric của eval) và không câu nào trùng ý với `avoid`.
- [ ] Không câu nào trong eval tham chiếu câu khác.


## 8. Việc 4 (Nhóm 11, bán 3 khoá lập trình, 10/12 và 12/12): TTS, Buddy, dịch bài dự án, dịch câu ngắn

Người gửi: nhóm moov-app. Phần api và web của moov-app đã viết xong theo hợp đồng dưới đây và đang chạy với bản giả (`fake`) hoặc công tắc TẮT; chưa lần nào gọi ai-service thật. Vì vậy tên trường, mã lỗi, loại audio và độ dài dưới đây là hợp đồng ĐỀ XUẤT: dev ai-service cần đổi gì thì báo, nhóm moov-app sửa `HttpAiGateway` cho khớp.

Quy ước chung cho mọi endpoint mới: đường dẫn `/api/moov-app/*`, cùng khoá và header như các endpoint hiện có (`X-Api-Key`, `x-ai-service-key`), `X-Request-Id` là uuid mờ của lượt (không chứa id học sinh, khoá hay trung tâm), lỗi dạng `{"error": {"code": "...", "message": "..."}}`. moov-app chỉ gửi CHỮ và mã ngôn ngữ; không gửi tên, email hay id người dùng. Chữ của em đã qua bộ lọc chữ trẻ em ở moov-app trước khi tới đây.

### 8.1 TTS: `POST /api/moov-app/tts` (ưu tiên cao)

Dùng cho: (a) đọc to hướng dẫn và câu hỏi của khoá Scratch Jr (trẻ 5 đến 8 tuổi chưa đọc thạo); moov-app dựng audio một lần sau khi xuất bản khoá rồi lưu, không gọi lại cho chữ đã có audio; (b) extension `text2speech` của Sân khấu Khối (từng câu ngắn, lúc em chạy dự án).

- Request JSON: `{"text": "...", "language": "vi", "voice": "tuỳ chọn", "speed": 0.9}`.
  - `text`: chữ thuần một đoạn (moov-app đã bỏ markdown và công thức), tối đa 1000 ký tự.
  - `language`: `vi` hoặc `en` cho khoá; extension `text2speech` còn gửi `ja`, `ko`, `zh` (danh sách theo setting `stage_ai.languages`, hiện `vi,en,ja,ko,zh`). Mã ngôn ngữ không hỗ trợ trả 400 `LANGUAGE_NOT_SUPPORTED`.
  - `voice`: bỏ trống là giọng mặc định (moov-app hiện không gửi).
  - `speed`: hệ số so với tốc độ thường, 0.5 đến 1.5. moov-app gửi 0.9 (trẻ nhỏ đọc chậm hơn một chút).
- Phản hồi 200: BYTE audio trong thân, `Content-Type: audio/wav`, `audio/mpeg` hoặc `audio/mp4`. moov-app không tin Content-Type: nó nhận loại thật từ nội dung file (wav, mp3, m4a). KHÔNG dùng ogg (iOS không phát). Tối đa 5 MiB; nên trả file ngắn, mono, 22 kHz trở xuống.
- Lỗi: 400 `INVALID_REQUEST` (chữ rỗng hay quá dài), 400 `LANGUAGE_NOT_SUPPORTED`, 400 `VOICE_NOT_FOUND`; 402 hết credit của tài khoản Moov (moov-app dừng job, không thử lại); 401 hoặc 403 sai khoá. Mã khác hay 5xx: moov-app thử lại tối đa 3 lần (chờ 2, 4 phút).
- Thời gian: moov-app chờ tối đa 30 giây mỗi lượt (kết nối 3 giây). Gọi tuần tự, MỘT lượt mỗi đoạn chữ. Mỗi khoá Scratch Jr tối đa 300 đoạn và 30.000 ký tự mỗi lần xuất bản. Extension `text2speech` gọi theo từng câu khi em chạy dự án, tối đa 2 lượt cùng lúc, nên nên nhanh (vài giây) và nên cache theo (chữ, ngôn ngữ, giọng, tốc độ).
- Chưa cần: dịch, lọc chữ trẻ em, nhiều giọng, SSML.
- Giọng đọc tiếng Việt cho trẻ nhỏ cần rõ, chậm, tự nhiên; đây là chỗ chất lượng quyết định (ba khoá bán cho phụ huynh).

### 8.2 AI Coding Buddy: `POST /api/moov-app/code/buddy` (ưu tiên cao)

Em đang làm bài dự án trong Sân khấu Bé (`BLOCK_JR`), Sân khấu Khối (`BLOCK_STAGE`) hoặc Xưởng App (`APP_BUILDER`) bấm "Hỏi Buddy" và gõ một câu hỏi tự do ("làm sao cho con mèo đi tới?", "sao nhân vật không nhảy?"). Khác `activities/hint` ở chỗ em hỏi tự do, không phải "em làm sai thì gợi ý bậc 1 tới 3". Dùng chung tóm tắt dự án với mục 3.1.

- Request JSON:
```json
{
  "tool": "BLOCK_STAGE",
  "language": "vi",
  "question": "làm sao cho nhân vật đi theo chuột?",
  "project_summary": { "blocks": 12, "sprites": 2, "opcodes": {"event_whenflagclicked": 1, "motion_movesteps": 3}, "events": ["event_whenflagclicked"], "checks": [{"kind": "opcode", "name": "motion_movesteps", "ok": true}] },
  "rubric": { },
  "history": [ {"question": "...", "answer": "..."} ],
  "image": { "media_type": "image/png", "data": "<base64>" }
}
```
  - `tool`: `BLOCK_STAGE`, `BLOCK_JR` hoặc `APP_BUILDER`. `language`: ngôn ngữ trả lời (`vi` hoặc `en`).
  - `question`: chữ em gõ, tối đa 300 ký tự (`ai.buddy_question_max_chars`), đã qua bộ lọc chữ trẻ em.
  - `project_summary` và `rubric`: cùng hình dạng như `student_answer.project` và `activity.content.rubric` ở mục 3.1 (tóm tắt CẤU TRÚC: số lần mỗi opcode, loại thành phần, sự kiện, tiêu chí đạt hay chưa). KHÔNG có file dự án, lời giải, tên nhân vật hay chữ em gõ trong dự án.
  - `history`: tối đa 2 lượt hỏi đáp gần nhất của bài này.
  - `image`: chỉ có khi em gửi ảnh chụp màn hình và setting `ai.buddy_image_enabled` bật (mặc định TẮT). Là ảnh png hoặc jpeg đã bỏ siêu dữ liệu, tối đa 2 MiB. Làm phần ảnh SAU CÙNG; bản không ảnh dùng được ngay.
- Phản hồi 200: `{"answer": "..."}`, tối đa 1500 ký tự (moov-app cắt nếu dài hơn).
- Quy tắc cho model:
  - Dạy em tự làm: giải thích khái niệm và chỉ KHỐI nào cần dùng (tên khối đúng theo công cụ: opcode ScratchJr trong `JrInspector.OPCODES`, opcode Scratch trong `Sb3Inspector`, thành phần và sự kiện của Xưởng App), không dán nguyên chương trình hoàn chỉnh và không đưa lời giải của bài.
  - Câu ngắn, xưng "em", khuyến khích; trẻ 5 đến 8 tuổi (Sân khấu Bé) thì câu cực ngắn.
  - Câu hỏi ngoài chủ đề (không liên quan dự án hay lập trình) thì từ chối lịch sự và quay lại bài. Câu hỏi hỏi thông tin cá nhân, địa chỉ, liên hệ thì không trả lời.
  - moov-app tự chặn câu trả lời lặp lại lời giải thích của bài gốc và tự hoàn credit khi lỗi; dev ai-service không cần làm phần này.
- Lỗi: như `activities/hint` (400 `INVALID_REQUEST`, 422 khi model hai lần đều hỏng, 402, 401/403). moov-app chờ tối đa như hint (`hintDeadlineMs`).

### 8.3 Dịch bài dự án: mở rộng `POST /api/moov-app/activities/translate` cho `BLOCK_STAGE`, `BLOCK_JR` (ưu tiên trung bình)

Hiện `SUPPORTED_TYPES` có `APP_BUILDER` nhưng không có `BLOCK_STAGE` và `BLOCK_JR`, nên dịch khoá sang ngôn ngữ khác thì hai loại này giữ nguyên bản gốc. Khi thêm loại vào mục 2 (sinh bài), thêm luôn vào dịch.

- moov-app CHỈ gửi `content` rút gọn: `{"prompt": [khối...], "explanation": "..."}` (đề bài và lời giải thích); dự án mẫu, rubric, id và media ở lại moov-app, AI không thấy và không được đổi. Với `type` là `BLOCK_STAGE`, `BLOCK_JR`, `APP_BUILDER`.
- Phản hồi giữ nguyên hình `{ activity: { title, content: { prompt, explanation } } }`: cùng số khối `prompt`, cùng loại khối, chỉ dịch khối `TEXT`. moov-app bỏ mọi trường khác và giữ đề gốc nếu số khối hay loại khối lệch.
- Giữ nguyên tên khối lệnh, tên opcode và tên thành phần trong dấu huyền (ví dụ `motion_movesteps`, `Button.Click`), vì em vẫn tìm khối đó trong công cụ (giao diện công cụ có bản Việt và Anh, xem tên khối theo ngôn ngữ giao diện). Nếu tên khối có bản dịch chính thức trong giao diện thì ghi tên dịch kèm tên gốc trong ngoặc.

### 8.4 Dịch câu ngắn cho `translate` của Sân khấu Khối và `Translator` của Xưởng App (chỉ cần kiểm)

Không cần endpoint mới: moov-app gọi lại `POST /api/moov-app/texts/translate` với MỘT ô (`key = "t"`, `max` là trần độ dài, ai-service tự nhận ra ngôn ngữ nguồn), ngôn ngữ đích trong `vi, en, ja, ko, zh` (setting `stage_ai.languages`). Cần dev ai-service kiểm:

- [ ] Ô một câu rất ngắn ("hello", "con mèo") dịch đúng và nhanh (vài giây). moov-app gọi từ request của em khi chạy dự án, nên chậm là em phải chờ.
- [ ] `ja`, `ko`, `zh` được nhận làm ngôn ngữ đích (moov-app khoá hiện chỉ dịch `vi`, `en`, nhưng extension dịch cho phép năm ngôn ngữ).
- [ ] Ô không dịch được (ví dụ chữ vô nghĩa) vắng trong `translations` và có trong `skipped`, như hợp đồng hiện tại (moov-app báo "không dịch được").
- [ ] Cache theo (ngôn ngữ đích, chữ gốc) vẫn đúng khi một em chạy lại dự án nhiều lần.

## 9. Chấm phát âm: cần thống nhất hợp đồng (ưu tiên cao, đang chặn luyện nói)

Hiện hai bên làm hai kiểu khác nhau, nên luyện nói trên prod chưa chạy (`ai.pronunciation_enabled` tắt):

- **moov-app đã viết** (plan GĐ2 mục 6.1, `HttpAiGateway.pronounce`): em ghi âm trong app, moov-app nhận audio (tối đa 1 MB, 15 giây) và gọi `POST /v1/pronunciation` multipart với `text`, `language` và file `audio`; mong nhận `{"score": 0..100, "words": [{"text", "score", "phonemes": [{"ipa", "score"}]}], "tips": [{"word", "ipa", "text"}]}`. Audio không lưu.
- **ai-service đã viết** (`src/http/moov-app.ts`): `POST /api/moov-app/pronunciation/warrant` cấp vé cho app gọi máy chấm Alibaba bằng SDK ngay từ trình duyệt, rồi `POST /api/moov-app/pronunciation/feedback` nhận kết quả chấm của Alibaba và trả lời nhận xét dễ hiểu cùng danh sách từ cần sửa (`focus_words`).

Hai thiết kế không nối được với nhau: đường `/v1/pronunciation` mà moov-app gọi không tồn tại ở ai-service.

**Đề nghị.** Dùng thiết kế đã có của ai-service (vé và nhận xét), vì audio không đi qua máy chủ moov-app (tốt cho dữ liệu trẻ em) và không phải dựng thêm máy chấm. Nếu dev ai-service đồng ý, nhóm moov-app sửa phía mình:

1. Web gọi `warrant` qua api của moov-app (moov-app chuyển tiếp, không để lộ khoá), nhận vé, chấm bằng SDK Alibaba trong trình duyệt.
2. Web gửi kết quả chấm cho moov-app, moov-app gọi `feedback` rồi trả điểm, từ cần sửa và lời nhận xét cho em.
3. moov-app bỏ nhánh `/v1/pronunciation` và phần nhận audio.

Việc dev ai-service cần trả lời: (a) có đồng ý thiết kế vé và nhận xét không; (b) tài liệu hợp đồng cuối cùng của `warrant` và `feedback` (trường, giới hạn, mã lỗi, thời hạn vé, ngôn ngữ hỗ trợ ngoài `en`) để nhóm moov-app viết đúng; (c) chi phí mỗi lượt để moov-app đặt giá `ai.cost_pronunciation`. Nếu không đồng ý, nói rõ để hai bên chọn lại.

## 10. Việc tuỳ chọn và việc chỉ cần kiểm

- **Lời nhận xét Parent Pulse (tuỳ chọn).** moov-app gửi email báo cáo tiến độ cho phụ huynh (khi em xong chặng, nộp thử thách chặng, thi thử hay thi chứng chỉ). Hiện dùng mẫu chữ cố định. Nếu muốn lời nhận xét viết tự nhiên theo ngôn ngữ phụ huynh, cần một endpoint kiểu `POST /api/moov-app/reports/comment` nhận số liệu tổng hợp (không tên em) và trả 2 đến 3 câu. KHÔNG chặn gì; làm sau cùng hoặc bỏ.
- **`code/debug` (đã có endpoint).** ai-service đã có `POST /api/moov-app/code/debug` cho bài `CODE_TEXT` (Python, JavaScript). moov-app giữ `ai.code_debug_enabled` TẮT cho tới khi dev ai-service xác nhận hợp đồng `{language, code, error, task, failedTests}` và `{explanation, line}` đúng với bản ai-service hiện tại (`failedTests` tối đa 5 test không ẩn, mỗi test `{input, expected, actual}`). Chỉ cần xác nhận hoặc báo khác biệt.
- **Không bắt buộc, làm sau:** chấm bài viết IELTS (`WRITING`) tự động; dịch giao diện sang `fr`, `ja`, `ko` (AI dịch nháp, người bản ngữ duyệt); đọc ảnh chụp khối lệnh (xem mục 8.2).
