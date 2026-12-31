# Moov App — Kế hoạch triển khai Giai đoạn 2

**Phạm vi:** các màn có nhãn GĐ2 trong Figma v3, cộng việc đổi đăng nhập học sinh sang chỉ email (Lát 0).
**Nguồn:** Figma v3 "Moov App — UI" (https://www.figma.com/design/47v7ZQFYYuFbmNDXzrleRZ); nguồn HTML ở `docs/design/v3/`, sơ đồ trang V0-01, luồng V0-02. Spec gốc `../docs/MoovApp_Technical_Business_Spec.docx` (phần 2.2.B ví AI, phần 5 AI, phần 7.1 chống lạm dụng AI). Plan GĐ1 ở `docs/MOOV_APP_GIAI_DOAN_1_PLAN.md` (kiến trúc mục 4, quy tắc chung).
**Người làm:** 1 dev + AI agent. Engine AI do bạn làm AI làm riêng, cắm vào cổng `AiGateway` (mục 6).
**Cập nhật:** 2026-11-19 (chủ dự án duyệt plan).

Đọc text các frame từ nguồn HTML trong `docs/design/v3/`, không đọc qua Figma MCP (gói Starter chỉ có khoảng 20 lượt đọc mỗi tháng).

---

## Tiến độ

Chỉ ghi việc đã xong và đã kiểm tra. Cập nhật mục này mỗi khi xong một lát.

**Đang ở:** 28/11 (khuya). Hết các lát của GĐ2 (U7 tới U12, A7 tới A9). A9 (Moov admin: màn Doanh thu AI với tổng quan theo tháng và hàng chờ rút tiền (Moov chuyển khoản tay rồi bấm "Đã chuyển khoản", hoặc từ chối kèm lý do, tiền hoàn về ví trung tâm), hai nhóm cài đặt AI (giá và giới hạn cho học sinh, gói AI Credit và tỉ lệ chia), thư viện thế giới) xong, đã review (sửa: xử lý xong dòng cuối của trang cuối thì về trang cuối thật, tab đã xử lý xếp mới nhất trước, focus bàn phím ở ô tải ảnh, lý do từ chối ngắn có báo lỗi, lưu cài đặt một nhóm lỗi một phần có nhắc kiểm tra lại, dừng giọng mẫu trước khi thu âm). e2e `moov-ai-revenue.spec.ts`, `moov-worlds.spec.ts`. Kiểm tra cuối 28/11: toàn bộ test api 1178 xanh; toàn bộ e2e 192 xanh (desktop và phone; `library.spec.ts` được sửa theo form tạo lô 4 bước, test cũ lỗi thời từ trước). Việc còn lại: hỏi chủ dự án trước khi push. Trước đó, A8b (trình soạn bài học có loại "Luyện nói" (SPEAKING: đề bài tuỳ chọn, tới 20 câu, giọng mẫu tuỳ chọn) và công tắc Auto-Hint cho trắc nghiệm, điền từ, đáp số ngoài đề thi; dịch khoá (V6-05) đã có từ A8a; điểm Nói ở báo cáo học sinh (V5-11) đi cùng điểm theo phần của đề, không cần màn riêng) xong, đã review (sửa kèm: form nạp credit nói đúng cổng PayPal hay VNPAY, gửi lặp đơn nạp cũ không bị chặn khi đổi nước, đặt PIN xong mở khoá lỗi vẫn sang ô nhập PIN, gợi ý đã nhận tải lỗi thì có thông báo và thử lại, bấm đúp nút thu âm không mở hai micro, bảng hết AI Credit không lặp ở từng câu). e2e `speaking-editor.spec.ts`. Tiếp theo: A9. Trước đó, A7 (Ví & Thanh toán có ví doanh thu AI: số dư VND, đã nhận, đang chờ chi trả, sổ, "Rút tiền" xin Moov chuyển khoản, "Đổi sang Pass Code" theo `topup.vnd_per_credit`, danh sách yêu cầu rút; nạp PayPal đã có từ U7; Stripe và VietQR vẫn hoãn) xong, đã review (sửa: Firefox thu Ogg bị api từ chối nên chọn webm hay mp4 rõ ràng, micro không kẹt khi `MediaRecorder` lỗi, số thập phân báo lỗi ngay trên ô, lỗi tải yêu cầu rút có thông báo, lỗi đổi trang sổ không mất cả thẻ). e2e `ai-revenue.spec.ts`. Tiếp theo: A8. Trước đó, U12b (bài SPEAKING: thu âm từng câu bằng micro trình duyệt, chấm qua `POST /api/student/ai/pronunciation`, hiện điểm từng từ và âm, mẹo đọc, điểm cao nhất; cả trong bài học và phòng thi; chip AI Credit ở thanh trên; "Đi làm" của nhiệm vụ luyện nói về bản đồ) xong, đã review (sửa: micro không bật lại khi em rời màn trong lúc chờ quyền hay bấm đúp, trần thu âm lấy từ `ai.audio_max_seconds` qua `ai/status` thay vì số cứng, đặt PIN xong mà mở khoá lỗi vẫn sang màn nhập PIN, `GET .../hints` kiểm khoá học và bài, webhook PayPal tìm đơn theo mã đơn PayPal khi kết quả chưa rõ). e2e `speaking.spec.ts` (micro giả của Chromium). Chưa làm: soạn bài SPEAKING ở Studio và điểm Nói ở báo cáo (A8), e2e phòng thi có phần Nói (api đã có test). Tiếp theo: A7. Trước đó, U12a (gợi ý AI trong bài học, AI Credit và nhật ký AI ở `/parent`, trang trả tiền công khai cho phụ huynh `/pay/ai/<token>` và kết quả `/payments/ai/<orderId>`) xong, đã review (sửa: gợi ý đã nhận mất khi làm lại bài nên xin bước kế tiếp bị 409, qua `GET /api/student/courses/{c}/activities/{a}/hints`; nút Mua im lặng khi đơn cũ đã trả hay hết hạn, khoá nút kẹt khi quay lại bằng Back; khoá phụ huynh xoá cả nhật ký và sổ credit khỏi cache; phân trang không nháy; trang kết quả thôi hỏi sau khoảng 2 phút). e2e `ai.spec.ts`, `parent.spec.ts`. Chưa làm: chấm phát âm trong bài luyện nói và phòng thi, chip AI Credit ở thanh trên, "Đi làm" cho nhiệm vụ luyện nói (U12b). Tiếp theo: U12b. Trước đó, U11 (`/parent`: đặt PIN bằng OTP email rồi tự mở khoá, nhập PIN, tổng quan 1/7/30 ngày, khoá và hạn dùng, cài đặt cho con, thiết bị, về app của con) xong, đã review (sửa: gửi lại mã OTP, so sánh độ chính xác không coi kỳ trước thiếu là 0%, giá trị cài đặt ngoài danh sách vẫn hiện, hết phiên phụ huynh giữa chừng về ô nhập PIN, khoá xong mới xoá dữ liệu). e2e `parent.spec.ts`. Tiếp theo: U12. Trước đó, U10 (`/notifications`: hộp thư và lịch sử học cạnh nhau; chuông có số chưa đọc ở thanh trên qua `GET /api/student/notifications/unread-count`; "Tuần này" lọc theo ngày api trả, không theo đồng hồ máy) xong, đã review (sửa: múi giờ trung tâm, endpoint đếm nhẹ, làm mới lịch sử sau khi học). e2e `notifications.spec.ts`. Thách đấu trong thông báo của Figma là GĐ3. Tiếp theo: U11. Trước đó, U9 (sổ tay `/vocab`: lọc theo khoá, tab Tất cả/Hay sai/Đã thuộc, tìm, Ôn nhanh; nút Ôn lại/Đã thuộc ở thẻ từ trong bài học gửi `{again:[…]}`; nhiệm vụ ôn từ mở `/vocab?filter=WRONG`) xong, đã review (sửa: trang rỗng khi danh sách co lại, lỗi tải đầu không báo "sổ trống", tìm kiếm có debounce, nút đánh giá chỉ ở bài học của em). e2e `vocab.spec.ts`. Tiếp theo: U10. Trước đó, U8 (cửa hàng `/shop`: trang phục, khung, theme; mua, mặc, bỏ; trang phục và khung hiện ở hồ sơ) xong, đã review (sửa: số dư cửa hàng làm mới sau khi nhận thưởng và sau khi kích hoạt mã, lỗi mua không bám sang món khác, hai số B21 vào `platform_settings` V59, khoá nước thanh toán chỉ xét đơn của trung tâm, ghi chú VND ở Tổng quan Moov admin), e2e `shop.spec.ts`. Chưa làm của U8: theme chưa áp lên bản đồ (hiện chỉ mua và chọn), thanh trên chưa hiện chip AI Credit (U12). Tiếp theo: U9. Trước đó, U7 (nhiệm vụ hằng ngày, rương tuần và chặng, chip năng lượng và cấp ở thanh trên, thẻ nhiệm vụ ở trang chủ) xong, đã review (sửa: `/quests` khi chưa đăng nhập, API khoá nước thanh toán cả với đơn FAILED/CANCELLED còn trả được, đọc lại nước sau khi có khoá, giao diện nạp credit và Moov admin theo tiền tệ của cổng, `schema.d.ts` sinh lại), e2e 40/40 (quests, wallet, moov-admin, auth), toàn bộ test api 1176 xanh. Chưa làm của U7: chấm thông báo và AI Credit ở thanh trên (đi cùng U10 và U12), nút "Đi làm" cho nhiệm vụ ôn từ và luyện nói (U9, U12). Tiếp theo: U8. Trước đó, B21 xong phần PayPal (trung tâm ngoài VN nạp USD qua PayPal Orders v2; VN vẫn VNPAY; V55 `centers.billing_country`, V56 chụp cổng và tiền vào đơn, V57 `checkout_url`), đã review 2 lần (25/11 và 27/11, sửa: đối soát chốt đơn theo mã ĐƠN thay vì `result.orderRef()` rỗng làm đơn bỏ dở kẹt PENDING, `Options`/`OrderView`/danh sách Moov admin/thống kê có cổng, tiền tệ, số tiền nhỏ nhất; quốc gia ISO kiểm ở đăng ký; `center` không đọc bảng của `payment` nữa mà qua `BillingCountryGuard`; webhook PayPal có hạn mức theo IP; rule setting `topup.usd_cents_per_credit`; đối soát không đốt lượt hỏi lại của đơn thuộc cổng chưa cấu hình). STRIPE và VIETQR HOÃN theo `.specs/features/center-payment-routing/spec.md`. Chưa làm: ô USD trong màn Tổng quan Moov admin (api đã có `amountUsdCents`), giao diện nạp PayPal (A7). 26/11 (tối). B19b xong phần api: dịch cả khoá (`POST /api/admin/ai/translate`) và AI tạo cả khoá (dàn bài, sửa, sinh bài tập, tạo khoá nháp), theo `POST /api/moov-app/activities/translate` và `/courses/outline` của ai-service; chi tiết ở `AGENTS.md` mục "AI tạo cả khoá và dịch khoá" và mô tả ở mục B19b dưới đây. Kiểm tra: `StudioCourseIT` 10 test xanh. Việc sau: giao diện, đo chi phí thật để chỉnh hai trần mới. 26/11 (chiều). Gợi ý AI (B18) gọi endpoint THẬT `POST /api/moov-app/activities/hint` của `moovpark-ai-service` thay `/v1/hint` (hợp đồng mục 6 cũ, ai-service không làm): gửi cả bài và câu trả lời sai, ai-service tự chấm lại; chỉ MCQ, FILL_BLANK, NUMERIC (bỏ MATCH, ORDER), `ai.hint_max_steps` 1 đến 3, đọc 20 giây. Kiểm tra: toàn bộ test api xanh (có `HttpAiGatewayTest`, `AiIT`, `HintContextsTest`, `SettingValidatorTest`); thử endpoint thật trên prod ai-service ra gợi ý đúng bậc. Chủ dự án mở rộng ngoại lệ quy tắc 1 cho mọi endpoint `/api/moov-app/*` (ghi ở `AGENTS.md`). ai-service đã có thêm dịch một bài (`/activities/translate`), dàn bài cả khoá (`/courses/outline`), đọc file (`/sources/extract`): B19b và "tạo cả khoá" làm theo các endpoint đó. 24/11. B20 (thư viện thế giới) xong, đã review, chưa commit; kiểm tra: `WorldControllerIT` và `StudioTreeIT` xanh. B19 (AI sinh bài cho Studio, phần api; dịch bài tách thành B19b) xong 24/11, đã review (sửa: multipart qua `UploadedFile`, cắt title/points/section của bản nháp, lỗi bất ngờ ở một bài không làm mất bài đã xong, chặn sớm khi thiếu `root-id`/`partner-id`, 402 và 401 không thử lại), đã commit; kiểm tra: toàn bộ 1131 test api xanh (có `StudioIT`, `StudioSourcesTest`, `HttpAiGatewayTest`), web chưa đụng (`schema.d.ts` chưa sinh lại, làm cùng lát UI A8). B19 theo endpoint THẬT của `moovpark-ai-service`, không theo `/v1/generate` ở mục 6 cũ. 23/11. B18 (cổng AI, chống lạm dụng, gợi ý và chấm phát âm, bài luyện nói) xong, đã review, đã commit (`cf7c3cc`); kiểm tra: 1111 test api xanh, web lint, typecheck, build xanh, e2e chưa chạy. 22/11. Lát 0, B11, B12 xong, đã review, đã commit trên `main` (`86c8a65`, `1587316`, `806c11b`), chưa push. B17 (ví AI Credit, phụ huynh nạp, chia 80/20) xong, đã review, đã commit (`01600ec`); kiểm tra: 1067 test api xanh, web lint, typecheck, build xanh, e2e chưa chạy. B16 (chế độ phụ huynh) xong, đã review, đã commit (`1637f7b`); kiểm tra: 999 test api xanh, web lint, typecheck, build xanh, e2e chưa chạy (không có phần AI: `aicredit`, `ai` chưa tồn tại, cờ `ai_enabled` đã lưu sẵn cho B18). B15 (thông báo trong app, nhắc khoá sắp hết hạn) xong, đã review, đã commit (`59e57ab`); kiểm tra: 939 test api xanh, web lint, typecheck, build xanh, e2e chưa chạy. B14 (sổ tay từ vựng) xong, đã review, đã commit (`e4d4b63`); kiểm tra: 891 test api xanh, web lint, typecheck, build xanh, e2e chưa chạy. B13 (cửa hàng vật phẩm) xong, đã review, đã commit (`14115e7`); kiểm tra: 867 test api xanh, web lint, typecheck, build xanh, e2e chưa chạy. Kiểm tra B12: toàn bộ test api (845 test xanh, gồm `EnergyQuestsIT`, `QuestProgressPurgerIT`), web lint và typecheck xanh, `schema.d.ts` đã sinh lại; e2e và build web chưa chạy lại sau ba lát này (máy thiếu RAM, ổ `/` đầy 100% nên không chạy được api dev, `schema.d.ts` sinh từ OpenAPI của test với Postgres nhúng; migration V41 chưa chạy trên DB dev, chạy khi có chỗ). Việc đang mở: (1) đếm trên prod học sinh có `phone_idx` mà không có email trước khi deploy Lát 0 (tài khoản chỉ có SĐT không đăng nhập được nữa, nhập email sẽ ra tài khoản mới trống); chủ dự án chưa chốt có làm đường gán email không. (2) Dashboard phụ huynh B16 sẽ dùng `StudentReports.dailyStats`, `lessonAccuracy`. (3) B14 và B18 bật nhiệm vụ ôn từ và luyện nói (đang `enabled = false`), B18 lọc luyện nói theo từng em. Tiếp theo: B21 (PayPal, Stripe, VietQR cho nạp credit).

| Lát | Nội dung | Trạng thái |
|---|---|---|
| Lát 0 | Đăng nhập học sinh chỉ bằng email, xoá đường SĐT và Zalo | Xong, đã commit (`86c8a65`) |
| B11 | Thời gian học, lịch sử học, cấp độ | Xong, đã commit (`1587316`) |
| B12 | Năng lượng, nhiệm vụ hằng ngày, rương | Xong, đã commit |
| B13 | Cửa hàng vật phẩm | Xong, đã commit (`14115e7`) |
| B14 | Sổ tay từ vựng | Xong, đã commit (`e4d4b63`) |
| B15 | Thông báo trong app, nhắc khoá sắp hết hạn | Xong, đã commit (`59e57ab`) |
| B16 | Chế độ phụ huynh | Xong, đã commit (`1637f7b`) |
| B17 | Ví AI Credit, phụ huynh nạp, chia 80/20 | Xong, đã commit (`01600ec`) |
| B18 | Cổng AI, chống lạm dụng, AI cho học sinh | Xong, đã commit (`cf7c3cc`) |
| B19 | AI sinh bài cho Studio (api) | Xong, đã review, đã commit |
| B19b | Dịch khoá (V6-05) và AI tạo cả khoá (api) | Xong api 26/11, đã commit (`b640848`); giao diện đã commit (`3a2bff4`) |
| B20 | Thư viện thế giới | Xong, đã commit |
| B21 | PayPal, Stripe, VietQR cho nạp credit | PayPal xong, đã review 27/11; Stripe, VietQR bỏ (chủ dự án chốt 30/11: không có) |
| U7 | Nhiệm vụ, rương, thanh trên (năng lượng, cấp) | Xong 27/11, đã review |
| U8 | Cửa hàng, trang phục ở hồ sơ | Xong 27/11, đã review |
| U9 | Sổ tay từ vựng, "Ôn lại / Đã thuộc" ở thẻ từ | Xong 27/11, đã review |
| U10 | Thông báo (chuông, hộp thư), lịch sử học | Xong 27/11, đã review |
| U11 | Chế độ phụ huynh: PIN, tổng quan, cài đặt | Xong 28/11, đã review |
| U12a | Gợi ý AI trong bài học, AI Credit và nhật ký AI của phụ huynh, trang trả tiền công khai | Xong 28/11, đã review |
| U12b | Luyện nói (thu âm, chấm phát âm) trong bài học và phòng thi, chip AI Credit | Xong 28/11, đã review |
| A7 | Ví doanh thu AI (rút, đổi sang credit) ở Ví & Thanh toán; nạp PayPal | Xong 28/11, đã review (Stripe, VietQR hoãn theo B21) |
| U12 | Nút Moov AI, gợi ý, luyện nói, nhật ký AI và nạp, trang trả tiền công khai, phần Nói ở phòng thi | Xong 28/11 (U12a, U12b ở dưới), đã review |
| A7–A9 | UI quản trị trung tâm, Studio, Moov admin | Xong 28/11 (A7, A8, A9 ở dưới), đã review |

---

## 1. Phạm vi và quyết định đã chốt (19/11)

Trong GĐ2:
- **Học sinh:** năng lượng (tiền ảo), cấp độ, nhiệm vụ hằng ngày, rương tuần, rương chặng (V2-01, V1-14); cửa hàng vật phẩm (V2-04, phần trang phục ở V2-03); sổ tay từ vựng (V2-05); thông báo và lịch sử học (V2-06).
- **Phụ huynh:** chế độ phụ huynh mở bằng PIN (V4-01a, V4-01b, V4-02, V4-03, V4-04, V4-05).
- **AI:** ví AI Credit, phụ huynh nạp, chia 80/20, chấm phát âm (V2-07), AI gợi ý (V2-08, V3-09), hết credit (V2-09), phần Nói trong đề thi (V1-16, V1-17, V6-06, V5-11), AI sinh bài (V6-01, V6-04), Auto-Hint (V6-03), dịch bài giảng (V6-05), doanh thu và cài đặt AI ở Moov admin (V6-08, V6-11), ví AI 20% của trung tâm (V5-02).
- **Thanh toán:** PayPal, Stripe, VietQR cho trung tâm nạp credit (V5-03).
- **Moov admin:** thư viện thế giới (có trong V0-01, chưa có frame).

Chủ dự án chốt:
1. **AI:** moov-app làm nền AI và một cổng `AiGateway` có bản giả. Bạn làm AI cắm engine thật vào cổng đó sau (mục 6).
2. **Phụ huynh:** chế độ phụ huynh nằm trong tài khoản của con, mở bằng PIN 4 số. Mỗi tài khoản một con. Bỏ nút đổi con ở V4-02.
3. **Thanh toán:** PayPal, Stripe, VietQR. Không làm gửi mã qua Zalo ZNS (V5-08).
4. **Hoãn sang GĐ3:** học offline đầy đủ (V3-16), 5 ngôn ngữ giao diện (FR, JA, KO).
5. **Đăng nhập học sinh chỉ bằng email.** Xoá hẳn đường SĐT và Zalo. Thay Câu 16–17 của GĐ1 ("SĐT + OTP qua Zalo ZNS, hoặc email + OTP email").

Ngoài GĐ2 (để GĐ3): Đấu trường, thách đấu, lập trình khối lệnh, App Inventor, đề IELTS/TOEIC, giao diện người lớn, web push, rương mua bằng năng lượng (tab "Rương" của V2-04: hộp quà ngẫu nhiên cho trẻ em, không làm).

## 2. Cách làm

- Thứ tự: Lát 0, rồi api B11–B21, rồi UI U7–U12 và A7–A9. Như GĐ1: xong hết api rồi mới code UI.
- Mỗi lát:
  - Code, test xanh, kể cả test "trung tâm A không đụng được B" và test đếm câu SQL cho mọi danh sách mới.
  - Cập nhật bảng Tiến độ ở trên và bảng module trong `AGENTS.md`.
  - Đổi DTO thì chạy `npm run gen:api` và commit `schema.d.ts` cùng commit đó.
  - Chủ dự án chạy `/code-review`, sửa các điểm đúng, rồi commit thẳng `main` (không tạo branch). Hỏi trước khi push.
- Giữ mọi quy tắc bất biến của `AGENTS.md`:
  - Credit, năng lượng, ví AI và doanh thu AI đều là sổ chỉ ghi thêm, có `balance_after` và `idempotency_key`.
  - Đổi trạng thái có tranh chấp bằng `UPDATE ... WHERE ...` rồi đếm số dòng.
  - Không lộ đáp án ra học sinh (kể cả qua gợi ý AI).
  - Mọi con số nghiệp vụ là setting, seed bằng migration.
  - Không gọi mạng trong transaction. Job giữ advisory lock.
- Đường nóng (nộp bài): mỗi lần nộp chỉ thêm tối đa 3–4 câu SQL. Đề thi gộp ghi theo đề, không theo từng câu. Thêm cache ngắn trong `PlatformSettings` cho setting đọc ở đường nóng.

## 3. Lát 0 — Đăng nhập học sinh chỉ bằng email

> Đổi ngày 31/12/2026: quyết định "chỉ email" của 19/11 không còn đúng. Học sinh đăng nhập được bằng email và OTP, hoặc tên đăng nhập và mật khẩu 6 số (cho bé không có email). Xem `MOOV_APP_NHOM_19_DANG_NHAP_CHO_BE.md`. Mục dưới giữ làm lịch sử.

Lý do: chủ dự án chốt 19/11. Prod đã chạy với `MOOVAPP_OTP_SENDER=off` (chưa có Zalo OA), nhưng web vẫn ghi "SĐT hoặc email" và code Zalo vẫn còn.

Api (module `student`):
- `POST /api/student/auth/otp` chỉ nhận email. SĐT trả 400 `EMAIL_REQUIRED`.
- Xoá `OtpSender` và các bản `ZnsOtpSender`, `ZaloTokens`, `ZnsProperties`, `LogOtpSender`, `DisabledOtpSender`.
- Xoá nhánh SĐT trong `OtpService`, mã lỗi `PHONE_LOGIN_DISABLED`, cấu hình `moovapp.otp.*` và Zalo trong `application.yml`, phần kiểm tra OTP sender ở `ProductionConfigGuard` (giữ kiểm tra email sender). Cờ `MOOVAPP_ALLOW_LOG_SENDERS` chỉ còn gắn với email sender `log`.
- Migration mới xoá bảng `zalo_oa_tokens` (prod chạy `MOOVAPP_OTP_SENDER=off` từ đầu nên bảng trống). Giữ cột `students.phone_*`: không xoá dữ liệu.
- Test: `StudentFixtures.loginWithPhone` đổi thành đăng nhập email, đọc OTP từ outbox (`EmailOutbox.revealValue`). Xoá `ZnsOtpSenderIT`, `RecordingOtpSender`. Thêm test SĐT trả `EMAIL_REQUIRED`.
- `infra/.env.example`, `infra/docker-compose.yml`, `infra/README.md`: bỏ `ZALO_*`, `ZNS_*`, `MOOVAPP_OTP_SENDER` và các bước dựng Zalo OA.

Web:
- `features/student/ui/StudentLogin.tsx`: một ô email; bước OTP ghi "đã gửi tới email".
- Chữ vi/en, trang `/start`, câu hỏi thường gặp của phụ huynh: chỗ nào ghi đăng nhập bằng SĐT/Zalo đổi sang email. Link "Nhắn Zalo" để liên hệ trung tâm giữ nguyên.
- e2e đăng nhập học sinh bằng email.

Tài liệu: plan GĐ1 (dòng Câu 16–17, mục "Chặn prod", rủi ro) và `AGENTS.md` (mục "Đăng nhập học sinh", quy tắc 7, bảng module, ghi chú backup). Frame V3-02 ghi "SĐT hoặc email": code khác frame theo chốt mới.

Hệ quả cho GĐ2: tài khoản nào cũng có email (thường là email phụ huynh). OTP đặt lại PIN, báo cáo tuần và link nạp AI đều gửi tới email đó, không cần thu thêm liên hệ.

## 4. Backend B11–B21

### B11. Thời gian học, lịch sử học, cấp độ

- `AttemptRequest` thêm `activeMs` tuỳ chọn: thời gian app đo lúc em đang mở bài tập, dừng khi rời tab. Lưu ở cột `activity_attempts.active_ms`; server chặn trong khoảng [0, setting `learning.max_active_ms`]. Chỉ tính ở nhánh insert (lần gửi lại không cộng).
- Bảng `study_days` (học sinh, trung tâm, ngày, bài học): số bài tập đã làm, điểm lần đầu, điểm tối đa, XP, giây học, số câu đúng lần đầu. Upsert trong `Gamification.onAttempt`, dùng lại `today` theo múi giờ trung tâm (ngày lưu thẳng, không suy lại từ `created_at`).
- Đề thi: cộng thời gian một lần lúc chấm (`submitted_at − started_at`, trần là giờ làm bài).
- `GET /api/student/history?from=&to=`: theo ngày, mỗi dòng là một bài học (tên khoá, bài, số bài tập, phút, điểm, XP). Số câu SQL cố định.
- `GET /api/student/progress` thêm `level`, `levelXp`, `nextLevelXp` (hàm của `xp_total`, setting `gamification.level_base_xp`, `gamification.level_step_xp`) và `weekDays` (ngày đã học trong tuần).
- `StudentReports` thêm số liệu theo ngày và độ đúng theo bài học, cho dashboard phụ huynh (B16).

### B12. Năng lượng, nhiệm vụ, rương

- Ví năng lượng theo (học sinh, trung tâm), như XP: cột `student_stats.energy_balance` và sổ `energy_ledger` (chỉ ghi thêm, `balance_after`, `idempotency_key`). Đổi số dư bằng một câu `UPDATE ... WHERE energy_balance + :delta >= 0 RETURNING`.
- Nhiệm vụ: bảng `daily_quests` seed bằng migration. Loại: học xong N bài, đúng N câu liên tiếp, ôn N từ hay sai, luyện nói N câu đạt từ X% (chỉ khi em được dùng AI). Mục tiêu và phần thưởng nằm ở bảng.
- Tiến độ nhiệm vụ: `quest_progress` (học sinh, trung tâm, ngày, nhiệm vụ), cập nhật trong transaction nộp bài. Làm mới lúc 0 giờ theo giờ trung tâm.
- Nhận thưởng là thao tác riêng, không cộng trong transaction nộp bài: `POST /api/student/quests/{key}/claim` (`UPDATE ... SET claimed_at WHERE claimed_at IS NULL`, khoá sổ `quest:<ngày>:<key>`).
- Rương tuần: học đủ 7 ngày trong tuần (đếm từ `study_days`), `POST /api/student/chests/week/claim`, setting `chest.week_energy`.
- Rương chặng: mở rộng hàm đọc sườn khoá và tiến độ ở lần làm đầu của `Gamification` (đổi tên `courseBadges` thành `courseProgress`) để thấy chặng vừa xong, ghi `module_chests`. Phản hồi nộp bài báo `chest`. Nhận bằng `POST /api/student/chests/module/{moduleId}/claim`, setting `chest.module_energy`.
- `GET /api/student/quests`: nhiệm vụ, tiến độ, phần thưởng, giờ làm mới, rương tuần, số dư năng lượng.
- Chốt khi làm (20/11), các chỗ plan chưa nói rõ:
  - Nhận thưởng bấm lại (nhiệm vụ, rương) trả 200 với `alreadyClaimed: true`, không cộng; chưa đủ điều kiện trả 409 (`QUEST_NOT_COMPLETE`, `CHEST_NOT_READY`), không có thì 404.
  - Nhiệm vụ chỉ nhận trong ngày làm ra (sang 0 giờ là dòng khác). Rương tuần của tuần trước còn nhận được hết tuần này, vì ngày thứ 7 là Chủ nhật.
  - `GET /quests` thêm `moduleChests` (rương chặng chưa nhận), nếu không rương chỉ còn đường nhận ngay lúc nộp bài.
  - "Học xong N bài" tính theo bài học (bài học vừa có đủ bài tập đã làm). "Đúng N câu liên tiếp" chỉ tính bài có điểm ở lần làm đầu.
  - Nhiệm vụ ôn từ hay sai và luyện nói đã seed nhưng `enabled = false` tới B14 và B18; B14 và B18 đã bật (B18 lọc luyện nói theo từng em: chỉ khi `ai.enabled` và phụ huynh cho phép).
  - Nhận rương tuần gửi kèm tuần cần nhận: `POST /chests/week/claim?week=<thứ Hai>` (lấy từ `weekChest.weekStart`), để nhận lại tuần đã nhận trả 200 mà không lẫn với "chưa đủ ngày".
  - `GET /quests` trả 404 `PROFILE_NOT_FOUND` khi em chưa có khoá nào ở trung tâm; nhiệm vụ bị tắt thì không trả thưởng.
  - Bài học thi (kind EXAM) tính là xong, và chặng có đề thi tính là xong, khi mọi câu đã trả lời (như tiến độ khoá hiện nay). Đề bỏ trống một câu chưa tính; thi lại và trả lời câu đó thì tính.
  - `chest` chỉ có ở phản hồi nộp BÀI TẬP, không có trong kết quả đề thi (kết quả đề thi được lưu và trả lại mỗi lần mở, rương sẽ hiện lại sau khi đã nhận). Làm xong chặng nhờ đề thi thì app đọc `moduleChests` của `GET /quests`.
  - Thêm setting `chest.week_days` (7), `chest.week_energy`, `chest.module_energy`, `quest.keep_days` (35, job dọn `quest_progress`).

### B13. Cửa hàng vật phẩm

- `shop_items` seed theo V2-04: trang phục Robot, khung avatar, theme phòng học; giá năng lượng; điều kiện huy hiệu tuỳ chọn.
- `student_items` (học sinh, trung tâm, vật phẩm, đang dùng). Mỗi loại chỉ một món đang dùng (unique index một phần).
- `GET /api/student/shop`, `POST /api/student/shop/items/{key}/buy` (khoá dòng `student_stats`, trừ năng lượng với khoá `shop:<key>`; lỗi `ITEM_OWNED`, `ENERGY_INSUFFICIENT`, `ITEM_LOCKED`), `PUT /api/student/shop/items/{key}/equip`.
- Huy hiệu mới `WEEK_TOP3` (migration sửa CHECK của `student_badges`): job cuối tuần theo giờ từng trung tâm trao cho top 3 của tuần vừa xong. Huy hiệu này mở "Khung Rồng Lửa".
- `progress` và bảng xếp hạng trả thêm trang phục và khung đang dùng.
- Chốt khi làm (22/11), các chỗ plan chưa nói rõ:
  - Mua xong không tự mặc; app gọi `PUT .../equip`. Thêm `DELETE /api/student/shop/items/{key}/equip` để bỏ món đang mặc (về mặc định), không có thì em không bao giờ về lại không mặc gì.
  - Mua: câu chiếm là `INSERT ... ON CONFLICT DO NOTHING` vào `student_items`, rồi trừ năng lượng (kind `SHOP`, khoá `shop:<key>`), cùng transaction: thiếu năng lượng thì dòng chiếm rollback. Không khoá `student_stats` ở lệnh mua (khoá chính và câu UPDATE có điều kiện đã đủ); lệnh mặc và bỏ mặc khoá dòng đó để hai lệnh song song không làm unique index nổ.
  - Em chưa có dòng `student_stats` ở trung tâm thì mua trả 409 `ENERGY_INSUFFICIENT`; món chưa mua mà đòi mặc là 404 `ITEM_NOT_OWNED`; món tắt (`enabled = false`) không mua được (404 `ITEM_NOT_FOUND`) nhưng em đã mua vẫn hiện và mặc được.
  - Danh mục chỉ trả `key`, không trả tên: tên hiển thị ở web (i18n). Món "Phi hành gia" ở frame V2-04 chỉ minh hoạ trạng thái "đang dùng", không seed.
  - `WEEK_TOP3` có `scope` là thứ Hai của tuần. Job `WeekTopAwarder` chạy mỗi giờ, xét tuần theo múi giờ từng trung tâm, bảng `week_top_awards` là câu chiếm (mỗi trung tâm mỗi tuần một lần), chỉ bù `LOOKBACK_WEEKS` (4) tuần gần nhất. Xếp hạng cùng luật bảng xếp hạng (chỉ em có biệt danh và có XP); số người được huy hiệu là setting `leaderboard.week_top_count` (3). Trung tâm tắt bảng xếp hạng thì không trao.
  - `GET /progress` thêm `outfit`, `frame`, `theme`; mỗi dòng bảng xếp hạng thêm `outfit`, `frame`. Số câu SQL cố định (`ShopIT` đếm).

### B14. Sổ tay từ vựng

- Thẻ FLASHCARD thêm `id` ổn định (codec tự gán khi lưu) và `phonetic`, `example` tuỳ chọn. Snapshot `schema: 5`. Bản xuất bản cũ không có id thì id suy từ băm của mặt trước. `ActivityDelivery` gửi thêm các trường mới.
- Câu trả lời FLASHCARD nhận `{}` hoặc `{again: [cardId]}` (thẻ em bấm "Ôn lại"). Vẫn không chấm điểm.
- `vocab_entries` (học sinh, trung tâm, khoá, từ đã chuẩn hoá): nghĩa, phiên âm, ví dụ, media id, số lần gặp, số lần sai, chuỗi nhớ, `mastered_at`. Upsert trong transaction nộp FLASHCARD.
- `GET /api/student/vocab?courseId=&filter=ALL|WRONG|MASTERED&q=&page=` (kèm tóm tắt theo khoá) và `POST /api/student/vocab/review {courseId, termKey, result}`. Nhớ đúng `vocab.mastery_streak` lần liên tiếp thì thành đã thuộc. Ôn từ hay sai tính vào nhiệm vụ (B12).
- Chốt khi làm (22/11), các chỗ plan chưa nói rõ:
  - Id thẻ: bỏ trống thì api suy từ băm 10 ký tự của từ đã chuẩn hoá (`ActivityCodec.cardId`), gán ngay trong constructor của `Card`: bài lưu trước B14 đọc ra cùng id ở mọi lần đọc, không cần migration. Web giữ id khi sửa thẻ. Thẻ mới mà id suy ra đã có chủ (thẻ cũ đổi tên nhưng giữ id) thì codec thêm hậu tố cho tới khi còn trống, không bắt giáo viên sửa. Hai thẻ cùng từ trong một bài vẫn lưu được (bài cũ có thể đã có); sổ tay gộp chúng một mục, thẻ sau thắng. Từ dài quá 300 ký tự sau chuẩn hoá bị từ chối lúc soạn (`ActivityCodec.MAX_TERM_KEY`). Id lạ trong `again` (thẻ vừa bị xoá, lần nộp xếp hàng lúc offline) bị bỏ qua, không phải lỗi: từ chối cả lần nộp thì mất tiến độ; chỉ sai định dạng mới là 400 `ANSWER_INVALID`.
  - `termKey` là từ đã chuẩn hoá của mặt trước (NFKC, bỏ khoảng trắng thừa, hạ chữ thường). Sổ gộp theo (học sinh, trung tâm, khoá, từ): cùng từ ở hai bài của một khoá là một dòng (nghĩa, phiên âm, ví dụ, media theo lần nộp gần nhất); khoá khác là dòng khác.
  - Mỗi lần nộp bài thẻ MỚI (không phải gửi lại) là một lượt gặp cho mọi từ của bài, kể cả khi không phải lần làm đầu: em ôn lại cả bài thì streak tăng. "Hay sai" = đã bấm "Ôn lại" ít nhất một lần và chưa thuộc; bấm "Ôn lại" mất trạng thái đã thuộc.
  - Chỉ có từ khi nộp bài thẻ từng bài (`PublishedCourses.score`); thẻ nằm trong đề thi không ghi sổ (đề thi không có nút "Ôn lại").
  - Nhiệm vụ "ôn từ hay sai" (`review-5`, bật ở V43) chỉ tính ở `POST /vocab/review`, cho từ đang hay sai trước lần ôn đó, mỗi từ một lần mỗi ngày theo giờ trung tâm (`vocab_entries.last_quest_day`), để không cày bằng cách ôn lặp một từ. Bấm "Ôn lại" hay "Đã nhớ" đều tính.
  - `GET /vocab` trả `courses` (tóm tắt cả sổ, không theo bộ lọc, kèm tên khoá và thế giới) và `entries` (một trang). Tìm `q` theo từ và nghĩa, không phân biệt dấu và hoa thường (`vn_fold`). Hình và audio trả URL ký (theo trung tâm soạn của khoá, nên khoá kho vẫn có hình; chỉ cho khoá còn được dạy và em còn hạn, hết hạn thì sổ chỉ còn chữ). Trang quá cuối vẫn trả đúng `total`. `WRONG` xếp từ sai nhiều nhất trước.
  - Setting `vocab.mastery_streak` (3). Snapshot `schema: 5` chỉ đánh dấu bản có thẻ kèm id, phiên âm, ví dụ.

### B15. Thông báo trong app, nhắc khoá sắp hết hạn

- Module `notification` sở hữu `student_notifications` và API `InAppNotifications` (đẩy có khoá chống trùng, đọc trang, đếm chưa đọc, đánh dấu đã đọc). Endpoint đọc đặt ở `learning` (`notification` không được phụ thuộc `student`): `GET /api/student/notifications`, `POST /api/student/notifications/read`. Dọn sau setting `notification.keep_days`.
- Nguồn thông báo:
  1. **Nội dung mới:** job ở `learning` đọc các bản xuất bản mới qua API công khai mới của `content`. Chỉ báo khi có chặng hoặc bài mới. Đẩy cho học sinh đang học khoá đó (theo `StudentEnrollments`, quét keyset).
  2. **Lên hạng:** job hằng ngày chụp hạng tuần (`weekly_rank_snapshots`), báo khi tăng từ `leaderboard.rank_up_min` bậc.
  3. **Khoá sắp hết hạn:** job ở `code` chạy trước `enrollment.expiry_reminder_days` ngày, vừa thông báo trong app vừa gửi email `course-expiring` tới email tài khoản. Chống trùng bằng bảng `(enrollment, access_end, mốc ngày)`, nên gia hạn xong thì nhắc lại theo hạn mới.
- Rương tuần sẵn sàng tính lúc đọc, không lưu.
- Thông báo không ghi tên giáo viên, chỉ tên trung tâm và khoá (khác chữ mẫu "Cô Lan" ở V2-06).
- Chốt khi làm (22/11), các chỗ plan chưa nói rõ:
  - Bảng `student_notifications` theo (học sinh, trung tâm) như XP; không lưu chữ hiển thị mà lưu `kind` và `params` JSON (web dịch theo `kind`, ngôn ngữ của em). Ba loại: `CONTENT_NEW`, `RANK_UP`, `COURSE_EXPIRING`. Thêm loại thì sửa `ck_student_notifications_kind`. Khoá chống trùng `dedupe_key` UNIQUE theo (học sinh, trung tâm).
  - `GET /api/student/notifications?page&size` trả hộp thư (mới nhất trước), `unread` của cả hộp thư và `weekChest` (rương tuần đang nhận được, tính lúc đọc, null nếu không có); `POST /notifications/read` nhận `{ids?: [..]}` (tối đa 100; không gửi `ids` hay không có body là đọc hết, danh sách rỗng là không đọc gì), trả `{marked, unread}`. Id của người khác hay trung tâm khác bị bỏ qua. Chỉ `CurrentStudent`, không qua cổng máy đang học.
  - `notification` phụ thuộc `platform` (đọc `notification.keep_days` cho job dọn), không chỉ `shared` như plan mục 5: `platform` chỉ phụ thuộc `shared` nên không có vòng.
  - Nội dung mới: job `NewContentNotifier` (15 phút) hỏi `content.CourseCatalog.publishedSince` (bản xuất bản từ bản thứ hai của khoá, trong `notification.new_content_days` ngày) rồi `newContent` (so id chặng và bài học với bản liền trước, bằng jsonb trong SQL). Chỉ báo khi có chặng hoặc bài học mới. `publishedSince` quét keyset hết cửa sổ (bản đã xét không che bản mới), trần 200 bản CHƯA xét mỗi lần. Người nhận: `StudentEnrollments.activeLearners` (còn hạn, bắt đầu quyền học TRƯỚC khi bản đó xuất bản: em kích hoạt sau chưa từng thiếu gì; mọi trung tâm, keyset theo id dòng quyền học, 500 mỗi trang). `course_version_notices` là câu chiếm: mỗi bản xét một lần, kể cả khi không báo.
  - Lên hạng: job `RankUpNotifier` (3:20 mỗi ngày) chụp hạng tuần đang diễn ra của từng trung tâm (theo múi giờ trung tâm, bỏ qua trung tâm tắt bảng xếp hạng) vào `weekly_rank_snapshots` và báo em tăng từ `leaderboard.rank_up_min` (3) bậc so với lần chụp trước. Lần chụp đầu của tuần và em mới lọt vào bảng không báo. Biến động ngày Chủ nhật không được báo (lần chụp sáng thứ Hai đã sang tuần mới): chủ ý, kết quả chốt tuần do huy hiệu `WEEK_TOP3` lo. Luật xếp hạng viết một lần ở `WeekRanking`, dùng chung với `WeekTopAwarder`.
  - Nhắc hết hạn: job `EnrollmentExpiryReminder` (9:00 mỗi ngày, module `code`). Setting `enrollment.expiry_reminder_days` là DANH SÁCH mốc giảm dần (mặc định [7, 1]), không phải một số: bảng chống trùng có cột mốc. Mốc d có cửa sổ (mốc nhỏ hơn kế tiếp, d] ngày trước hạn, nên quyền học thấy lần đầu khi còn 3 ngày chỉ nhắc ở mốc 7 (còn 3 ngày) rồi mốc 1, không cả hai cùng lúc. Chống trùng `(học sinh, trung tâm, khoá, hạn, mốc)`; gia hạn đổi hạn nên nhắc lại. Khoá đã bị gỡ không được nhắc (dòng chiếm vẫn ghi để không quét lại). Mỗi quyền học một thông báo trong app, nhưng thư GỘP theo (học sinh, trung tâm) trong một lượt và liệt kê các khoá (tài khoản học sinh chỉ có một email nên đây là chỗ duy nhất có thể dồn nhiều thư).
  - Email `course-expiring` gửi tới email tài khoản qua API mới `student.StudentMailAddresses` (bản rõ, chỉ để đặt vào hàng đợi; tài khoản chỉ có SĐT, đã bị khoá hay có email không giải mã được thì không có email, vẫn có thông báo trong app, và không làm hỏng lô). Tiêu đề không có tên khoá hay trung tâm; thân thư có lời "Moov không xác minh tên trung tâm". `EmailOutboxPurger` xoá sau 1 giờ khi đã gửi (địa chỉ của gia đình, như mã kích hoạt).
  - Setting thêm: `notification.keep_days` (60), `notification.new_content_days` (3), `leaderboard.rank_up_min` (3), `enrollment.expiry_reminder_days` ([7, 1]).

### B16. Chế độ phụ huynh

- **OTP có mục đích:** cột `otp_challenges.purpose` (`LOGIN`, `PARENT_PIN`). `OtpService.check` lọc theo mục đích. Hạn mức riêng từng mục đích, để đặt lại PIN không ăn hạn mức đăng nhập của con. Mẫu email `parent-pin-otp`.
- **PIN 4 số** (module `student`): bảng `student_parent_pins` lưu HMAC có khoá của server. Không dùng bcrypt trơn: PIN chỉ có 10^4 giá trị, lộ DB là dò ra ngay.
  - Từ chối PIN yếu: 0000, 1234, 4 số giống nhau, dãy liền.
  - Sai 5 lần thì khoá 15 phút. Sai quá `parent.pin_max_failures` lần trong ngày thì phải đặt lại bằng OTP.
  - Đặt và đặt lại: `POST /api/student/parent/pin/otp` (gửi OTP tới email tài khoản), rồi `POST /api/student/parent/pin {code, pin}`.
- **Mở khoá:** `POST /api/student/parent/unlock {pin}` tạo dòng `parent_mode_sessions` và cookie `moov_pm` (HttpOnly, path `/api/student/parent`, sống 15 phút, gắn với máy qua `moov_dv`). `POST /api/student/parent/lock` khoá lại. Cổng `ParentMode.requireUnlocked(request)` đứng đầu mọi endpoint phụ huynh. Đổi PIN thì thu hồi mọi phiên phụ huynh.
  - Lý do để phiên ở DB: JWT học sinh không có id phiên nên không thu hồi được; cookie ký sẵn cũng vậy.
- **Cài đặt** (theo học sinh, áp cho mọi trung tâm): `student_parent_settings` gồm giới hạn phút mỗi ngày, giờ ngừng học, cho dùng AI, báo cáo tuần qua email. Riêng "ẩn khỏi bảng xếp hạng" là cờ `student_stats.leaderboard_hidden` theo trung tâm; bảng xếp hạng vẫn hiện cho chính em.
- **Chặn học:** cổng mở bài học và bắt đầu thi trả 409 `STUDY_LIMIT_REACHED` khi đủ phút trong ngày, 409 `STUDY_CURFEW` sau giờ ngừng học (theo giờ trung tâm). Nộp bài vẫn được nhận, để không mất câu trả lời.
- **Module mới `family`** (phụ thuộc `student`, `learning`, `code`, `content`, `center`, `notification`, `aicredit`, `ai`; không module nào phụ thuộc nó):
  - `GET /api/student/parent/overview?days=1|7|30`: phút học từng ngày, streak, bài xong, tỉ lệ đúng lần đầu so với kỳ trước, khoá và hạn, huy hiệu, mức "khu vườn", điểm theo kỹ năng (từ các phần của đề thi), điểm mạnh và cần luyện (theo bài học).
  - `GET/PUT /api/student/parent/settings`.
  - Gia hạn và thiết bị dùng lại endpoint có sẵn (`/api/student/activate`, `/api/student/devices`).
- **Báo cáo tuần:** job tối Chủ nhật theo giờ trung tâm gửi email `parent-weekly-report` cho học sinh đã bật báo cáo, chống trùng theo tuần. Mẫu email mới nào cũng phải có luật dọn trong `EmailOutboxPurger` (địa chỉ email là dữ liệu của gia đình).

- Chốt khi làm (22/11), các chỗ plan chưa nói rõ:
  - `family` không phụ thuộc `aicredit` và `ai` (nhật ký AI và AI Credit của V4-04 do `ai` và `aicredit` phục vụ ở B17, B18). Cài đặt "Cho con dùng trợ lý AI" đã lưu (`student_parent_settings.ai_enabled`, `ParentSettings.rules().aiEnabled()`); B18 đọc ra khi làm cổng AI. Nhật ký AI và AI Credit của V4-04 thuộc B17, B18.
  - OTP có mục đích: `ck_otp_challenges_purpose`, khoá hạn mức theo mục đích (`parent-pin-otp:*`, đăng nhập giữ `student-otp:*`). Tài khoản cũ chỉ có SĐT: 409 `NO_EMAIL` (không có nơi gửi OTP).
  - Thêm `GET /api/student/parent/status` (đã đặt PIN chưa, đang mở khoá không, khoá tới lúc nào, cần đặt lại không, email che): màn V4-01a hay V4-01b cần biết. Mặc dù plan không liệt kê.
  - PIN: HMAC `PiiCipher.otpHash("parent-pin:<học sinh>", pin)`, từ chối PIN yếu (4 số giống nhau, dãy tăng hay giảm từng bậc kể cả 0123 và 6789) TRƯỚC khi đụng OTP. Mỗi lượt thử được ĐẾM trước khi so bằng một câu UPDATE có điều kiện (như OTP): lượt thứ `parent.pin_lock_failures` (5) đặt luôn `locked_until` trong CHÍNH câu đếm (không đợi kết quả so, nên hạ setting hay tiến trình chết giữa chừng không để lại trạng thái hết lượt mà chưa khoá); thử song song tối đa 5 lượt được so; PIN đúng ở lượt đó gỡ khoá do chính nó đặt. Setting thêm: `parent.pin_lock_minutes` (15), `parent.pin_max_failures` (15 lần sai trong ngày thì cần OTP), `parent.session_minutes` (15), `parent.curfew_until_hour` (5), `parent.weekly_report_hour` (19).
  - Phiên cố định 15 phút kể từ lúc mở khoá (không tự gia hạn); gắn học sinh và `moov_dv`, và máy đó phải còn đăng ký của em (mở khoá và mỗi lần qua cổng đều kiểm: máy đã bị xoá thì 409 `DEVICE_NOT_REGISTERED` hay mất phiên); đổi PIN, bấm Khoá thu hồi; `ParentSessionPurger` dọn sau 1 ngày. Đặt hay đổi PIN gửi thư `parent-pin-changed` tới email tài khoản (OTP đặt PIN cũng đi tới email đó: nếu em dùng hộp thư riêng thì em tự đặt được PIN; thư báo là lớp bù, và đây là câu hỏi cần sếp chốt: có cần email phụ huynh riêng không).
  - Cài đặt chưa có dòng nghĩa là mặc định: không giới hạn, cho dùng AI, báo cáo tuần TẮT (email là của gia đình, phụ huynh chủ động bật). `PUT /settings` thay toàn bộ, thiếu cờ là 400. Giới hạn phút 10 đến 720; giờ ngừng học `HH:mm` (giờ trung tâm) tới `parent.curfew_until_hour` sáng hôm sau; đặt đúng giờ đó thì từ chối (khoảng rỗng, không bao giờ chặn). `emailHint` chỉ là EMAIL che (tài khoản có cả SĐT vẫn hiện email, vì báo cáo tuần chỉ đi qua email).
  - Chặn học (`StudyGate`) ở mở bài học (`GET .../lessons/{id}`) và bắt đầu hay mở lại thi (`exam/start`); không chặn lưu nháp và nộp. Phút học trong ngày là tổng `study_days.active_ms` của em ở MỌI trung tâm trong ngày (theo giờ trung tâm đang mở), vì cài đặt áp cho cả tài khoản. Thời gian đó do app đo và gửi lên (`activeMs`, server chỉ chặn trần), chỉ ghi khi nộp bài: giới hạn phút là biện pháp nhắc nhở tốt nhất có thể, không chặn được em cố tình gửi `activeMs: 0` (chặn cứng cần đo giờ ở server, để sau).
  - "Ẩn khỏi bảng xếp hạng" là cờ `student_stats.leaderboard_hidden` theo trung tâm, đặt qua `PUT /settings` ở trung tâm của host (cần em có khoá ở trung tâm đó: ẩn ở nơi chưa vào là 404 `PROFILE_NOT_FOUND`, không tạo dòng thống kê). Em bị ẩn thấy mình trong bảng với hạng như bình thường; người khác không thấy em và hạng của họ tính như không có em; em cũng không được huy hiệu top tuần hay báo lên hạng (`WeekRanking`).
  - Tổng quan: kỳ trước là cùng độ dài ngay trước kỳ này. "Khu vườn" là `garden.percent` (bài tập đã làm trên tổng ở mọi khoá có xuất bản) và `stage` 1 đến 5 (một nấc mỗi 20%). Kỹ năng gộp các phần cùng tên của lần thi ĐẦU đã nộp mỗi đề. Điểm mạnh (từ 70% đúng lần đầu) và cần luyện (dưới 70%) theo bài học có ít nhất 3 bài có điểm, tối đa 3 mỗi loại, xét tối đa 20 khoá. Số câu SQL không tăng theo số ngày hay số dòng, tăng theo số khoá.
  - Báo cáo tuần: `WeeklyReportJob` chạy mỗi giờ, xét từng trung tâm theo múi giờ của nó; một thư cho mỗi (học sinh, trung tâm, tuần) có học; chiếm `parent_weekly_reports` kể cả khi không gửi (không học gì thì không gửi thư toàn số 0). Job nghỉ qua tối Chủ nhật thì tuần đó không có báo cáo. Mỗi (học sinh, trung tâm) chạy trong transaction riêng, lỗi một cặp được ghi log rồi bỏ qua (lượt sau thử lại cặp đó); dòng chiếm quá 8 tuần được dọn. `RankUpNotifier` xoá lần chụp của em rơi khỏi bảng (ẩn, xoá biệt danh) nên em quay lại không bị so với hạng cũ.
  - Khe hở đã biết (review B18): báo cáo gửi tối Chủ nhật tính theo ngày tới hết Chủ nhật lúc gửi, nên hoạt động sau giờ gửi tối Chủ nhật không nằm trong báo cáo tuần nào (chỉ hiện ở "tuần trước" của báo cáo kế). Khép khe hở cần gửi sáng thứ Hai (đổi lịch và chữ Figma V4-02): chờ sếp.
  - Thư `parent-pin-otp` mã hoá mã trong hàng đợi và dọn sau 10 phút như OTP đăng nhập; `parent-weekly-report` dọn như thư gia đình khác (`EmailOutbox.FAMILY_ADDRESS_TEMPLATES`).

### B17. Ví AI Credit, phụ huynh nạp, chia 80/20

- **Module mới `aicredit`:**
  - `student_ai_wallets` (học sinh, trung tâm) và `ai_credit_ledger` (PURCHASE, USE, REFUND, ADJUST).
  - `center_ai_revenue` và `center_ai_revenue_ledger`: tiền VND, không phải credit (SHARE, PAYOUT, CONVERT, ADJUST).
  - `ai_payout_requests`.
  - Mọi sổ theo mẫu `LedgerService`: một câu UPDATE số dư có điều kiện không âm, một dòng sổ có `balance_after`, khoá chống lặp gắn với sự kiện gốc.
- **Đơn nạp:** `topup_orders` thêm `kind` (`CENTER_CREDIT`, `STUDENT_AI`), cho `student_id` và `created_by` nhận null có CHECK theo loại, và chụp tỉ lệ chia vào đơn.
  - IPN và job đối soát dùng chung. Chỉ `TopupService.confirm` rẽ nhánh theo `kind`: `STUDENT_AI` gọi `aicredit` cộng ví (`ai-topup:<orderId>`) và cộng 20% làm tròn xuống cho trung tâm (`ai-share:<orderId>`; trung tâm MOOV không nhận), trong cùng transaction.
  - Không dùng bảng đơn riêng với tiền tố mã đơn: `parseRef` sẽ trả "không có đơn" cho VNPAY sau khi đã thu tiền.
  - Thống kê nạp, danh sách đơn của Moov admin và Ví trung tâm lọc theo `kind`.
- **Hai đường nạp:**
  1. Em chọn gói ở V2-09. Api tạo link trả tiền (`ai_pay_links`: token lưu băm, sống 24 giờ), gửi link tới email tài khoản và trả về để app hiện QR. Trang công khai `app.moovpark.com/pay/ai/<token>`: `GET /api/public/ai-pay/{token}` và `POST /api/public/ai-pay/{token}/checkout` (mỗi lần bấm tạo đơn VNPAY vì link VNPAY chỉ sống 15 phút (đơn trước còn sống thì dùng lại, hết hạn mới tạo đơn mới: không có hai đơn cùng trả được); có hạn mức theo IP; không lộ dữ liệu của em).
  2. Phụ huynh mua ngay trong chế độ phụ huynh (V4-04), sau `ParentMode`.
  - Trang kết quả công khai `app.moovpark.com/payments/ai/<orderId>`, cùng tên miền với trang kết quả nạp credit (merchant VNPAY cấu hình theo một tên miền).
  - Tạo đơn khoá dòng ví của em, không khoá dòng `centers` (khoá `centers` sẽ bắt mọi học sinh của trung tâm xếp hàng).
- **Trung tâm (OWNER):** `GET /api/admin/ai-revenue`, sổ doanh thu, `POST /api/admin/ai-revenue/convert` (đổi sang credit theo `topup.vnd_per_credit`; loại sổ credit mới `AI_REVENUE` qua `LedgerService.post`, migration nới CHECK của `credit_ledger`), `POST /api/admin/ai-revenue/payouts` (trừ ngay, chờ Moov chuyển khoản; thông tin ngân hàng mã hoá bằng `PiiCipher`).
- **Moov admin:** `GET /api/moov-admin/ai-revenue` (tổng, phần Moov 80%, phần trung tâm 20% theo tháng; ghép vào tổng quan), danh sách yêu cầu chi trả, đánh dấu đã trả hoặc từ chối (từ chối thì hoàn lại sổ).
- **Settings:** `ai.packs`, `ai.center_share_percent`, `ai.pay_link_hours`, `ai.payout_min_vnd`. `GET /api/student/ai-credit` trả số dư cho thanh trên.

- Chốt khi làm (22/11), các chỗ plan chưa nói rõ:
  - **Gói**: setting `ai.packs` là danh sách `{credits, vnd}` (mặc định 100/79.000, 300/219.000, 1000/649.000: lấy giá 219.000đ của V2-09 cho gói 300, chờ sếp chốt điểm 4 mục 8). Giá và tỉ lệ chia CHỤP vào đơn (`topup_orders.center_share_percent`), link trả tiền chụp gói lúc tạo. Settings thêm: `ai.orders_per_hour`, `ai.checkouts_per_hour` (theo link), `ai.public_requests_per_hour` (theo IP, trang trả tiền công khai; trang kết quả không bị giới hạn), `ai.revenue_actions_per_hour` (mục "Settings" chỉ liệt kê bốn khoá đầu).
  - **Sổ và ví**: `student_ai_wallets` + `ai_credit_ledger` (PURCHASE, USE, REFUND, ADJUST; khoá chống lặp UNIQUE theo (học sinh, trung tâm)), `center_ai_revenue` + `center_ai_revenue_ledger`. `ai_credit_ledger.amount_vnd` (chỉ ở PURCHASE) là số tiền đã thu: doanh thu AI của Moov (tổng thu, phần trung tâm, phần Moov) đọc ngay từ sổ này. `AiWallets` cũng có `charge` và `refund` (USE, REFUND) cho B18; `ADJUST` chưa có đường vào. Sổ doanh thu thêm loại `PAYOUT_REFUND` (hoàn khi Moov từ chối): plan chỉ nêu SHARE, PAYOUT, CONVERT, ADJUST, nhưng "từ chối thì hoàn lại sổ" cần một loại dương riêng; dùng ADJUST sẽ lẫn với chỉnh tay của Moov.
  - **Đơn nạp**: `topup_orders.kind` (`CENTER_CREDIT` mặc định, `STUDENT_AI`), `provider`, `student_id`, `center_share_percent`, `pay_link_id`, `created_by` cho phép null; CHECK `ck_topup_orders_owner` giữ hai loại tách nhau. `TopupService.confirm` rẽ nhánh DUY NHẤT ở `confirmAi`: cộng ví (`ai-topup:<đơn>`), phần chia `floor(giá × tỉ lệ / 100)` (`ai-share:<đơn>`; trung tâm MOOV không nhận), đóng link, nhật ký `ai.topup`, cùng transaction với đổi sang PAID. Danh sách đơn và trang kết quả của nạp credit, Ví trung tâm, thống kê nạp (kể cả "đơn đang chờ") chỉ tính `CENTER_CREDIT`; danh sách đơn Moov admin có `kind` (mặc định `CENTER_CREDIT`, `STUDENT_AI`, `ALL`).
  - **Hai đường nạp**: em tạo link ở `POST /api/student/ai-credit/pay-links` (chỉ cần đăng nhập; gửi thư `ai-pay-link` tới email tài khoản, `payUrl` mã hoá trong hàng đợi; trả `url` để hiện QR); trang công khai `GET /api/public/ai-pay/{token}` (gói và tên trung tâm, không có dữ liệu của em), `POST .../checkout` (mỗi lần bấm một đơn VNPAY mới; link đã có đơn được trả thì 409 `LINK_USED`; hết hạn 410; hạn mức theo link và theo IP); kết quả `GET /api/public/payments/ai/{orderId}`. Phụ huynh mua ngay: `POST /api/student/parent/ai-credit/orders` và `GET` lịch sử (sau `ParentMode`); nhật ký ví `GET /api/student/parent/ai-credit/ledger`; số dư `GET /api/student/ai-credit` (kèm các gói). Tạo đơn và tạo link khoá dòng VÍ của em (không khoá `centers`), hạn mức `ai.orders_per_hour` theo em, và đòi cổng thanh toán đã bật, trung tâm ACTIVE và em đã có khoá ở trung tâm đó (404 `PROFILE_NOT_FOUND`: đổi Host sang trung tâm em chưa vào không tạo được ví, link hay đơn). `AiPayLinkPurger` xoá link hết hạn quá 7 ngày và chưa có đơn tham chiếu.
  - **Doanh thu của trung tâm (OWNER)**: `GET /api/admin/ai-revenue` (số dư, đã nhận, đang chờ chi trả, ngưỡng rút, giá quy đổi, tỉ lệ, một trang sổ), `POST /convert {credits, requestId}` (khoá `centers` rồi trừ sổ doanh thu và cộng `credit_ledger` loại `AI_REVENUE`; gửi lặp so theo SỐ CREDIT đã đổi lưu ở dòng sổ, nên Moov đổi giá giữa chừng không biến lần gửi lại thành lỗi; requestId đã dùng ở trung tâm khác là 409, không phải 500; không tính vào mức nạp tối thiểu và không gỡ khoá `MIN_TOPUP`), `POST /payouts` (trừ NGAY, ngưỡng `ai.payout_min_vnd`, thông tin ngân hàng AES-GCM, trung tâm chỉ thấy 4 số cuối) và `GET /payouts`. Trung tâm MOOV: 404.
  - **Moov admin**: `GET /api/moov-admin/ai-revenue?months=` (theo tháng: credit bán ra, tổng thu, phần trung tâm, phần Moov; tổng số dư doanh thu của trung tâm; khoản đang chờ chi trả), `GET /ai-payouts?status=` (thấy đầy đủ thông tin ngân hàng để chuyển khoản), `POST /ai-payouts/{id}/paid` và `/reject {reason}` (một câu UPDATE có điều kiện `status = 'PENDING'`; từ chối hoàn sổ `ai-payout-refund:<id>`).
  - Chưa làm: màn UI (U12, A7), nhật ký dùng AI (B18), PayPal và Stripe (GĐ sau, `provider` đã có cột), VietQR cho nạp credit của trung tâm (không thuộc B17).

### B18. Cổng AI, chống lạm dụng, AI cho học sinh

- **Module mới `ai`:** cổng `AiGateway` (chấm phát âm, gợi ý, sinh bài tập, dịch). `FakeAiGateway` cho dev và test. `HttpAiGateway` gọi dịch vụ của bạn làm AI (cấu hình `moovapp.ai.*`, timeout qua `OutboundHttp`). `ProductionConfigGuard` chặn bản giả ở prod. Prod để `off` (ẩn mọi nút AI) cho tới khi có engine thật. Không gửi dữ liệu cá nhân cho AI.
- `ai_requests`: nhật ký mọi lượt (tính năng, tóm tắt "con hỏi gì", trạng thái, lý do bị chặn, credit). Nhật ký AI của phụ huynh đọc bảng này qua API công khai của `ai`.
- **Trình tự mỗi lượt** (spec 7.1):
  1. `ai.enabled` (công tắc toàn hệ thống) và, từ 29/11 (GĐ3 G0b, V60), công tắc riêng của tính năng: `ai.hint_enabled`, `ai.pronunciation_enabled`.
  2. Phụ huynh cho dùng AI.
  3. Chặn IP bất thường (tự khoá một thời gian).
  4. Chờ `ai.cooldown_seconds` giữa hai lượt.
  5. Trần `ai.daily_cap` lượt mỗi ngày.
  6. Transaction trừ credit (`ai-use:<requestId>`) và ghi lượt PENDING.
  7. Gọi AI ngoài transaction.
  8. Ghi DONE; hoặc FAILED, hoàn credit (`ai-refund:<requestId>`) và trả lượt hạn mức (`RateLimiter.release`).
  - Lượt bị chặn ở bước 1–5 vẫn ghi nhật ký với 0 credit (V4-04 có dòng "Bị chặn").
- **Gợi ý:** cột `activities.hint_enabled` (Auto-Hint, giáo viên bật ở V6-03), snapshot `schema: 6`, học sinh thấy `hintAvailable`. `POST /api/student/courses/{c}/activities/{a}/hints {requestId, step}` chỉ khi lần nộp gần nhất của em sai. Đáp án đúng chỉ gửi cho AI ở server; server chặn gợi ý chứa nguyên đáp án.
- **Chấm phát âm:** `POST /api/student/ai/pronunciation` (audio ≤ 1MB, ≤ 15 giây, nhận diện loại file từ nội dung). Audio không lưu. "Nghe AI đọc" dùng giọng đọc của trình duyệt.
- **Loại bài mới `SPEAKING`** (đủ các bước "thêm loại mới" của `AGENTS.md`): danh sách câu cần đọc. Mỗi câu chấm qua AI, điểm lưu ở bảng của `learning`. Nộp bài đọc điểm đã lưu, không tin client.
  - Đề thi có phần Nói: chấm từng câu trong lúc thi; lúc nộp chỉ đọc điểm đã lưu, nên chấm đề vẫn không gọi mạng.
  - AI tắt hoặc hết credit: chỉ luyện, 0 điểm.
- Nhiệm vụ "luyện nói" (B12) chỉ hiện khi em được dùng AI.

- Chốt khi làm (23/11), các chỗ plan chưa nói rõ:
  - **Cổng**: `AiGateway` chỉ có chấm phát âm và gợi ý; sinh bài và dịch (`/v1/generate`, `/v1/translate`) thêm ở B19 cùng nơi dùng, để không có code chưa ai gọi và chưa test. Cấu hình `moovapp.ai.mode` = `off` (mặc định) | `fake` (dev, test) | `http`; công tắc runtime là setting `ai.enabled` (mặc định `false`). Nút AI ẩn khi `ai.enabled` tắt hoặc mode `off`: app đọc `GET /api/student/ai/status`.
  - **Setting mới (V47, 13 khoá `ai.*`)**: `enabled`, `cooldown_seconds` (5), `daily_cap` (50), `cost_hint` (1), `cost_pronunciation` (2), `hint_max_steps` (3), `ip_max_per_minute` (120: đủ cho một lớp cùng ngồi sau một IP nhà trường), `ip_block_minutes` (30), `audio_max_bytes` (1MB), `audio_max_seconds` (15), `log_keep_days` (180), `pending_timeout_minutes` (10), `blocked_log_per_hour` (30: trần dòng nhật ký lượt bị chặn của một em, để máy dò không làm phình bảng). Giá và các con số trên là giả định chờ sếp chốt (mục 8).
  - **Bảng**: `ai_requests` (nhật ký mọi lượt, kể cả bị chặn; `result` giữ kết quả để gửi lại cùng `request_id` thì trả đúng kết quả cũ), `ai_ip_blocks` (chỉ lưu băm IP), `speaking_scores` (điểm tốt nhất của từng câu theo ngữ cảnh: bài thường hoặc lần thi), `activities.hint_enabled`; loại bài `SPEAKING` vào `ck_activities_type`.
  - **Trình tự**: tính hạn mức (lượt chờ, trần ngày) TRƯỚC khi trừ credit và trả lại khi lượt bị chặn, lỗi đầu vào hay AI lỗi. Lượt bị chặn ghi nhật ký 0 credit. Gợi ý đi theo bước (`step` phải là số gợi ý đã nhận cộng một) vì spec nói gợi ý càng về sau càng lộ nhiều.
  - **Chấm phát âm**: các tham số ở query, thân multipart chỉ có file `audio` (multipart được phân tích sau cổng quyền và hạn mức, `resolve-lazily`). Loại file nhận từ nội dung (wav, webm, m4a). Độ dài giọng nói chỉ kiểm chính xác với wav; webm và m4a dựa vào trần 1MB và `durationMs` app đo (engine AI có giới hạn riêng).
  - **Gợi ý lộ đáp án**: so theo từ nguyên vẹn (đã chuẩn hoá), đáp số so theo số đứng riêng, đáp án dưới 3 ký tự bị bỏ qua (nếu so sẽ chặn nhầm gợi ý thường). Gợi ý bị chặn tính là lượt FAILED, hoàn credit. `studentAnswer` gửi AI chỉ có cho MCQ, FILL_BLANK, NUMERIC (token MATCH và ORDER là mờ).
  - **Luyện nói và đề thi**: bài SPEAKING chấm theo điểm đã lưu (nộp `{}`); lần nộp đầu mới tính điểm, như mọi bài. Đề thi có bài Nói: `examAttemptId` ở query, điểm ở ngữ cảnh lần thi, nộp đề không gọi mạng. Giáo viên không bật Auto-Hint cho SPEAKING, WRITING, CONTENT, FLASHCARD, DIALOGUE hay bài trong đề thi (400 `ACTIVITY_INVALID`).
  - **Nhiệm vụ "luyện nói"**: đã bật (V47) nhưng `Quests.board` và `claim` chỉ coi nó tồn tại khi `ai.enabled`, `ai.pronunciation_enabled` (V60, mặc định tắt) và phụ huynh cho phép. `learning` không phụ thuộc `ai` nên chưa tính "cổng AI sẵn sàng" (trường hợp mode `off` mà `ai.enabled` bật nhầm). Mỗi câu đạt ngưỡng tính một lần mỗi ngày.
  - **Nhật ký phụ huynh**: `GET /api/student/parent/ai-log` nằm ở module `ai` (qua `AiRequestLog`), không đi qua `family`, để `family` không phụ thuộc `ai`.
  - Chưa làm: màn UI (U12, A8: nút Moov AI, gợi ý, luyện nói, nhật ký), engine AI thật, tắt/bật từng tính năng AI riêng lẻ.
  - Sửa theo review (23/11): multipart của chấm phát âm không khai `@RequestParam` (tham số ở query đọc tay) để file chỉ được phân tích sau các cổng; khoá IP là HMAC của server, không phải SHA-256 trần; setting `ai.audio_max_bytes` và `ai.audio_max_seconds` có trần 1MB và 15 giây của hợp đồng; gợi ý TRÍCH đáp án ngắn trong dấu nháy hay ngoặc cũng bị chặn; lỗi ghi kết quả ở bước 8 hoàn credit ngay. Kèm các lỗi cũ review gặp: link trả tiền dùng lại đơn còn sống (B17, tránh trả hai lần), `requestId` trùng đơn nạp credit của trung tâm ra 409 thay vì 500 (B17), báo cáo tuần bỏ qua cặp đã chiếm bằng một câu SELECT (B16), tổng quan phụ huynh gộp truy vấn theo khoá (B16: `StudentReports.examAttemptsByCourse`, `lessonAccuracyByCourse`), `ShopIT` không phụ thuộc thứ trong tuần (B13).

### B19. AI sinh bài cho Studio (V6-04)

Dịch bài (V6-05) tách ra **B19b**: ai-service chưa có endpoint dịch. Mô tả cũ của B19b ở cuối mục này.

- Chốt 24/11 với chủ dự án: moov-app gọi `moovpark-ai-service` THẬT (`POST /api/moov-app/activities/generate`), MỘT lần gọi cho MỘT bài. Đây là ngoại lệ của quy tắc bất biến 1 (đã ghi vào `AGENTS.md`).
- Job nền `ai_studio_jobs` (V53) theo mẫu `export_jobs`: nhận việc bằng `FOR UPDATE SKIP LOCKED`, gia hạn khoá sau từng bài, thử lại 3 lần (chờ 2, 4 phút), job chết thì `FAILED`. Mỗi trung tâm một job chạy một lúc (`ux_ai_studio_jobs_active`), hạn mức `ai.studio_jobs_per_day` (5). Chi phí do Moov trả (trừ credit ở tài khoản của Moov bên ai-service), không trừ credit trung tâm hay học sinh.
- **Nhật ký**: bảng job là nhật ký các lượt (không dùng `ai_requests` vì bảng đó gắn với học sinh); `audit_log` ghi số liệu, không ghi nội dung nguồn.
- **Api** (module `ai`, giáo viên): `POST /api/admin/ai/generate` (JSON, hoặc multipart với phần `request` là JSON và phần `file`) trả 202; `GET /api/admin/ai/jobs/{id}`; `GET /api/admin/ai/jobs` (20 job gần nhất). Yêu cầu: `courseId`, `lessonId`, `types` (mỗi phần tử là MỘT bài, 1 đến `ai.studio_max_items`=5; hiện có MCQ, FILL_BLANK, MATCH, ORDER, FLASHCARD, loại khác 400 `ACTIVITY_TYPE_NOT_SUPPORTED`), `topic`, `objective`, `instructions`, `sourceText`, `sourceUrl`, file, `subject`, `learnerAge`, `instructionLanguage`, `contentLanguage`, `points`, `section` (chỉ bài học EXAM). Ngôn ngữ nội dung theo `contentLanguage` (xem mục "Chia nguồn, tránh lặp, ngôn ngữ" bên dưới; mặc định `auto`, gốc là `courses.teaching_language`), cấp độ từ `levels[1]`.
- **Nguồn**: file ≤ 20MB (phần multipart `file`), từ 2/12 do ai-service đọc (`POST /api/moov-app/sources/extract`, nhận dạng theo nội dung): PDF, DOCX, PPTX, XLSX, TXT, MD, CSV, HTML. Ảnh và Word, PowerPoint, Excel cũ (.doc, .ppt, .xls) không có chữ đọc được: 400 `FILE_TYPE_UNSUPPORTED`. Đọc ngay trong request (`AiGateway.extractText`), chỉ lưu chữ; ai-service hỏng là 502 `FILE_EXTRACT_FAILED`. Trước 2/12 moov-app tự đọc bằng PDFBox và StAX. Mã lỗi `FILE_INVALID` thay `PDF_INVALID`. Link: chỉ https cổng 443, không tài khoản trong link; phân giải DNS rồi chặn IP nội bộ, loopback, link-local (metadata), CGNAT, multicast, IPv6 không phải unicast toàn cầu; không theo chuyển hướng sang địa chỉ bị chặn (kiểm từng bước, tối đa 3); trần 2MB; timeout 3 và 10 giây. Giới hạn đã biết: kiểm DNS và kết nối là hai lần phân giải (DNS rebinding), nêu trong Javadoc `StudioSources`; chặn hẳn cần egress proxy. Trần chữ `ai.studio_source_max_chars` (100.000). `source_text` xoá ngay khi job kết thúc.
- **Chia nguồn, tránh lặp, ngôn ngữ (24/11, sau lần thử đầu: 5 bài cùng tên "Giao diện Scratch")**: mỗi bài là một lần gọi độc lập nên cùng nhận cả nguồn thì đều chọn phần nổi bật nhất. Nay bài thứ i của n nhận ĐOẠN thứ i của nguồn (`StudioJobProcessor.segment`, chia theo đầu dòng; nguồn dưới 1.500 ký tự mỗi bài thì giữ nguyên) và `instructions` ghi thêm "part i of n" cùng tiêu đề các bài đã có để AI chọn chủ đề khác (cắt phần của giáo viên để không vượt trần 2.000 ký tự của ai-service). Ngôn ngữ bài: field `contentLanguage` `auto|en|vi` (mặc định `auto`: theo chữ nguồn, từ 10% chữ cái Việt có dấu là `vi`, không có chữ thì theo ngôn ngữ giảng dạy của khoá); `instructionLanguage` mặc định theo ngôn ngữ bài. Ô chọn ngôn ngữ ở màn Tạo bằng AI.
- **Lỗi từng bài**: mỗi bản nháp qua `ActivityCodec` (`StudioDrafts.normalize`, API công khai mới của `content`); sai định dạng thì bỏ và báo `INVALID_OUTPUT`. Còn ít nhất một bài thì job `DONE` kèm `failed[]`; mọi bài hỏng thì thử lại (trừ lỗi không đổi được khi thử lại). Lần thử lại chỉ gọi AI cho bài chưa xong nên không trả tiền AI hai lần.
- **Lưu**: giáo viên chọn bản nháp rồi `POST /api/admin/courses/{c}/lessons/{l}/activities/batch` (`{activities: [...]}`, tối đa 50, cùng luật với tạo từng bài, một transaction; bài sai thì 400 `ACTIVITY_INVALID` kèm "Bài thứ N" và không bài nào được lưu).
- **Cấu hình**: `moovapp.ai.root-id`, `moovapp.ai.partner-id` (tài khoản của Moov ở ai-service; thiếu thì lượt sinh bài lỗi `NOT_CONFIGURED`), `moovapp.ai.api-key` là khoá `x-ai-service-key` (gửi kèm `X-Api-Key`). Timeout đọc 60 giây chỉ cho sinh bài (job nền). `moovapp.ai.studio-worker-enabled=false` tắt worker (test).
- **Màn Cài đặt của Moov admin (24/11)** có khối "AI sinh bài cho Studio": công tắc `ai.enabled` (từ 29/11 nằm ở nhóm "Công tắc AI" cùng ba công tắc từng tính năng), `ai.studio_max_items`, `ai.studio_jobs_per_day` (trước đó các setting `ai.*` chưa có ô nào để sửa, chỉ sửa được qua api). Các setting `ai.*` còn lại (giá, hạn mức học sinh...) chờ A9.
- **Setting mới (V53)**: `ai.studio_jobs_per_day` (5), `ai.studio_max_items` (5): V53 seed 20 và 10, V54 siết lại 24/11 vì Moov trả tiền Alibaba Qwen, nới sau khi đo chi phí thật ở `usage_daily` của ai-service, `ai.studio_source_max_chars` (100000), `ai.studio_job_keep_days` (7; `AiMaintenance` dọn, bản nháp chưa lưu mất theo).
- **UI A8a (24/11)**: nút "Tạo bằng AI" ở trình soạn bài (ẩn khi `GET /api/admin/ai/status` báo `available: false`) mở `/admin/courses/{c}/lessons/{l}/ai` (`AiGenerateScreen`, bố cục V6-04: 1 Nguồn, 2 Yêu cầu, 3 Duyệt đề xuất). Mã job trên URL (`?job=`), hỏi lại mỗi 3 giây. Chọn bản nháp rồi "Lưu N bài" gọi `activities/batch`. Có thêm (24/11, theo Figma V6-01): nút "Tạo bằng AI" cạnh "Tạo khoá" ở trang Khoá học mở `/admin/ai` với ô "Thêm vào" chọn khoá riêng và bài học (đích nằm trên URL `?course=&lesson=`); sửa tiêu đề từng bản nháp, "Tạo lại". Đã review (sửa: ID đích phải đúng dạng uuid, báo lỗi khi tải khoá hỏng, khoá chọn và tiêu đề theo job, hỏi trước khi "Tạo lại"); chỉ liệt kê 100 khoá đầu. Nội dung bài sửa sau khi lưu, ở trình soạn bài. Chưa làm: tạo cả khoá (cần ai-service có endpoint lập dàn ý khoá), loại Hội thoại. `schema.d.ts` chưa sinh lại: kiểu viết tay ở `studio/ai/aiGenerate.ts`. Đã chụp 1440 và 390 với api giả; lint, typecheck, build xanh; chưa chạy e2e.
- Chưa làm: ai-service chưa sinh CONTENT, NUMERIC, DIALOGUE, WRITING, SPEAKING; chưa sinh lại ảnh (`mediaId` luôn null).

**B19b. Dịch khoá (V6-05) và AI tạo cả khoá** (api xong 26/11, V58):

- Theo endpoint THẬT của ai-service, không theo `/v1/translate` ở mục 6 cũ: `POST /api/moov-app/activities/translate` (MỘT bài, `target_language` vi hay en, chỉ chữ được dịch) và `POST /api/moov-app/courses/outline`. Quyết định kỹ thuật: dịch KHÔNG có bảng `course_translation_items`; kết quả từng bài nằm trong `ai_studio_jobs.result`, "Tạo khoá" dựng khoá nháp mới, giáo viên sửa bằng Studio như khoá thường (trạng thái "AI dịch, cần xem lại, đã sửa tay, giữ nguyên" của plan cũ rút gọn thành DONE, KEPT, FAILED của từng bài).
- Dịch (`POST /api/admin/ai/translate {courseId, targetLanguage}`): chỉ khoá của chính trung tâm (khoá kho Moov chỉ trung tâm MOOV dịch được qua khoá của nó); vi ↔ en; khoá nguồn không đổi; khoá mới tên thêm "(VI)" hay "(EN)". Bài loại AI chưa dịch được và bài dịch lỗi giữ bản gốc. Tên chương và bài học chưa dịch (chờ bên AI thêm endpoint dịch chữ rời).
- AI tạo cả khoá: dàn bài (một lần gọi) → giáo viên sửa → sinh từng bài tập → tạo khoá nháp. Mỗi dàn bài dùng một lần. Chỉ bài học thường (chưa có đề thi), 5 dạng bài ai-service sinh được.
- Hạn mức: `ai.studio_course_jobs_per_day` (3) và `ai.studio_course_max_activities` (100) cho sinh bài tập cả khoá và dịch khoá; dàn bài tính chung `ai.studio_jobs_per_day`. Là giả định chờ đo chi phí thật ở `usage_daily` của ai-service.
- Chưa làm: giao diện (màn tạo cả khoá, nút dịch ở Studio), dàn bài có đề thi (EXAM), dịch tên chương và bài học.

### B20. Thư viện thế giới

- Bảng `worlds` seed 8 thế giới hiện có. Thay `ck_courses_world` bằng khoá ngoại. Bỏ `@Pattern` ở `CourseTreeController`.
- Moov admin `/api/moov-admin/worlds`: thêm, sửa, ẩn (không xoá: snapshot giữ slug). Tải ảnh hành tinh, nền bản đồ, ảnh thẻ in qua `FileStorage.putPublic`, kiểm tra ảnh như logo.
- `GET /api/public/worlds` (cache 60 giây) cho trang công khai và app.
- PDF thẻ in đọc ảnh thế giới từ storage; thiếu thì dùng ảnh trong jar.
- Khoá chưa chọn thế giới vẫn băm theo đúng 8 thế giới cũ, để thêm thế giới không làm khoá cũ đổi hành tinh.

### B21. PayPal, Stripe, VietQR cho nạp credit

- `topup_orders` thêm `provider`, `currency`, `amount_minor`, `provider_ref`. Mỗi cổng một bản `PaymentGateway`, chọn theo `provider` của đơn. Giao diện chỉ hiện cổng đã cấu hình.
- PayPal: Orders v2, capture khi khách quay về, webhook kiểm chữ ký bằng API của PayPal.
- Stripe: Checkout Session, webhook ký `Stripe-Signature` trên body thô.
- VietQR: qua nhà cung cấp có webhook (đề xuất PayOS, chờ chốt).
- Mọi webhook gọi cùng `settle`, được thêm vào `EXEMPT_PREFIXES` của `OriginCheckFilter` và tự kiểm chữ ký. Mỗi cổng có job đối soát.
- Giá USD: setting `topup.usd_cents_per_credit`.

## 5. Module mới và chỗ đặt

| Module | Sở hữu thêm | Phụ thuộc thêm |
|---|---|---|
| `learning` | `study_days`, `energy_ledger`, `daily_quests`, `quest_progress`, `module_chests`, `shop_items`, `student_items`, `vocab_entries`, `weekly_rank_snapshots`, điểm từng câu SPEAKING | `notification` |
| `student` | `student_parent_pins`, `parent_mode_sessions`, `student_parent_settings`, cột `otp_challenges.purpose` | không |
| `notification` | `student_notifications` | không (chỉ `shared`) |
| `code` | bảng chống trùng nhắc hết hạn | không |
| `aicredit` (mới) | ví AI, sổ AI, doanh thu AI 20%, chi trả | `credit`, `center`, `student`, `platform` |
| `ai` (mới) | `ai_requests`, `ai_studio_jobs`, `course_translation_items`, cổng `AiGateway` | `aicredit`, `content`, `learning`, `student`, `center`, `platform` |
| `family` (mới) | nhật ký báo cáo tuần | `student`, `learning`, `code`, `content`, `center`, `notification`, `aicredit`, `ai` |
| `payment` | `kind`, `provider` của đơn, `ai_pay_links` | `aicredit`, `student` |
| `content` | `worlds`, `activities.hint_enabled`, API công khai sinh bài và sao chép khoá | không |

`ModularityTests` phải xanh sau mỗi lát. Ngoài `payment` → `aicredit` và `report` (thống kê), không module cũ nào được phụ thuộc `aicredit`, `ai`, `family`.

## 6. Hợp đồng cổng AI (gửi bạn làm AI)

Moov App gọi dịch vụ AI riêng qua HTTPS, như gọi VNPAY. Nếu bạn làm AI dùng lại `moovpark-ai-service` thì đó là ngoại lệ của quy tắc bất biến 1 (`AGENTS.md`): chủ dự án phải đồng ý và ghi vào `AGENTS.md` trước.

**Cập nhật 26/11:** gợi ý (mục 2) đã chuyển sang `POST /api/moov-app/activities/hint` của ai-service: vào `{activity: {type, title, content}, student_answer: {selected}|{blanks}|{value}, hint_level: 1–3, previous_hints: ≤ 2, language}`, ra `{hint, hint_level, cached, meta}`; lỗi `{error: {code, message}}` (`ANSWER_IS_CORRECT`, `HINT_TYPE_NOT_SUPPORTED`, `HINT_INVALID`). Dịch (mục 4) sẽ theo `POST /api/moov-app/activities/translate` (một bài, `target_language` vi|en). Chỉ chấm phát âm (mục 1) còn chưa có bên ai-service.

**Cập nhật 24/11:** sinh bài (mục 3 dưới đây) đã chốt theo endpoint thật của `moovpark-ai-service`: `POST /api/moov-app/activities/generate`, header `x-ai-service-key`, một lần một bài, có `root_id` và `partner_id` (tài khoản Moov ở ai-service, không phải dữ liệu của trung tâm hay học sinh). Mục 3 giữ lại làm lịch sử; chấm phát âm, gợi ý và dịch vẫn theo hợp đồng dưới đây.

**Chung**
- JSON UTF-8; riêng chấm phát âm dùng multipart.
- Header `X-Api-Key` (khoá do Moov cấp) và `X-Request-Id` (uuid mờ, không gắn với học sinh).
- Không có dữ liệu cá nhân: không tên, email, id học sinh hay trung tâm.
- Moov đặt timeout: kết nối 3 giây; đọc 10 giây cho phát âm và gợi ý; 60 giây cho sinh bài và dịch (gọi từ job nền).
- Lỗi trả HTTP 4xx/5xx với `{"code": "...", "message": "..."}`. Moov coi mọi lỗi và timeout là thất bại: hoàn credit cho học sinh, job Studio thử lại.

**1. `POST /v1/pronunciation`** (multipart)
- Vào: `text` (câu mẫu, ≤ 200 ký tự), `language` (`en`), `audio` (≤ 1MB, ≤ 15 giây; webm/opus, m4a hoặc wav).
- Ra: `{"score": 0–100, "words": [{"text", "score", "phonemes": [{"ipa", "score"}]}], "tips": [{"word", "ipa", "text"}]}`.

**2. `POST /v1/hint`** (KHÔNG dùng, thay bằng `/api/moov-app/activities/hint` ở trên)
- Vào: `{"language": "vi", "activityType": "NUMERIC", "question": "đề đã bỏ định dạng", "correctAnswer": "...", "studentAnswer": "...", "previousHints": ["..."], "step": 2}`.
- Ra: `{"hint": "..."}`. Gợi ý không được chứa đáp án; Moov chặn thêm một lần ở server.

**3. `POST /v1/generate`** (KHÔNG dùng, thay bằng endpoint ai-service nói ở trên)
- Vào: `{"language": "en", "sourceText": "≤ 30.000 ký tự", "types": ["MCQ", "FLASHCARD", "FILL_BLANK", "MATCH", "ORDER", "DIALOGUE"], "count": 8}`.
- Ra: `{"keywords": ["..."], "activities": [{"type", "title", "content": {...}}]}`. `content` đúng định dạng `ActivityContent` của loại đó (Moov gửi kèm JSON Schema của từng loại). Bài sai định dạng bị Moov bỏ và báo cho giáo viên.

**4. `POST /v1/translate`**
- Vào: `{"sourceLanguage": "vi", "targetLanguage": "en", "items": [{"key", "text", "kind": "TITLE|INSTRUCTION|QUESTION|OPTION|EXPLANATION|FLASHCARD"}]}`, tối đa 200 mục mỗi lần.
- Ra: `{"items": [{"key", "text", "needsReview": true|false}]}`. Công thức trong `$...$` giữ nguyên.

`FakeAiGateway` trả đúng các hình dạng trên, để dev và e2e chạy không cần AI thật.

## 7. UI sau khi xong api

| Lát | Nội dung | Frame |
|---|---|---|
| U7 | Thanh trên (năng lượng, cấp, AI Credit, thông báo), nhiệm vụ, rương tuần, rương chặng, thẻ nhiệm vụ ở trang chủ | V2-01, V1-14, V1-01, V3-07 |
| U8 | Cửa hàng, đổi trang phục ở hồ sơ | V2-04, V2-03 |
| U9 | Sổ tay, ôn nhanh, nút "Ôn lại/Đã thuộc" ghi vào sổ | V2-05, V1-05 |
| U10 | Thông báo, lịch sử học | V2-06 |
| U11 | Chế độ phụ huynh: PIN, dashboard, cài đặt, menu Em | V4-01a, V4-01b, V4-02, V4-03, V4-05, V3-17 |
| U12 | Nút Moov AI, gợi ý, luyện nói, hết credit và gửi bố mẹ, trang trả tiền công khai, nhật ký AI và nạp, phần Nói ở phòng thi | V2-07, V2-08, V2-09, V3-09, V4-04, V1-16, V1-17 |
| A7 | Ví AI 20% (rút, đổi sang credit), nạp PayPal/Stripe/VietQR | V5-02, V5-03 |
| A8 | Tạo bằng AI, Auto-Hint, dịch bài, soạn SPEAKING, điểm Nói ở báo cáo | V6-01, V6-03, V6-04, V6-05, V6-06, V5-11 |
| A9 | Moov admin: Doanh thu AI (`/moov-admin/ai-revenue`: tổng quan theo tháng, hàng chờ rút tiền, đã chuyển hoặc từ chối kèm lý do), cài đặt AI (giá, giới hạn, gói, tỉ lệ chia) ở Cài đặt, Thế giới (`/moov-admin/worlds`: thêm, sửa, ẩn, tải ba ảnh) | Xong 28/11, đã review |
| A8b | Soạn bài SPEAKING và Auto-Hint (V6-03) ở trình soạn bài học | Xong 28/11, đã review |
| A8a | Tạo bằng AI (V6-04): màn `/admin/courses/{c}/lessons/{l}/ai` | Xong 24/11, đã review (sửa: dừng hỏi job khi 4xx, khoá nút khi job đang tải, chỉ hiện bản nháp của đúng bài học, cắt số bài theo trần, bỏ `?job=` sau khi lưu), đã commit; phần còn lại của A8 chưa làm |
| A9 | Moov admin: doanh thu AI, cài đặt AI, chi trả, thư viện thế giới | V6-08, V6-11 |

**Chưa có frame:** trang trả tiền công khai của phụ huynh; chi trả và thư viện thế giới ở Moov admin; "Báo cáo chi tiết" của phụ huynh; bản điện thoại của V2-01, V2-04, V2-05, V2-06; soạn bài SPEAKING; sổ doanh thu AI của trung tâm. Làm như "Quy trình UI: Figma trước" của plan GĐ1: dựng mockup HTML, đẩy lên Figma bằng `html_to_figma`, chủ dự án duyệt trước lát UI cần màn đó. Api không phải chờ.

Mỗi lát UI như GĐ1: code theo frame, chụp 1440 và 390 so với frame (`docs/design/tools/build.py`, `shot.mjs`), lint, typecheck, build, toàn bộ e2e, `/code-review`.

## 8. Cần sếp xác nhận

Các điểm dưới đây không chặn việc code. Dev làm theo mặc định đã ghi, sếp đổi được sau.

1. Năng lượng là tiền ảo theo Figma GĐ2 (kiếm từ nhiệm vụ, rương; tiêu ở cửa hàng). GĐ1 từng chốt "thanh năng lượng là thanh tiến độ bài học" (plan GĐ1 mục 2, điểm 3).
2. Năng lượng, cấp, nhiệm vụ và vật phẩm tính theo từng trung tâm, như XP.
3. Ví AI theo (học sinh, trung tâm): credit mua ở app trung tâm nào chỉ dùng ở đó, và trung tâm đó nhận 20%.
4. Giá gói AI là setting. Figma lệch nhau: gói 300 credit là 219.000đ ở V2-09 và 229.000đ ở V4-04.
5. Phần 20% là tiền VND. Rút tiền: Moov chuyển khoản tay. Đổi sang credit theo `topup.vnd_per_credit`. Credit đổi từ doanh thu AI không tính vào mức nạp tối thiểu (chỉ tiền nạp qua cổng mới tính).
6. Audio giọng nói của trẻ không lưu.
7. Học sinh chỉ dùng được AI khi phụ huynh đã nạp credit và bật "Cho con dùng trợ lý AI" (mặc định bật).
8. SPEAKING khi AI tắt hoặc hết credit: chỉ luyện, 0 điểm.
9. Dịch bài giảng GĐ2 chỉ vi ↔ en.
10. Thời gian học là thời gian app đo khi em đang mở bài tập. Giới hạn giờ học và giờ ngừng học theo giờ trung tâm. Nộp bài không bị chặn.
11. Thông báo không hiện tên giáo viên.
12. Không làm rương mua bằng năng lượng (tab "Rương" của V2-04).

## 9. Việc bên kinh doanh cần bắt đầu ngay

1. Thống nhất với bạn làm AI theo mục 6: thời gian giao engine, chi phí mỗi lượt.
2. Mở tài khoản PayPal Business, Stripe và chọn nhà cung cấp VietQR.
3. Chốt giá AI Credit, tỉ lệ chia, cách chi trả 20% cho trung tâm (hợp đồng, hoá đơn, thuế).
4. Điều khoản và Chính sách bảo mật: AI xử lý giọng nói của trẻ, phụ huynh trả tiền, chế độ phụ huynh (luật sư duyệt).
5. Ảnh vật phẩm cửa hàng và ảnh thế giới mới.

## 10. Kiểm tra

**Mỗi lát api:**
- `cd api && bash ./gradlew test` (toàn bộ), gồm `ModularityTests`.
- Test "trung tâm A không đọc, không sửa được dữ liệu của B" cho mọi endpoint `/admin` mới.
- `QueryCounter` cho mọi danh sách mới.
- Test song song bằng thread thật cho mọi sổ (năng lượng, ví AI, doanh thu AI).
- `npm run gen:api` khi đổi DTO.

**Ca bắt buộc:**
- Lát 0: SĐT trả `EMAIL_REQUIRED`; đăng nhập bằng email chạy; api khởi động không cần biến Zalo.
- B12: bấm nhận thưởng hai lần chỉ cộng một lần.
- B14, B18: `LearningIT` gài chuỗi "secret": thẻ, gợi ý, SPEAKING không lộ đáp án.
- B16: PIN sai 5 lần bị khoá; OTP đăng nhập không dùng được để đặt PIN và ngược lại; cookie `moov_pm` từ máy khác bị từ chối; quá giờ trả `STUDY_LIMIT_REACHED`.
- B17: IPN `STUDENT_AI` cộng ví và 20% đúng một lần; IPN `CENTER_CREDIT` giữ nguyên hành vi; IPN gửi lặp; đơn sai số tiền.
- B18: AI lỗi thì hoàn credit và trả lượt hạn mức; chờ 30 giây giữa hai lượt; trần lượt mỗi ngày; công tắc tắt AI.
- B21: webhook sai chữ ký bị từ chối.

**Mỗi lát UI:** `cd web && npm run lint && npm run typecheck && npm run build`, `npm run e2e` (stack dev), chụp so với Figma.

**Cuối GĐ2,** chạy tay trên dev: em hết credit → phụ huynh mở link → VNPAY sandbox → IPN → em dùng gợi ý → nhật ký AI của phụ huynh có lượt đó → trung tâm thấy 20% → đổi sang credit.
