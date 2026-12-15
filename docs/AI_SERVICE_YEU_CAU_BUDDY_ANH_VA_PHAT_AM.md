# Yêu cầu ai-service từ Moov App (sau PR #43, 14/12)

Gửi dev ai-service. Moov App đã làm xong phần mình cho PR #43 (difficulty/avoid, TTS retry, EXAM 7 loại). Còn hai tính năng bên Moov App đã có code nhưng đang TẮT vì ai-service chưa có. Khi nào xong, báo để bên Moov bật cờ.

## 1. Buddy đọc ảnh (`ai.buddy_image_enabled`) — cần làm

Hiện `POST /api/moov-app/code/buddy` trả 400 `INVALID_REQUEST` khi có `image`. Moov App gửi thêm trường tuỳ chọn:

```json
{
  "tool": "...", "language": "...", "question": "...",
  "project_summary": "...", "rubric": "...", "history": [{"question": "...", "answer": "..."}],
  "image": { "media_type": "image/png", "data": "<base64>" }
}
```

- `image` chỉ có khi em gửi ảnh chụp màn hình. Ảnh đã bỏ siêu dữ liệu (EXIF) phía Moov.
- `media_type`: `image/png` hoặc `image/jpeg`. Cần chốt trần dung lượng (Moov đang giới hạn ảnh nhỏ, xin dev báo trần ai-service nhận).
- Trả về như cũ: `{ "answer": "..." }`. Moov cắt `answer` ở 1.500 ký tự.
- Không có `image` thì hành vi y như hiện nay.
- Timeout Moov chờ: 20 giây.

Câu hỏi cho dev: ảnh có bị ai-service lưu hay ghi log không? (Mong muốn: không lưu, không log nội dung ảnh, vì là ảnh em chụp.)

## 2. Chấm phát âm (`ai.pronunciation_enabled`) — cần làm hoặc chốt hướng

PR #43 mục 9 nói `pronunciation/warrant` và `pronunciation/feedback` (Alibaba SDK, app giữ khoá) đã vào main nhưng sếp dời, chưa có key thì 503. Moov App KHÔNG dùng thiết kế đó. Moov App gọi hợp đồng "gửi file ghi âm lên server":

`POST /v1/pronunciation` (multipart/form-data), header `X-Request-Id`:

| Phần | Nội dung |
|---|---|
| `text` | câu em phải đọc |
| `language` | mã ngôn ngữ của câu |
| `audio` | file ghi âm, content-type `audio/wav`, `audio/webm` hoặc `audio/mp4` (m4a), ≤ `ai.audio_max_bytes` |

Trả về:

```json
{
  "score": 0-100,
  "words": [{ "text": "...", "score": 0-100, "phonemes": [{ "ipa": "...", "score": 0-100 }] }],
  "tips": [{ "word": "...", "ipa": "...", "text": "..." }]
}
```

Việc cần ở ai-service:
1. Chốt đường dẫn. Mong muốn đưa vào nhóm `/api/moov-app/pronunciation` cho thống nhất với các endpoint khác (Moov sẽ đổi đường dẫn theo; hiện Moov đang gọi `/v1/pronunciation`).
2. Chọn bộ chấm không cần app giữ khoá (Alibaba bản quốc tế không kích hoạt được). Nếu cần dùng engine khác, báo để Moov biết độ dài audio tối đa và ngôn ngữ hỗ trợ.
3. Không lưu file ghi âm sau khi chấm (giọng em là dữ liệu của trẻ em).
4. Mã lỗi: nói rõ lỗi nào thử lại được (502/503) và lỗi nào không (audio hỏng, 422).

Nếu chưa có lịch, xin dev trả lời mốc dự kiến để Moov giữ tính năng tắt.

## 3. Câu hỏi nhỏ, không chặn việc gì

- `avoid` (≤30 đề đã có) Moov gửi gộp mọi độ khó, lấy 30 câu mới nhất. Ai-service có muốn dedup theo từng độ khó (`EASY`/`MEDIUM`/`HARD`) không? Nếu có, Moov sẽ gửi `avoid` riêng theo độ khó.
- Giọng đọc mặc định tiếng Việt là `may_vi` (nam). Nếu muốn đổi mặc định phía ai-service thì báo; nếu không Moov sẽ gửi `voice` theo từng khoá.
- Gợi ý cho bài dự án (`APP_BUILDER`, `BLOCK_STAGE`, `BLOCK_JR`): Moov đã có code gửi `student_answer.project` (tóm tắt khối, không có file dự án) và công tắc `ai.project_hint_enabled` đang tắt. Khi ai-service nhận loại bài này ở `activities/hint`, báo để bật.

## Trạng thái cờ bên Moov App

| Cờ | Trạng thái | Chờ gì |
|---|---|---|
| `ai.code_debug_enabled` | có thể bật | không chờ gì |
| `ai.buddy_image_enabled` | tắt | mục 1 |
| `ai.pronunciation_enabled` | tắt | mục 2 |
| `ai.project_hint_enabled` | tắt | mục 3 (gợi ý dự án) |
