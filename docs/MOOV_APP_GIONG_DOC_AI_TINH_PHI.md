# Yêu cầu: Giọng đọc AI cho mọi khoá, trung tâm trả bằng credit

Ngày 22/12/2026. Trạng thái: api và web viết xong ngày 22/12, chưa chạy với giọng Google thật qua ai-service (ai-service phải deploy trước). Cách làm đã chốt ghi ở `AGENTS.md`, mục "Giọng đọc AI trả bằng credit của trung tâm". Phần ai-service: `moovpark-ai-service/docs/GOOGLE_TTS_YEU_CAU.md` (deploy trước).

## Đã chốt

- Mọi khoá đều dùng được Giọng đọc AI, không chỉ khoá Sân khấu Bé.
- Trung tâm trả bằng credit của trung tâm (1 credit = 1 USD hoặc 25.000đ), không dùng Kim cương của học sinh.
- Giá: **1 credit / 3.000 ký tự** (đổi 24/12, V163: tiền TTS không quá 10% tiền thu), làm tròn lên. Phần ký tự dư giữ cho lần sau.
- Bật chức năng không mất phí. Trả theo từng khoá, lúc tạo giọng. Chỉ OWNER được xác nhận.
- Học sinh nghe lại không giới hạn, không tốn thêm.
- Giọng: vi `vi-VN-Chirp3-HD-Despina`, en `en-US-Chirp3-HD-Aoede`. ja, ko, zh để sau.
- Sân khấu Khối giữ như hiện tại: không gửi `voice`, ai-service dùng DashScope.

## Hiện trạng

- `CoursePublishService` chỉ đặt `readAloud` khi khoá có bài `BLOCK_JR`, có Bí kíp (`guide`), có khối `SAY` trong `CONTENT`, hoặc có lời mở đầu.
- Khoá có cờ đó thì xuất bản là tự xếp job TTS, không thu phí.
- Production ngày 22/12: 18 khoá đã xuất bản, 237 file TTS (đều tiếng Việt, giọng DashScope).

### Độ dài khoá thật và giá

Đo trên bản xuất bản mới nhất: khối `TEXT`, `SAY`, `STEP` trong `prompt` và `blocks`, gồm các bản dịch, đã bỏ chữ trùng. Đây là chữ gốc còn ký hiệu markdown và cả bài thi, chưa gồm Bí kíp và lời mở đầu, nên chỉ là ước tính. Vốn tính 30 USD / 1 triệu ký tự, 26.000đ/USD.

| Khoá | Ký tự | Credit | Trung tâm trả | Vốn Google |
|---|---|---|---|---|
| Dài nhất | 346.244 | 35 | 875.000đ | 270.000đ |
| Khoá đang có đọc to | 222.567 | 23 | 575.000đ | 174.000đ |
| Khoá Toán lớn nhất | 58.053 | 6 | 150.000đ | 45.000đ |
| Khoá cỡ giữa | khoảng 30.000 | 3 | 75.000đ | 23.000đ |

Hầu hết khoá có cả vi và en, nên cho chọn ngôn ngữ cần tạo để giảm phí.

## Luồng của trung tâm

1. Ở Studio, khoá đã xuất bản có mục **Giọng đọc AI**. OWNER bật và chọn ngôn ngữ (vi, en).
2. App báo giá: số ký tự chưa có audio, ký tự dư đang có, số credit phải trả, số dư, số đoạn bị bỏ qua và lý do. Có nút nghe thử giọng bằng câu mẫu cố định, gồm một câu lẫn tiếng Việt và tiếng Anh; file mẫu tạo sẵn, không gọi TTS mỗi lần bấm.
3. OWNER xác nhận: trừ credit và xếp job trong cùng transaction.
4. Studio hiện tiến độ như `ReadAloudStatus`.
5. Xuất bản lại: không tự trừ credit. Chữ mới nằm trong ký tự dư thì tự tạo; vượt thì báo OWNER xác nhận.
6. Không bật, thiếu credit hay TTS lỗi: khoá vẫn xuất bản và học bình thường.

TEACHER xem được trạng thái và giá, không xác nhận được.

## Quy tắc tính tiền

- Đếm trên chữ thuần sẽ gửi TTS (`ReadAloudText.plain`), theo từng ngôn ngữ. Chữ trùng trong khoá tính một lần. Chữ đã có audio không tính.
- `credit = ceil(max(0, ký tự cần tạo - ký tự dư) / read_aloud.chars_per_credit)`.
- Ký tự dư là của trung tâm, dùng được cho mọi khoá.
- Server tính lại giá khi xác nhận. Client gửi số credit đã thấy; khác thì 409 và trả giá mới.
- Khoá dòng trung tâm khi trừ. Mỗi đơn có `requestId`; bấm lặp không trừ hai lần.
- Thử lại do lỗi không trừ thêm.
- Khi job kết thúc: không tạo được audio nào thì hoàn credit và trả lại ký tự dư đã dùng. Tạo được một phần thì ký tự chưa tạo cộng vào ký tự dư.

Ví dụ: cần 12.500 ký tự, chưa có dư: trả 5 credit, còn dư 2.500. Sửa bài thêm 320 ký tự: trả 0 credit, còn dư 2.180.

## Việc cần làm: api

1. **Bật theo khoá.** Lưu ở bảng khoá, không ghi vào snapshot (snapshot bất biến), để khoá đã xuất bản bật được ngay. Lúc phát, khoá đọc to khi đã bật hoặc snapshot cũ có `readAloud`.
2. **Bỏ tự tạo miễn phí.** `ReadAloudJobs.onPublished` chỉ xếp job khi khoá đã bật và ký tự dư đủ. Nút "Dựng lại" hiện có (`POST /api/admin/ai/read-aloud/courses/{id}`) cũng phải qua luồng này, không thì TEACHER tạo được giọng miễn phí.
3. **Sổ credit.** Thêm method trừ và hoàn vào `CreditLedger`; thêm hai loại dòng sổ, sửa `ck_credit_ledger_type` và `ck_credit_ledger_sign`. Khoá chống lặp theo id đơn. Kiểm các màn Ví, báo cáo và xuất file có hiện loại mới.
4. **Đơn tạo giọng và ký tự dư.** Bảng đơn (khoá, bản xuất bản, ngôn ngữ, ký tự, credit, trạng thái, job, người xác nhận) và số ký tự dư của trung tâm.
5. **Gửi giọng.** `ReadAloudRunner` gửi `voice` theo ngôn ngữ, đọc từ setting. Ngôn ngữ chưa có giọng thì không báo giá, không tạo.
6. **Trần.** Trần hiện tại không đủ cho khoá thật:

| Setting | Hiện tại | Đề xuất |
|---|---|---|
| `read_aloud.max_chars_per_text` | 400 | 1000 (trần của api TTS) |
| `read_aloud.max_texts_per_course` | 300 | 2000 |
| `read_aloud.max_chars_per_course` | 30.000 | 400.000 |
| `read_aloud.max_chars_per_job` | 60.000 | 800.000 (gấp đôi trần khoá: tính cả lần gọi lỗi) |
| `read_aloud.chars_per_credit` | chưa có | 3.000 (V163, trước là 10.000) |

   Đoạn dài hơn 1.000 ký tự bỏ qua, không tính tiền, và báo rõ số đoạn. Kiểm `SettingValidator` có cho các giá trị này.

7. **Chữ không nên đọc.** Bỏ khối mã trong dấu ``` khỏi `ReadAloudText.plain` (khoá lập trình có nhiều). Chữ có khối mã sẽ đổi hash, audio cũ của riêng các chữ đó không dùng lại được.
8. **Bài thi.** Không tạo giọng và không hiện nút loa ở bài học `EXAM`: đọc to đề sẽ làm lộ phần cần đọc hiểu. Khoá đang có đọc to thì giữ nguyên. Bổ sung 26/12/2026: câu đọc to của bài Luyện nói không có file giáo viên thì được tạo giọng và tính tiền ở mọi bài học, kể cả bài thi, vì em phải đọc to câu đó và đề có nút "Nghe mẫu". Trước đó Moov trả tiền phần này. Cùng ngày chốt bỏ giọng của trình duyệt ở mọi chỗ học: không có file giáo viên và chưa tạo giọng AI thì không có nút nghe.
9. **Tự đọc.** `autoplay` chỉ giữ cho khoá thoả điều kiện cũ (`BLOCK_JR`, Bí kíp, `SAY`, lời mở đầu). Khoá khác chỉ đọc khi em bấm loa.

## Việc cần làm: web

- Studio: mục Giọng đọc AI thay cho dòng `ReadAloudStatus` (bật, chọn ngôn ngữ, báo giá, xác nhận, tiến độ, lỗi). Thiếu credit thì có nút tới trang nạp.
- Màn Ví: tên hai loại dòng sổ mới (vi, en).
- Moov admin: sửa được giá và giọng ở Settings.

## Audio cũ

237 file giọng DashScope vẫn phát, không tính tiền. Chữ mới dùng giọng Google, nên khoá đó sẽ có hai giọng. Cho OWNER chọn **Tạo lại toàn bộ bằng giọng mới**, tính tiền mọi ký tự. Audio hiện tra theo ngôn ngữ và hash, mỗi chữ một bản (`ux_media_assets_source`), nên cần lưu thêm tên giọng và chỉ thay file cũ khi file mới đã xong.

## Chủ dự án chốt thêm (22/12)

1. Kho Moov hiện chưa có khoá nào nên bản đầu không làm luồng riêng. Khi có: Moov trả, trung tâm dùng khoá đó nghe miễn phí. Bản đầu chỉ cần chặn trung tâm trả tiền cho khoá không phải của mình.
2. Trung tâm bán lẻ của Moov (Future Education, `shop_credit_exempt`) trả credit như trung tâm khác. Cờ này chỉ miễn credit cho mã từ đơn mua, không miễn cho giọng đọc.
3. Khoá ngoại ngữ có chữ lẫn hai thứ tiếng trong một đoạn: chấp nhận giọng của ngôn ngữ khoá đọc cả đoạn ở bản đầu. Màn báo giá phải cho nghe thử trước khi trả.

## Nghiệm thu

- Báo giá khớp số đã trừ; xác nhận lặp và song song chỉ trừ một lần; hai khoá xác nhận cùng lúc không làm số dư âm.
- Hoàn đủ khi hỏng cả lượt; tính đúng ký tự dư khi hỏng một phần.
- Xuất bản lại không sửa chữ: 0 ký tự, 0 credit.
- TEACHER không trừ được credit, kể cả gọi thẳng endpoint cũ. Trung tâm A không thấy hay trả cho khoá của trung tâm B.
- Khoá chưa bật vẫn xuất bản và học như trước. Khoá có 237 file cũ vẫn phát được.
- Sân khấu Khối không gửi `voice`.

## Thứ tự deploy

1. ai-service có Google TTS (không đổi hành vi).
2. moov-app api và web.
3. Thử một khoá nhỏ trên production: báo giá, trừ credit, nghe hai giọng, đối chiếu sổ. Sau đó mới báo cho các trung tâm.
