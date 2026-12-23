# Moov App — Kế hoạch triển khai Giai đoạn 3 (giai đoạn cuối)

**Phạm vi:** go-live GĐ2 và việc chặn pilot (Lát 0); các màn có nhãn GĐ3 trong Figma v3; việc GĐ2 hoãn sang GĐ3. Xong plan này là đóng project.
**Nguồn:**
- Figma v3 "Moov App — UI" (https://www.figma.com/design/47v7ZQFYYuFbmNDXzrleRZ), nguồn HTML ở `docs/design/v3/`:
  - V2-10..V2-13: Đấu trường.
  - V2-14, V2-15, V2-15b: lập trình Robot.
  - V2-16, V2-17: Xưởng App.
  - V2-18: thách đấu, mời bạn.
  - V6-07: Studio soạn màn lập trình.
  - V1-15: tab IELTS·TOEIC.
  - V3-16: mất mạng.
- Spec gốc `../docs/MoovApp_Technical_Business_Spec.docx`:
  - §1.2 offline.
  - §3.2 giao diện người lớn.
  - §4 mục 3 Coding.
  - §5 Retention Copilot.
- Plan GĐ2 (dòng 59, 62: phạm vi để GĐ3). Plan GĐ1 (việc chặn pilot còn mở).

**Người làm:** 1 dev + AI agent. Engine AI do bên làm AI cung cấp qua `moovpark-ai-service` (mục 7).
**Cập nhật:** 2026-11-28 (chủ dự án duyệt plan); mục Tiến độ cập nhật 2026-12-17.

Đọc text các frame từ `docs/design/v3/*.html`, không đọc qua Figma MCP (gói Starter khoảng 20 lượt đọc mỗi tháng). Chỉ dùng MCP cho frame cần so hình.

---

## Tiến độ

Chỉ ghi việc đã xong và đã kiểm tra. Cập nhật mục này mỗi khi xong một lát.

**Đang ở:** 2/12. Lát 0: G0b và phần dev của G0f xong (commit `af7bce2`). Nhóm 1 (Đấu trường): B22, B23, U13, U14 và A10 xong. Nhóm 2 (lập trình Robot): B24, U15, A11 xong. Nhóm 3 (đề IELTS/TOEIC): B25, U16, A12 xong. Nhóm 4: U17 (offline), B26 và U18 (web push) xong. Nhóm 5: B27, U19, A13 (lập trình bằng chữ, AI Code Debugger) xong. Nhóm 6: B28, U20, A14 (Xưởng App) xong. Nhóm 6b: C1–C7 xong. Tất cả đã review, commit, push. Đã deploy prod 2/12 (`manual-bb34d85`).
- Nhóm 12 (11/12) xong code, đã commit và push lên main (`2930894`, gồm V114 tới V117); đã deploy prod 11/12 (`2930894`, schema V117). Lát W (ví Kim cương chung, V114): `student_ai_balances` thay `student_ai_wallets` (đóng băng), sổ có `scope` và dòng `MERGE`, trần ngày và giờ chờ AI chung mọi trung tâm (`ai.daily_cap_zone`), khoá sổ theo id dòng `ai_requests`; sổ phụ huynh và đơn nạp gồm mọi trung tâm. Kiểm: `AiWalletIT` (có test chạy lại câu gộp của V114), `AiIT`, `AiTopupIT`, `StageAiIT`, `CodeDebugIT`, `SettingValidatorTest`, `ModularityTests`. Lát E (phòng thi linh hoạt, V115): api, web, đã review. Lát X (AI tạo trọn đề, V116): api (job `EXAM`, `POST /api/admin/ai/exam`, `StudioDrafts.addExamLesson`), web (`/admin/courses/<khoá>/ai-exam`) và test `StudioExamIT`; phần ai-service (`difficulty`, `avoid`) ghi ở `AI_SERVICE_YEU_CAU_SINH_BAI_VA_HINT.md` mục 7, chưa chờ nó vì độ khó đang đi qua `instructions`; ô "bài kiểm tra cuối mỗi chương" khi AI tạo cả khoá (`chapterExamQuestions`) xong. Lát F (tài khoản gia đình, V117): api (`FamilyService`, đăng nhập chọn hồ sơ, PIN chung, quản lý con), web (`ProfilePicker`, `SwitchProfile`, `FamilyPanel`), `FamilyIT`; F5 (gắn tài khoản có sẵn bằng OTP của cả hai email) xong. Khi deploy: dừng api rồi mới migrate V114. việc xoá `students.email_*` cố ý để lần phát hành sau, khi bản này chạy ổn ở prod (V118 đã dùng cho học thử theo con, nên việc xoá lấy số kế tiếp); V114 tới V117 đã ở main nên không được sửa. 12/12 (chưa commit): học thử một lần mỗi con (V118, `TrialIT`) và phụ huynh chọn VND hay USD khi mua Kim cương (`provider` ở `POST /api/student/parent/ai-credit/orders`, nút chọn ở `ParentAi.tsx`, `AiTopupIT`); link trả tiền của con (`/ai-pay`) vẫn theo nước trung tâm. Việc còn lại: deploy V118 (V118 là migration mới của Nhóm 12, nên xoá `students.email_*` sẽ là V119 trở đi). Chi tiết ở mục 4.13 và `AGENTS.md`, mục "Tài khoản gia đình".
- Cập nhật 17/12, đã commit và push lên main (head `9775899`, schema V121), chưa xác nhận trạng thái deploy prod (plan chỉ ghi prod ở V117 ngày 11/12): Nhóm 13 (xem `docs/MOOV_APP_NHOM_13_HANH_TRINH_BE.md`) xong T1 đến T6 phần code (V119 tile, V120 hành trình); V121 Parent Pulse AI pilot (`parent.pulse_ai_enabled` mặc định tắt, `parent.pulse_ai_center_ids`), block tree cho Buddy, hoàn thiện hint, Studio, TTS; thư viện nhân vật, nền, âm thanh Sân khấu Khối và Sân khấu Bé (Anh hoá, tag lọc); nút xem lại lý thuyết khi làm bài thực hành; `AiaInspector` và `Sb3Inspector` kiểm sâu hơn; `marketing/src` (script dựng ảnh hero). `gen:api` sau V120 xong 17/12. Còn mở: P7 nội dung 3 khoá (bản global: dịch EN, thay ảnh và dự án mẫu có chữ Việt, xem Nhóm 13 dòng T6); web của K4c (quyền Buddy kèm gói) và K12 (Buddy trong trình soạn, tải `.sb3`/`.aia`, kiểm 17/12 chưa thấy trong `web/src/features/workshop`); mẫu đường mòn ngang cho 6 thế giới (hoãn); Lát cuối (Đóng project) chưa làm.
- Prod 2/12 chạy web `manual-bb34d85` (commit `bb34d85`), api `manual-b185ee9`, schema V80: có B19b, B21, U7–A9, B22–B28, C1–C7. Trước deploy prod ở V73/B28; backup trước deploy ở `gs://moov-app-backups/db/moovapp-2026-12-02T0650Z-12c8121c.dump`.
- 3/12, chưa commit: (1) Studio mở 13 dạng bài AI sinh được (trừ SPEAKING), có luật theo loại bài học (WRITING chỉ EXAM, CODE_GRID, CODE_TEXT, APP_BUILDER chỉ STANDARD), dàn bài gửi `activity_types`, web gửi `instruction_language` theo ngôn ngữ giao diện, thông báo riêng cho `SOURCE_UNSUITABLE` và `SOURCE_NO_CONTENT` (xem AGENTS.md, mục "AI sinh bài cho Studio"); (2) Kim cương quốc tế bằng PayPal (V81): gói `ai.packs` có `usd_cents`, trung tâm nước ngoài trả USD qua PayPal, admin sửa giá USD ở Cài đặt (xem AGENTS.md, mục "Ví AI Credit"). Test: `StudioIT`, `StudioCourseIT`, `AiTopupIT`, `SettingValidatorTest`. Còn lại: bật `ai.code_debug_enabled` trên prod, đối chiếu luật DIALOGUE của `ActivityCodec` với ai-service, định dạng in của `runner.js`. Màn admin giá nạp credit (`topup.vnd_per_credit`, `topup.usd_cents_per_credit`, `topup.packages`) xong ở Cài đặt, mục "Giá nạp credit".
- G0b xong 29/11 (V60): ba công tắc `ai.hint_enabled` (mặc định bật), `ai.pronunciation_enabled` và `ai.code_debug_enabled` (mặc định tắt). `AiPipeline` bước 1 xét công tắc của đúng tính năng; `GET /api/student/ai/status` có thêm `hintEnabled`, `pronunciationEnabled`; nhiệm vụ luyện nói ẩn khi chấm phát âm tắt; màn Cài đặt Moov admin có nhóm "Công tắc AI". Kiểm tra: `AiIT`, `SettingValidatorTest`, `SettingsAndAuditIT`, `EnergyQuestsIT`, `ModularityTests` xanh; lint, typecheck, e2e `ai`, `speaking`, `moov-admin` 28/28. `ai.code_debug_enabled` chưa có tính năng nào dùng, B27 sẽ dùng.
- G0f xong phần dev 29/11 (V61), trừ việc của chủ dự án (gỡ site tạm trên Vercel):
  - `StudyDaysPurger` (03:00 mỗi ngày, advisory lock), setting `learning.study_days_keep_days` = 730 (tối thiểu 730), kèm chỉ mục `ix_study_days_day`. Hệ quả: độ đúng theo bài học ở màn phụ huynh chỉ tính trong 730 ngày gần nhất.
  - `WeeklyXpPurger` giữ advisory lock.
  - Nhãn "Sắp ra mắt" cũ ở trang công khai đã bỏ: PayPal, AI sinh bài, AI Credit, rương chặng, và cả gửi mã qua email, báo cáo, bảng xếp hạng, nạp VNPAY, Kho Moov (đều đã có màn quản trị). VietQR và Stripe vẫn "sắp có".
  - Tài liệu: `AGENTS.md` (chuyển bài sang module khác, hai purger), `infra/README.md` (cỡ VM, DNS không còn CNAME Vercel), plan GĐ1 dòng 98.
  - Kiểm tra: `StudyDaysPurgerIT`, `WeeklyXpPurgerIT`, `SettingValidatorTest`, `SettingsAndAuditIT`, `ModularityTests` xanh; lint, typecheck, e2e `public-site` 36/36.
- Lưu ý khi deploy (G0a, trước deploy 2/12): trang công khai giờ nói AI Credit "chấm phát âm, AI gợi ý" và PayPal như đang dùng được. Trước deploy prod `ai.enabled` và `moovapp.ai.mode` tắt, chấm phát âm tắt theo G0b, PayPal chưa có khoá live. Sau deploy 2/12 AI đã bật (`http`, `ai.enabled=true`), chấm phát âm vẫn tắt; PayPal vẫn chưa có khoá live. Bật PayPal (G0d) hoặc sửa chữ.
- Review sửa thêm: màn Cài đặt chỉ gửi công tắc AI vừa đổi (không ghi đè công tắc admin khác vừa đổi); `AiPipeline` bước 8 trả credit và hạn mức khi lỗi nghiệp vụ; `status()` đọc công tắc tổng một lần; sàn của `learning.study_days_keep_days` là 730; chữ trang giá bỏ "chấm phát âm" (đang tắt). Kiểm lại: api 1185 test trước khi sửa, sau đó 8 lớp test liên quan xanh; e2e `moov-admin`, `ai`, `speaking`, `public-site` 64/64.
- B22 xong 29/11 (V62), đã qua `/code-review` (high, 10 phát hiện: 8 sửa, 2 ghi nhận), đã commit, đã push:
  - `shared.realtime.SseHub`, module `arena` (`LiveMatch`, `ArenaEngine`, `ArenaStore`, `ArenaService`, `ArenaController`), public API mới của `learning` (`EnergyGrants`, `StudentCards`, `StudyLimits`), 23 setting `arena.*`, Caddyfile (SSE không nén, `flush_interval -1`).
  - Kiểm tra: `LiveMatchTest` 12, `ScoringAndTiersTest` 5, `QuestionFactoryTest` 3, `ArenaIT` 21 (có nhiều thread thật, hai trận khác trung tâm, luồng SSE), `SettingValidatorTest`; Caddyfile validate bằng `moov-app-caddy:local` và chạy thử với upstream SSE giả (SSE không nén, đúng nhịp; Caddyfile cũ nén cả SSE).
  - Review sửa: trận không em nào trả lời là "không có trận" (không điểm hạng, không năng lượng); em bỏ trận không được năng lượng; xếp hàng đòi quyền học CÒN HẠN; `SseHub.open` và `remove` nguyên tử theo kênh (kết nối thay thế không nằm trong bản đồ đã tách); xếp hàng tính theo trung tâm (yêu cầu mới thay yêu cầu cũ, `ARENA_IN_MATCH`); điểm hạng đọc lại cho đúng mùa lúc dựng trận; `create` chỉ đưa trận vào RAM ở bước cuối; mọi endpoint đi qua `ArenaService`; setting làm mới ngoài luồng ticker.
  - Ghi nhận, không đổi code: chữ trang công khai nói AI và PayPal dùng được trong khi prod đang tắt (đã ghi ở mục G0a: bật AI và PayPal trước hoặc cùng lúc deploy); độ đúng theo bài học chỉ tính trong 730 ngày gần nhất (đã ghi ở G0f).
  - Điểm cần sếp biết (mặc định đã chạy): 10 câu mỗi trận, 10 giây mỗi câu, +25/-15 điểm hạng cho trận 2 người (bảng `arena.rating_deltas` có cả cỡ 3 và 4 người), thưởng năng lượng 20/10/5 (thắng/hoà/thua) trần 100 mỗi ngày.
  - Chưa làm của nhóm 1: B23 (thách đấu, mời bạn), U13, U14 (giao diện), A10 (Moov admin). `GET /queue` và `GET /matches/{id}` là hai endpoint thêm so với plan (hỏi trạng thái hàng chờ khi ghép trận; ảnh chụp một lần khi SSE bị chặn).
- B23 xong 29/11 (V63): thách đấu bằng mã và mời bạn. Kiểm tra: `ArenaChallengeIT` (luồng tạo, vào, sẵn sàng, rời; hết hạn; trung tâm khác; tranh chấp chỗ và hai em cùng bấm sẵn sàng bằng nhiều thread thật; hạn mức nhập mã và tạo; job dọn và advisory lock; trận giao hữu không đổi điểm hạng, năng lượng, bảng tuần), `ReferralIT` (các cổng của việc dùng mã, thưởng đúng một lần cho cả hai, trần mỗi tháng, tranh chấp trần, hạn mức, danh sách chỉ lộ biệt danh và trạng thái), `ArenaIT`, `LiveMatchTest`, `SettingValidatorTest`, `SettingsAndAuditIT`, `ModularityTests`, `EnergyQuestsIT`, `GamificationIT`, `LearningIT`, `ExamIT`, `ShopIT` xanh; thử đột biến (bỏ nhánh trận giao hữu ở `ArenaStore.finish`, bỏ lọc `ranked` ở bảng tuần) đều làm `ArenaChallengeIT` đỏ. Full suite api sau B22: 23 phút, xanh.
  - Api: `arena_challenges`, `referral_codes`, `referrals`, cột `arena_matches.ranked`, 7 setting (`arena.challenge_*`, `referral.*`); `arena.ArenaChallenges` và `learning.Referrals` (xem `AGENTS.md`). Hook thưởng nằm trong `Gamification.courseProgress`, ngay sau `Quests.onLessonDone`.
  - Review B23 (`/code-review` high, 7 phát hiện, đã sửa 7, kèm test hồi quy): trận 0-0 (một em trả lời sai, em kia bỏ) không còn thành HOÀ có điểm hạng (`noContest` là "không em nào ghi được điểm"); `ArenaEngine.create` nhả các em ngay cả khi `abandon` lỗi (không còn kẹt tới khi khởi động lại api); thách đấu đã xong không hiện lại sau khi em xếp hàng trận khác (bỏ cửa sổ 5 phút cứng, khớp theo trận đang ở); bấm đúp "tạo thách đấu" không còn 500 (`ON CONFLICT` có đích, bắt `DuplicateKeyException`); lỗi đọc setting không còn lặp mỗi nhịp ticker; `topicById` và `topic` một câu SELECT (poll thách đấu rẻ hơn, vẫn còn vài câu mỗi lần hỏi: giảm tiếp bằng cache nếu đo thấy chậm); SSE gửi sự kiện `end` (`done` hay `replaced`) trước khi đóng để máy khách không nối lại mãi.
  - Khác plan: thưởng mời bạn cộng thẳng bằng `EnergyLedger.apply` (cùng module `learning`), KHÔNG qua `EnergyGrants.grantCapped`, vì `EnergyGrants` có trần mỗi ngày dành cho nguồn ngoài module còn thưởng này đã có trần riêng `referral.max_per_month`. Thêm hai mặc định ở mục 8 (#13 thách đấu là trận giao hữu, #14 luật mời bạn).
  - Chưa làm của nhóm 1: U13, U14 (giao diện; cần `/moi/<mã>` ghi cookie ở web), A10 (Moov admin).
- U13 xong 29/11 (chia U13 và U14: U13 là lõi chơi V2-10 đến V2-13, U14 là phần còn lại của mục "U13, U14. Giao diện" bên dưới). Không có thay đổi api ngoài `Cache-Control: no-store, no-transform` của luồng SSE. Kiểm tra: `typecheck`, `lint`, e2e `arena.spec.ts` 2/2 ở cả khổ máy tính và điện thoại (hai browser context đấu nhau tới kết quả có điểm hạng; chặn `/events` của một bên rồi bỏ chặn; tab thứ hai; huỷ tìm trận), `leaderboard`, `quests`, `shop` trên điện thoại xanh sau khi đổi thanh điều hướng; đã xem ảnh chụp 1366 và 390 của sảnh, ghép trận, trong trận, xem đáp án, kết quả.
  - Review U13 (`/code-review` high, 7 phát hiện, đã sửa 7; test hồi quy trong `ArenaIT`, `ArenaChallengeIT`, `LiveMatchTest`, e2e): mục chờ im lặng quá `arena.queue_idle_seconds` (V64, mặc định 30) bị loại khỏi hàng (đóng tab không còn bị ghép vào trận rồi bị tính thua, đối thủ không chờ người vắng mặt); đổi yêu cầu xếp hàng đưa em xuống cuối hàng; ảnh chụp cuối có `saveFailed` khi lưu lỗi (màn kết quả không kẹt "Đang lưu"); `ready` bấm lại sau khi trận bắt đầu trả thách đấu hiện tại; sảnh không chuyển ngược về trận cũ từ hàng chờ còn trong bộ nhớ đệm ("Đấu lại" xếp hàng đúng); lỗi thiết bị của lần hỏi định kỳ hiện ra; Caddyfile `@arena_stream` chỉ GET.
  - Khác frame: điểm hạng theo api tăng dần I tới III (frame vẽ Bạc II lên Bạc I); màn trận không có nút thoát giữa trận; hiệu ứng bắn đi từ thẻ người chơi (không từ khẩu pháo trên nền ảnh, vì ảnh co theo màn); thanh dưới điện thoại có Đấu trường thay Xếp hạng (Xếp hạng chuyển vào menu "Em" trên điện thoại, máy tính vẫn ở thanh trên).
  - Còn nợ của U13: tiếng và hoạt hình cho trận nhóm chưa xem bằng mắt (e2e mới chạy trận 1 vs 1; trận nhóm chỉ có test api).
- U14 xong 29/11 (V65). Khác frame V2-18: api chỉ có hai trạng thái bạn được mời (chờ bạn học bài đầu tiên, đã học), không có "Đã mở link" hay "Đang chờ kích hoạt mã"; không có link Zalo riêng (nút "Gửi cho bạn" mở bảng chia sẻ của máy, nơi có Zalo); thách đấu không có ô chọn "Ngẫu nhiên" (chỉ các chủ đề của sảnh). Kiểm tra: api `ArenaIT` (có test huy hiệu), `SettingValidatorTest`, `SettingsAndAuditIT`, `ModularityTests`, `ShopIT`, `GamificationIT`, `BadgeGrantsTest` xanh; `typecheck`, `lint`; e2e `arena-challenge` 2, `referral` 1, `arena` 2, `public-site` (trang công khai đã bỏ nhãn "Sắp ra mắt" của Đấu trường) ở cả khổ máy tính và điện thoại; đã xem ảnh chụp 390 của hai màn.
  - Điểm cần sếp biết (mặc định đã chạy): huy hiệu "Chiến Thần Đấu Trường" trao khi thắng 10 trận có điểm hạng trong một mùa (`arena.badge_wins`, mỗi mùa một huy hiệu; plan chỉ ghi tên huy hiệu, không nói điều kiện).
  - Review U14 (`/code-review` high, 7 phát hiện, đã sửa 7): `resetSettings` của `ArenaIT` đặt lại `arena.badge_wins` (test không làm lệch test khác); `claimPendingReferral` chỉ bỏ cookie khi api trả kết luận (400, 403, 404, 409), giữ cookie với mất mạng, 401, 429, 5xx; `ArenaStore.finish` đọc `wins` bằng `RETURNING` (bỏ một câu SELECT mỗi người thắng); `BadgeGrantsTest` giữ tên huy hiệu khớp `Gamification.Badge`; dòng bạn đã học không hiện số năng lượng theo setting hiện tại (số đã trả có thể khác); thứ tự chú thích trong `SettingValidator`; `AGENTS.md` có `BadgeGrants`, huy hiệu và màn mới.
  - Review lần hai (gộp với A10 và nhóm 2): `ReferralClaimer` (layout học sinh) thử lại việc dùng mã mời còn trong cookie mỗi lần học sinh đã đăng nhập mở app (trước đó chỉ thử ngay sau khi kích hoạt nên lỗi tạm thời là mất lượt mời); `PROFILE_NOT_FOUND` không còn bỏ cookie (bạn chưa kích hoạt); cookie hỏng không còn gây lỗi chưa bắt.
  - Còn nợ của U14: chưa có e2e cho trường hợp bạn học xong bài đầu tiên (thưởng cho cả hai đã có test ở `ReferralIT`).
- A10 xong 29/11: Moov admin quản lý Đấu trường (`/moov-admin/arena`, api `/api/moov-admin/arena`): mùa (không chồng nhau, mùa đã bắt đầu không đổi ngày bắt đầu, mùa đã dùng không xoá), chủ đề (chỉ ẩn, không xoá; chủ đề mới là BANK), bộ câu hỏi (thêm, sửa, tắt, xoá, tìm) và nhập CSV tất cả hoặc không gì (500 câu mỗi lần). Chưa có frame Figma (plan ghi "làm Figma trước"): dựng theo các màn Moov admin có sẵn, ba tab Mùa, Chủ đề, Câu hỏi; cần đối chiếu khi có frame. Kiểm tra: api `ArenaAdminIT`, `ArenaCsvTest`; e2e `arena-admin` (mùa; chủ đề, câu hỏi, CSV) ở cả khổ máy tính và điện thoại.
  - Review (`/code-review` high, gộp với nhóm 2): sửa đổi tên chủ đề thành chuỗi trống; về trang đầu sau khi xoá câu cuối của trang cuối (trước đó danh sách rỗng mà không có nút quay lại); CSV bỏ ô trống thừa ở cuối dòng (Excel hay thêm dấu phân cách cuối); `useNow` thay `Date.now()` khi render.
- B24, U15, A11 xong 29/11 (V66, snapshot `schema: 7`): loại bài `CODE_GRID`, xem mục "Lập trình Robot" của `AGENTS.md`. Api: `GridRunner` (tất định, trần 1.000 bước), `GridPrograms`, chấm bằng cách CHẠY chương trình học sinh nộp, lời giải mẫu chạy lúc lưu và không bao giờ gửi cho học sinh, bảng `activity_records` (kỷ lục theo trung tâm, UPSERT chỉ khi ít khối hơn). Web: Blockly 11.2.2 (khối ở `features/activities/blocks/`, nạp bằng `next/dynamic`, hình tự lưu ở `public/blockly`), player có Chạy, Từng bước, Làm lại và tô đỏ khối lỗi, trình soạn ở Studio (cọ vẽ lưới, khối cho phép, hai mốc, lời giải mẫu soạn bằng Blockly, Chạy thử).
  - Khác plan hoặc điểm cần sếp biết: (1) điểm là 1 khi về đích đủ xu, 0,5 khi về đích thiếu xu, 0 khi lỗi (plan chỉ nói "đủ điểm"); (2) `IF_OBSTACLE` coi cả vũng nước và ngoài lưới là vật cản; (3) bài `CODE_GRID` không dùng trong đề thi; (4) chưa có frame Figma cho màn soạn (V6-07 chỉ là mã frame trong plan): trình soạn dựng theo trình soạn bài học sẵn có; (5) việc "đội nội dung soạn khoá kho Lập trình Scratch cơ bản (18 màn)" là của đội nội dung, chưa làm; (6) lệnh "đợi" (`WAIT`) hiện chỉ để tính một bước (chưa có vật cản động).
  - Kiểm tra: api `GridRunnerTest` (28 ca dùng chung), `CodeGridTest`, `LearningIT` (giao bài không lộ lời giải mẫu, chấm, kỷ lục), `ActivityCodecTest`, `ActivityScorerTest`, `ModularityTests`; e2e `grid-runner` (cùng 28 ca ở bộ chạy TypeScript), `code-grid` (kéo khối bằng chuột thật, chạy thử có khối lỗi tô đỏ, nộp, kỷ lục, không lỗi CSP, vùng khối khoá sau khi nộp), `code-grid-studio`, ở cả khổ máy tính và điện thoại.
  - Review (`/code-review` high, gộp với A10): vùng khối khoá chỉ đọc sau khi nộp (trước đó `readOnly` chỉ đọc lúc dựng nên vẫn kéo được và làm lệch kết quả); `CoursePublishService` ghi chú phiên bản snapshot 7. Ghi nhận, không đổi: `package-lock.json` đổi nhiều dòng do npm 10.9.9 (mất các trường `libc` của gói native tuỳ chọn) và `blockly` kéo theo `jsdom` làm phụ thuộc; ảnh web chạy từ bản standalone của Next nên không đóng `jsdom` (chưa kiểm trên image thật).
- B25, U16, A12 xong 29/11 (V67, V68, V69, snapshot `schema: 8`): đề IELTS/TOEIC, xem mục "Đề IELTS/TOEIC" của `AGENTS.md`. Api: loại bài `PASSAGE` (tối đa 15 câu con, ba dạng), cấu hình đề (giờ theo phần, thang điểm, bảng quy đổi; kiểm lúc lưu và lúc xuất bản), đề chia phần (đồng hồ riêng từng phần, hết giờ là khoá, không cần job nền), thang điểm tính lúc đọc (band IELTS làm tròn 0,5; tổng TOEIC), chấm Writing của giáo viên, danh sách đề của học sinh. Web: danh sách đề `/exams` (Cambridge và IELTS·TOEIC), phòng thi chia phần, kết quả có band và điểm từng kỹ năng, `PassagePlayer`, trình soạn `PassageEditor`, `ExamConfigPanel`, màn chấm `/admin/exam-writings`.
  - Khác plan hoặc điểm cần sếp biết: (1) giờ theo phần lưu thành MẢNG có thứ tự `[{name, minutes}]` thay vì object (jsonb làm mất thứ tự khoá, lỗi bắt được lúc kiểm thử); (2) phần Writing không cần bảng quy đổi: điểm là trung bình điểm giáo viên chấm, IELTS làm tròn 0,5 (chưa có trọng số Task 2 gấp đôi Task 1 như IELTS thật); (3) bảng quy đổi chưa có nội dung thật: đội nội dung cung cấp (và đề thi thử tự viết, không chép đề Cambridge, ETS); (4) điểm thô của phần là tổng điểm bài tập chấm được, nên đặt điểm mỗi bài `PASSAGE` bằng số câu con; (5) chưa có frame Figma cho màn chấm Writing và trình soạn bài đọc (plan ghi "làm Figma trước"); (6) hết giờ một phần mà học sinh không bấm gì thì phần kế tự bắt đầu (thời gian còn lại của phần đó mất), như đề thật.
  - Kiểm tra: api `PassageTest`, `ExamIeltsIT` (cấu hình và xuất bản, phần mở từng cái một, hết giờ phần tự khoá, band theo bảng, chấm Writing, tách trung tâm), `ExamSectionsTest`, `ExamScoringTest`, `ExamIT`, `ModularityTests`, các IT của content; e2e `ielts-exam` (danh sách, làm từng phần, band, giáo viên chấm), `ielts-studio` (bài đọc kèm câu con, giờ theo phần, bảng quy đổi), `exam`, `exam-studio`, `activity-editor` ở cả khổ máy tính và điện thoại; đã xem ảnh chụp 390 của phòng thi và kết quả.
  - Còn nợ của B25: gộp các lần gọi `Gamification.onAttempt` theo đề (đề 200 câu vẫn gọi một lần cho mỗi bài trong lúc khoá dòng lần thi).
- U17 xong 29/11: hàng đợi nộp bài IndexedDB gửi lại với cùng `clientAttemptId`, bài giữ trên máy, xoá khi đăng xuất hay đổi học sinh, banner "đã lưu, sẽ gửi khi có mạng" (mục PWA của `AGENTS.md`).
- B26, U18 xong 29/11 (V70): web push, xem mục "Thông báo đẩy" trong phần PWA của `AGENTS.md`. Khác plan: (1) khoá đăng ký là HMAC của endpoint (duy nhất, mỗi trình duyệt một endpoint) thay cho `device_uid`, cùng endpoint của em khác thì chuyển đăng ký sang em mới; (2) lời mời thách đấu của Đấu trường là link mã, không có người nhận cụ thể nên không có thông báo đẩy; chỉ ba loại thông báo trong app (CONTENT_NEW, RANK_UP, COURSE_EXPIRING) có; (3) chữ thông báo mới có tiếng Việt và Anh, ngôn ngữ khác (B29) thêm ở `PushMessages`. Kiểm: `WebPushCryptoTest` (đúng test vector RFC 8291 từng byte), `PushIT`, `e2e/push.spec.ts` (service worker và PushManager giả vì service worker chỉ chạy ở bản production). Cần làm khi deploy: sinh cặp khoá VAPID thật, đặt `MOOVAPP_VAPID_*`, thử trên iPhone đã cài app và Android.
- B27, U19, A13 xong 29/11 (V71, V72, snapshot `schema: 9`): xem mục "Lập trình bằng chữ" của `AGENTS.md`. Khác plan hoặc điểm cần sếp biết: (1) Python chạy bằng Pyodide TRONG Worker tạo từ Blob để khung tự dừng được mã quá giờ (plan ghi "mã chạy trong Worker, quá giờ thì terminate": đúng ý, nhưng JavaScript dùng QuickJS với `setInterruptHandler` thay vì Worker vì nhẹ hơn); (2) Pyodide và QuickJS không nằm trong git: gói npm ghim phiên bản, `scripts/copy-runner.mjs` chép vào `public/runner/vendor` lúc dev và build; (3) bài chỉ lưu khi lời giải mẫu chạy đúng hết bộ test ở trình duyệt; (4) AI Code Debugger mặc định TẮT cho tới khi ai-service có `POST /api/moov-app/code/debug` (mục 7, điểm 2); giá `ai.cost_code_debug` = 2 credit, đặt được ở Cài đặt Moov. Kiểm: `CodeTextTest`, `CodeDebugIT`, test CODE_TEXT trong `LearningIT`, `HttpAiGatewayTest`, `e2e/code-text.spec.ts` (Python, JavaScript, vòng lặp vô hạn, sandbox không đọc được cookie, Nhờ AI tìm lỗi), `e2e/code-text-studio.spec.ts`. Cần kiểm tay khi deploy: Pyodide trên iPhone và Android tầm trung (tải ~10 MB lần đầu, rồi service worker cache).
- B28, U20, A14 xong 30/11 (V73, snapshot `schema: 10`, module `workshop`): xem mục "Xưởng App kiểu App Inventor" của `AGENTS.md`. Khác plan hoặc điểm cần sếp biết: (1) dự án lưu dạng JSON có hình cố định (danh sách phẳng thành phần, khối cấp cao `declare` và `event` với cây lệnh), kiểm chặt và dựng lại ở api; (2) "Danh sách" có `list_create` tối đa 3 phần tử trên một khối (nhiều hơn thì thêm bằng `list_add`) và "Nối chữ" tối đa 3 phần mỗi khối (lồng khối để nối nhiều hơn); (3) phần chạy của dự án (thiết kế, khối, bộ chạy) dùng chung cho học sinh, Studio và chạy thử trên máy thứ hai; (4) màn Studio A14 chưa có frame Figma nên dựng theo giao diện hiện có, cần duyệt; (5) kéo thả khối chỉ có e2e ở máy tính (điện thoại: khay khối cuộn ngang, kéo bằng chuột giả lập không đáng tin), phần còn lại có e2e cả hai cỡ. Kiểm: `AppProjectsTest` (7), `WorkshopIT` (7), `e2e/app-builder.spec.ts`, `app-preview.spec.ts` (hẹn giờ, biến, vòng lặp vô hạn, mã MV-XXXX, SSE, hai tab cùng sửa), `app-builder-studio.spec.ts`. Cần kiểm tay khi deploy: cảm biến lắc trên iPhone (xin quyền) và Android.
- C1 xong 1/12 (V74): đăng ký theo quốc gia, giá credit mới, thời hạn mã 1/3/6/9/12 tháng, bỏ chia doanh thu Kim cương. Xem AGENTS.md (mục "Thương hiệu", "Code Engine", "Ví AI Credit"). Khác plan hoặc điểm cần sếp biết: (1) `CenterSlugs` thêm: tên trùng từ cấm thành `<tên>-center`; trùng slug thử mỗi lần một transaction riêng; (2) `PUT /api/admin/branding` nhận cả `locale` và `billingCountry`, web màn Thương hiệu có hai ô đó; (3) bỏ thêm hai setting không còn dùng (`ai.payout_min_vnd`, `ai.revenue_actions_per_hour`); (4) web: `CountrySelect` (danh sách dựng tên nước sau khi hydrate vì ICU của Node và trình duyệt lệch), `useGuessedCountry`; (5) ngôn ngữ trung tâm áp cả khu quản trị trên host trung tâm (cookie người dùng vẫn thắng); (6) `loadtest/seed.py` đọc slug từ phản hồi đăng ký. Kiểm tra: api `CenterRegistrationIT` 43, `CodeEngineIT`, `AiTopupIT`, `SettingsAndAuditIT`, `SettingValidatorTest`, `ModularityTests`; web lint, typecheck; e2e 102 ca (auth, center-admin, code-engine, public-site, wallet, parent, moov-admin, library, send-codes) xanh sau khi sửa hai giả định cũ (slug bắt đầu bằng `e2e`, giá 1.000đ). Review (`/code-review` high, 7 phát hiện, đã sửa 7): ô tìm quốc gia CHỈ lọc, không tự đổi nước (nước quyết định cổng thanh toán), và dưới ô hiện cổng sẽ dùng; V74 chỉ thay giá nạp còn là placeholder và chỉ THÊM mốc 1, 9 tháng cho `code.credit_cost` (giữ giá đã chỉnh của 3, 6, 12); chữ "1 month" số ít ở thẻ PDF và en.json; bỏ regexp locale ở `BrandingController` (một chỗ kiểm là `CenterLanguages.SUPPORTED`). Ghi nhận, không đổi: đổi ngôn ngữ trung tâm không đổi `staff_users.locale` của chủ trung tâm (thư gửi chủ vẫn theo ngôn ngữ lúc đăng ký); đoán nước theo múi giờ giữ lại vì đã có dòng cổng thanh toán dưới ô. Trước khi deploy: đọc trên prod số dư `center_ai_revenue` và `ai_payout_requests` đang chờ (dự kiến 0).
- C2 xong 1/12 (V75): mẫu khoá học thay Kho Moov, AI điền theo mẫu, thẻ "Bắt đầu". Xem AGENTS.md (mục "Mẫu khoá học thay Kho Moov"). Khác plan hoặc điểm cần sếp biết: (1) chưa có frame Figma, chủ dự án chọn 1/12 dựng theo ngôn ngữ giao diện sẵn có, nên các màn mới (lưới mẫu, xem khung, "Làm theo mẫu", màn mẫu của Moov admin, thẻ "Bắt đầu") chỉ tham chiếu màn Khoá học, Thế giới; (2) khung mẫu cho phép không có gợi ý bài tập (`requireActivities = false`), xuất bản đòi ít nhất một bài học; (3) "Lấy khung từ khoá MOOV" trả bản nháp CHƯA lưu (`GET /api/moov-admin/templates/from-course/{id}`); (4) AI điền theo mẫu chỉ sinh năm dạng AI soạn được, gợi ý loại khác nằm lại ở `lessons.plan`; (5) thẻ "Bắt đầu" thay thẻ "Thiết lập app" cũ (logo, mời giáo viên) và chỉ OWNER thấy; (6) `OutlineEditor` tách `OutlineForm`; (7) giao diện danh sách Kho Moov và nút "Đưa vào kho" đã gỡ (api và `center_courses` giữ); (8) e2e: mục menu "Mẫu khoá học" chứa chữ "Khoá học" nên các spec mở menu đổi sang "Khoá học & Studio". Kiểm tra: api `CourseTemplateIT` 9, `StudioCourseIT` 12, `CenterOverviewIT`, `MoovAdminSecurityIT`, `ModularityTests`; web lint, typecheck; e2e 92 ca (activity-editor, center-admin, ai, public-site, moov-admin, templates, code-engine, students, wallet, exam-studio) và `library`, xanh. Review (`/code-review` high, 7 phát hiện, 4 sửa): thẻ "Bắt đầu" không hiện ở trung tâm MOOV (các bước nạp và lô mã không bao giờ xong); thêm mã lỗi `TEMPLATE_*`, `OUTLINE_*` vào en và vi; khung chỉ có gợi ý loại AI không soạn được báo `TEMPLATE_NO_AI_ACTIVITIES` và ẩn nút AI; `CenterSlugs` chuyển chữ ł, ø, æ, œ, ß... thành chữ Latin thường (không cắt đôi từ). Ghi nhận, không đổi: số dư doanh thu AI và yêu cầu rút đang chờ trên prod (đã ghi ở C1, đọc TRƯỚC khi deploy rồi hỏi chủ dự án); ngôn ngữ trung tâm gọi api một lần mỗi request ở host trung tâm (layout học sinh và quản trị đã gọi đúng hàm `getPublicCenter` có cache React nên không thêm lần nào; không cache giữa các request để đổi ngôn ngữ có hiệu lực ngay); email đã có tài khoản vẫn trả slug sinh từ tên (trả slug ngẫu nhiên sẽ làm lộ email đã đăng ký). Có một ca hydration flaky ở `code-engine` phone chỉ đỏ khi chạy sau nhiều ca, chạy riêng và chạy lại đều xanh (cũng gặp trước C2).
- C3 xong 1/12 (V76): thư viện ảnh có ba nguồn (kho ảnh chung của Moov, Pixabay). Xem AGENTS.md (mục "Thư viện media"). Khác plan hoặc điểm cần sếp biết: (1) chưa có frame Figma, chủ dự án chọn 1/12 dựng theo ngôn ngữ giao diện sẵn có; (2) bộ chọn ảnh giữ ô chọn có sẵn và thêm nút "Thêm ảnh từ kho" mở hộp thoại hai tab (Kho ảnh Moov, Pixabay), thay vì đổi cả ô chọn thành ba tab; ba tab đầy đủ nằm ở màn Thư viện media; (3) setting mới `media.stock_searches_per_hour` (120) và cấu hình `moovapp.stock.mode` (`off` mặc định, `fake` ở dev và test, `http` cần `MOOVAPP_PIXABAY_KEY`; đã thêm vào `infra/docker-compose.yml` và `.env.example`); (4) `GET /api/admin/media/usage` có `stockAvailable` để web ẩn tab Pixabay; (5) nhập ảnh tính vào hạn mức tải lên `media.uploads_per_hour`; (6) kho ảnh chung chỉ có ảnh (audio không chia sẻ được); (7) GCS `copyPrivate` đặt Content-Type, Disposition, Cache-Control tường minh từ bản gốc. Việc của chủ dự án: xin khoá API Pixabay (https://pixabay.com/api/docs/) và đặt `MOOVAPP_STOCK_MODE=http`, `MOOVAPP_PIXABAY_KEY` ở prod; thiếu thì tab Pixabay ẩn. Review (`/code-review` high, 7 phát hiện, đã sửa 7): trung tâm MOOV không có tab "Kho ảnh Moov" (không nhập từ chính nó, api 409 `MEDIA_SHARED_OWN`) và nút "Thêm ảnh từ kho" chỉ hiện khi có Pixabay; trang Pixabay kẹp ở 20 (Pixabay chỉ trả 500 kết quả); ghi nguồn Pixabay đi theo bản chép từ kho ảnh chung (web hiện theo `attribution.provider`, không theo `source`); ảnh gốc bị xoá đúng lúc nhập là 404 thay vì 500; CSP Pixabay chỉ tính ở nhánh host trung tâm của `proxy.ts`; biến Pixabay đặt sau khối AI ở `.env.example` và `docker-compose.yml`; `ProductionConfigGuard` chặn `moovapp.stock.mode` lạ. Kiểm tra: api `MediaSharedIT` 13, `PixabayStockTest` 9, `MediaIT` 24, `GcsFileStorageTest`, `LocalFileStorageTest`, `ProductionConfigGuardTest`, `SettingsAndAuditIT`, `ModularityTests`; web lint, typecheck; e2e `media.spec.ts` (thêm Pixabay giả, kho ảnh chung, CSP) cả desktop và phone.
- C4 xong 1/12 (V77): thương hiệu mở rộng. Xem AGENTS.md (mục "Thương hiệu trung tâm"). Khác plan hoặc điểm cần sếp biết: (1) chưa có frame Figma, dựng theo ngôn ngữ giao diện sẵn có; (2) màu chính và màu phụ có tác dụng ở các phần đã dùng token (nút, form, player, thanh tiến độ, nền, bo góc, font, banner đầu trang chủ, manifest, màu thanh trình duyệt); thẻ hero và vài khối `site-*` màu cứng chưa đổi cho tới C6; (3) nền quá tối bị app bỏ qua (màn Thương hiệu báo trước), màu chính hay phụ quá nhạt thì báo nhưng vẫn lưu; (4) ảnh bìa tối thiểu 600×200, tối đa 4MB, ra JPEG; (5) công tắc ẩn dấu Moov chỉ ảnh hưởng email gửi học sinh và phụ huynh và chữ "Chạy trên Moov App" ở màn vào, giữ dòng chống mạo danh. Lưu ý BrighFT: màu chính họ đã chọn bắt đầu hiện trên app sau khi deploy, xem lại trước khi deploy. Review (`/code-review` high, 9 phát hiện, đã sửa 9; 3 phát hiện nằm ở code C3 nên sửa luôn ở commit này): thân thư "PIN phụ huynh đã đổi" còn nhắc "Moov App" khi ẩn dấu Moov (nay cờ phủ cả thân thư, test duyệt cả 7 mẫu thư học sinh và phụ huynh); cờ ẩn dấu đọc một lần cho cả lô gửi mã; Javadoc `EmailOutbox.enqueue` bị chèn lệch; `MOOVAPP_STOCK_MODE=` rỗng là tắt (trước đây api không khởi động); câu lỗi ảnh bìa riêng (không nói 2 MB của logo); trường rỗng (font, bo góc, màu) là mặc định như null; hạn mức tải logo và ảnh bìa thành setting `branding.uploads_per_hour` (thêm vào V77, 123 setting); nhập ảnh đã nhập và tìm khi kho tắt không còn tốn hạn mức; Pixabay có trần chung 80 lượt/phút, 429 thành `STOCK_BUSY`, tìm trùng từ khoá chỉ gọi một lần. Kiểm tra: api `BrandingIT` 29, `EmailTemplatesTest`, `HideMoovBadgeEmailIT`, `PixabayStockTest` 11, `MediaSharedIT` 14, `SettingsAndAuditIT`, `ModularityTests`; web lint, typecheck; e2e `center-admin.spec.ts` (thêm thương hiệu mở rộng và ảnh bìa nhỏ), `media.spec.ts`, `brand.spec.ts` (hàm màu), `leaderboard.spec.ts` (sửa số huy hiệu 4/10 đã lệch từ trước) cả desktop và phone.
- C5 xong 1/12 (V78): tên miền riêng của trung tâm. Xem AGENTS.md (mục "Thương hiệu trung tâm", bốn dòng "Tên miền riêng", "Phân giải tenant", "Cookie học sinh", "Link", "ask"). Khác plan hoặc điểm cần sếp biết: (1) chưa có frame Figma, dựng theo ngôn ngữ giao diện sẵn có; (2) kiểm lại cũng đòi bản ghi TXT còn đó (không chỉ IP), và hai lượt liên tiếp thất bại mới LAPSED (chống chủ cũ giữ tên miền đã đổi chủ, và thoáng lỗi DNS); (3) dòng chưa xác minh không giữ chỗ tên miền; (4) setting mới `domain.checks_per_hour` (20), `domain.changes_per_day` (10); (5) các link gửi qua email cũ giữ địa chỉ cũ; (6) api trả `origin` ở danh sách trung tâm của học sinh, Pass Code và danh bạ (web dùng nó, không tự ghép). Việc của chủ dự án trước khi bật ở prod: tạo record `domains.app.moovpark.com` (A, DNS only) và đặt `MOOVAPP_VM_PUBLIC_IPS=<IP VM>` trong `.env` (thiếu thì mục "Tên miền riêng" ẩn); sau deploy kiểm `ask` trả 404 cho tên miền lạ (infra/README.md, mục "Tên miền riêng"); khách dùng Cloudflare proxy (đám mây cam) phải chuyển sang DNS only. Review (`/code-review` high, 10 phát hiện, đã sửa 10; ba cái nằm ở code C3 và C4 nên sửa luôn): resolver hỏng không làm tên miền LAPSED; link của trung tâm bị khoá rơi về subdomain; job có khoá advisory; bấm đúp không báo nhầm DOMAIN_TAKEN; IP của VM so theo dạng chuẩn (IPv6, dấu phẩy thừa); lớp chặn nguồn nội bộ của `ask` thật sự có tác dụng (`/internal` bỏ qua `ForwardedHeaderFilter`); chuyển hướng http sang https cho tên miền riêng ở Caddy; `PUT /api/admin/branding` thiếu `hideMoovBadge` bị 400 thay vì xoá thương hiệu; nhập ảnh Pixabay khi hết quota không gọi Pixabay; đọc thân phản hồi Pixabay có hạn tổng 20 giây. Kiểm tra: api `CustomDomainIT` 22, `DomainPropertiesTest`, `TenantResolverTest`, `OriginCheckFilterTest`, `ProductionConfigGuardTest`, `BrandingIT`, `MediaSharedIT`, `PixabayStockTest`, `DirectoryIT`, `HomeIT`, `StudentAuthIT`, `SettingsAndAuditIT`, `ModularityTests` (bộ đầy đủ chạy 1440 test, chỉ `ArenaIT` luồng SSE lúc đó lỗi do `ConcurrentModificationException` của `MockHttpServletResponse`, chạy lại riêng thì qua: hay chập chờn, không liên quan C5); web lint, typecheck; e2e `center-admin.spec.ts` (thêm tên miền riêng, desktop và phone), `security-headers`, `brand`, `library`; Caddyfile qua `caddy adapt` và `caddy validate`.
- C6 đang làm, lát 1 xong 1/12: đổi "AI Credit" thành "Kim cương" (vi) và "Diamonds" (en) ở mọi chữ người dùng thấy (29 chuỗi mỗi file ngôn ngữ, email link trả tiền, câu lỗi của api, e2e); tên trong code, api và mã lỗi giữ nguyên; Credit của trung tâm (ví mã kích hoạt) KHÔNG đổi. Lát 2 xong 1/12 (V79): XP và cấp mở khoá đồ (`shop_items.required_level`: DJ 2, Neon 3, Khám phá 4, Biển 5, Vũ trụ 6, Hiệp sĩ 8; Rồng Lửa vẫn chỉ cần huy hiệu), cửa hàng ghi "Mở ở cấp N", danh hiệu theo dải cấp, hộp chúc mừng lên cấp kèm món vừa mở (chưa có frame Figma), XP ở màn xong bài dùng icon sao; test `ShopIT` (khoá theo cấp), `level.spec.ts`, e2e cửa hàng. Lát 3 xong 1/12: Luyện nói và Luyện viết (`GET /api/student/practice`, `/practice/speaking`, `/practice/writing`, đường vào ở trang Em; chưa có frame Figma, dựng theo ngôn ngữ các màn game; test `PracticeIT`, e2e `practice.spec.ts`). Lát 4 xong 1/12: "Xin bố mẹ" (`AskParents`: Gửi cho bố mẹ bằng `navigator.share`, Hiện mã QR bằng `qrcode` 1.5.4 vẽ ở máy, sao chép) ở hộp hết Kim cương và nút "+" cạnh số Kim cương ở thanh trên (máy tính); nút "+" cho điện thoại và chế độ phụ huynh (`ParentAi.tsx`) chưa làm (chờ frame Figma và khung app mới). Review lát 1 đến 4 (`/code-review` high, 7 phát hiện, đã sửa 7): hộp lên cấp tải lại danh mục cửa hàng khi sắp hiện (cờ `locked` cache có thể theo cấp cũ) và chỉ tải khi cần; hộp "Xin bố mẹ" nằm ngoài khung ẩn theo cỡ màn hình; `PracticeService` không `@Transactional`; mô tả đơn VNPAY và câu lỗi còn "credit" đã đổi; nút bị khoá có kiểu mờ; mã QR có thông báo lỗi; ghi chú số câu SQL của cửa hàng. Lát 5 xong 1/12 (khung app, đối chiếu Figma V1-01, V2-01, V2-02, V3-17 bằng ảnh chụp 3 lượt gọi Figma, chụp app ở 1440 và 390). Bảng khác biệt đã xử lý: (1) thanh trên màn học: bỏ menu chuyển trung tâm và chevron, chỉ logo và tên trung tâm; avatar có Lv và vòng tiến độ; (2) màn game: nền navy, HUD ô icon 3D ở máy tính (V2-01), ribbon xanh lá và khung trắng nổi, nút về (V2-02), theme đã mua đổi ảnh nền; (3) điện thoại: thanh tab dưới giữ như V3-17 (Thế giới, Nhiệm vụ, Đấu trường hay Xếp hạng, Cửa hàng, Em), màn game có hàng đầu nút về + ribbon + chip năng lượng; (4) chế độ phụ huynh chỉ logo trung tâm; (5) `kit.css` sửa ghi chú "không HUD ô icon to, không ribbon có đuôi". Khác Figma có chủ ý: V2-02 (Xếp hạng) vẽ bục nổi trên navy không khung trắng, app giữ khung trắng chung cho mọi màn game để gọn; "Nhiệm vụ" là khung nổi trên hub như V2-01; thanh tab điện thoại giữ Đấu trường thay Xếp hạng khi trung tâm tắt bảng xếp hạng. Chưa làm: hộp "+" Kim cương riêng cho điện thoại và `ParentAi.tsx`. Review lát 5 (`/code-review` high, 8 phát hiện, đã sửa 8): khung game trên điện thoại thêm vùng an toàn phía trên (tai thỏ) và chiều cao đủ màn; ribbon xanh lá đậm hơn cho đủ tương phản; ô Từ vựng không còn sáng cùng Sổ tay; khung game chỉ khi đã đăng nhập (chưa đăng nhập về khung sáng có tên trung tâm); màn Nhiệm vụ rỗng có h1 đúng; bỏ chuỗi i18n mồ côi của menu chuyển trung tâm; AGENTS.md. Còn lại của C6: không còn (trừ hộp "+" Kim cương cho điện thoại và `ParentAi.tsx` nêu trên) học sinh theo Figma (HUD, nền navy, avatar có Lv, nút "+" Kim cương), bỏ chọn trung tâm khỏi thanh trên.
- C7 xong 1/12 (V80): bản đồ phòng và đồ sưu tầm; ảnh nền 8 phòng của CẢ 8 thế giới (64 ảnh) đã sinh bằng AI ở Figma (chờ chủ dự án duyệt), đồ vật nhỏ còn là icon tạm. Xem AGENTS.md (mục "Bản đồ phòng và đồ sưu tầm") và `docs/design/worlds/rooms.md` (danh sách phòng, prompt, quy cách ảnh của 8 thế giới). Khác plan hoặc điểm cần sếp biết: (1) ảnh nền 64 phòng (8 thế giới × 8) sinh 1/12 bằng Figma AI (64 lượt, tốn credit Figma AI của file; ảnh nằm trong file Figma và ở `public/site/rooms/<thế giới>/`), chờ chủ dự án duyệt; phòng nào chưa đạt thì sinh lại và thay file cùng tên; đồ vật nhỏ vẫn là icon tạm; (2) cả 8 thế giới có gói cảnh; `LessonPath` còn cho máy tính (`WorldStage` dùng linh vật là nhân vật mặc đồ em đã mua) và cho thế giới mới chưa có gói; (3) món sưu tầm: 8 món mỗi thế giới, khoá bảy thế giới còn lại vẫn `<thế giới>-1..8` (không đổi api), tên món ở i18n; (4) api không kiểm em đã mở phòng nào (bản đồ tính ở web), món không có giá trị ngoài album; (5) nhân vật "đi" chỉ khi bài đang học đổi trong cùng một phòng so với lần mở bản đồ trước (qua phòng khác thì đứng ở bài mới). Kiểm tra: api `CollectiblesIT` 6; web lint, typecheck; e2e `rooms.spec.ts` (xếp chặng vào phòng, gói cảnh, sương và ổ khoá, tìm món sưu tầm và album, giảm chuyển động, gói cảnh cả 8 thế giới (ảnh có thật), thế giới khác Lâu Đài cũng có phòng, đo ảnh tải dưới 1,2MB) ở 390. Review (`/code-review` high, 8 phát hiện, đã sửa 8): cuộn tới phòng hiện tại sau khi đã đo bề ngang; phòng chặng sau chỉ khoá khi em chưa làm bài nào ở đó (làm lệch thứ tự vẫn ôn được); đồ vật giấu món vào được bằng bàn phím và có tên phòng; đồ vật không đứng yên sau lần chạm đầu; thông báo tìm thấy không bị tắt nhầm; nhân vật đi đúng khi bài hiện tại đổi lúc bản đồ đang mở; album theo thứ tự hành trình; sửa ghi chú.
- G0a xong 2/12: deploy prod `manual-4239de0` (commit `4239de0`) bằng `docker save` + ssh vì GitHub Actions bị chặn spending limit. Flyway V74–V80 xanh (76 migration thành công, 0 lỗi); api healthy; web/caddy cùng tag; `app.moovpark.com` và `bright-future.app.moovpark.com` trả 200. Backup trước deploy ở GCS và local (`moovapp-2026-12-02T0650Z-12c8121c.dump`), rollback image tag `rollback-2026-12-02`. Kiểm tra: api `BUILD SUCCESSFUL` 21m30s; web lint, typecheck, build exit 0; health UP; public smoke 200.
  - 2/12 bật web push, Pixabay, tên miền riêng: thêm mapping VAPID vào compose (`45b2854`), đặt `MOOVAPP_VAPID_*` (không phải khoá dev), `MOOVAPP_STOCK_MODE=http` + key, `MOOVAPP_VM_PUBLIC_IPS=136.110.63.42`; recreate api, env trong container đủ, health UP, Pixabay trả kết quả thật, `ask` trả 404 host lạ. Chưa thử push trên iPhone/Android thật và chưa thử xác minh một tên miền khách thật. VNPAY vẫn trỏ sandbox, PayPal chưa cấu hình; public site đang nói PayPal dùng được. 64 ảnh phòng C7 chưa được duyệt.
  - 2/12 (tag `manual-b185ee9`): tab Pixabay hiện ảnh phổ biến khi chưa gõ từ khoá (api cho `q` rỗng, `order=popular`); sửa cột khoá Sổ tay từ vựng bị tràn và nút "Thêm tên miền" lệch hàng. Kiểm tra: api `MediaSharedIT`, `PixabayStockTest`; web lint, typecheck, i18n; e2e `media`, `vocab`, `center-admin` 24/24 ở cả desktop và phone. Backup trước deploy `gs://moov-app-backups/db/moovapp-2026-12-02T0915Z-557d2827.dump`; rollback image `rollback-2026-12-02-2`.
  - 2/12 (tag `manual-bb34d85`, chỉ web): ẩn tab kho ảnh chung Moov, đổi tab Pixabay thành "Kho ảnh"; giữ dòng "Nguồn: Pixabay" và tên tác giả, ẩn nút "Chia sẻ"; API kho ảnh chung giữ nguyên cho dữ liệu cũ. e2e `media` 4/4 ở desktop và phone. Rollback `rollback-2026-12-02-3`.
  - 2/12: phát hiện khoá VAPID thật bị dán vào `infra/.env.example` (file tracked). Đã trả file về placeholder, không commit, và xoay cặp VAPID mới trên prod. Đăng ký push cũ (nếu có) phải bật lại.
- Tiếp theo: B29 và U21 (giao diện FR, JA, KO), B30 và U22 (giao diện người lớn), Lát cuối. G0a đã xong 2/12; G0c/G0d/G0e còn.
- A1 (Nhóm 10) xong 8/12, không migration: nhiều màn hình cho Xưởng App (`design.screens`, `component.screen`, lệnh `open_screen` và `close_screen`, màn đóng mở chồng nhau tối đa 10). Mô tả đầy đủ ở mục "Xưởng App kiểu App Inventor" của `AGENTS.md`. Khác plan: tối đa 5 màn đặt tên `Screen1` đến `Screen9` (không đổi tên màn), tên thành phần duy nhất trên cả dự án (khối nhắc tới thành phần bằng tên, không có phạm vi theo màn; tên `Screen2` cho thành phần vẫn hợp lệ khi chưa có màn đó), đổi màn chạy SAU khi sự kiện đang chạy xong và một sự kiện chỉ được đổi màn một lần. `/code-review` high: 10 phát hiện, sửa 10. Kiểm: `AppProjectsTest` 13, `WorkshopIT` 8, `AppPublicationIT` 15, `AppTextsTest` 6, `ActivityCodecTest` 25, `e2e/app-screens.spec.ts` (10 ca, thuần TS), `e2e/app-screens-ui.spec.ts`, và `app-builder`, `app-builder-studio`, `app-preview`, `app-publish` vẫn xanh cả hai cỡ màn; lint và typecheck sạch.
- A2 (Nhóm 10) xong 8/12, không migration: khối thủ tục có tham số (`proc_def`, `proc_call`, tối đa 10 thủ tục và 3 tham số, không có giá trị trả về) và bốn thành phần mới Slider, CheckBox, Notifier (báo, hỏi chọn), TextToSpeech. Mô tả ở mục "Xưởng App kiểu App Inventor" của `AGENTS.md`. Khác plan: Notifier hỏi chọn có đúng hai nút và trả lựa chọn qua thuộc tính `Choice` + sự kiện `AfterChoosing` (không có tham số sự kiện); hộp thoại vẽ trong khung chạy chứ không dùng `alert` của trình duyệt.
- L1 (Nhóm 10) xong 8/12, không migration, không api: nút "Xem code" ở Xưởng App và bài Robot mở hộp thoại chỉ đọc hiện chương trình khối dưới dạng JavaScript và Python, có tô màu và nút chép. Hàm thuần `toJavaScript`/`toPython` (`features/workshop/codeView.ts`) và `robotToJavaScript`/`robotToPython` (`code-grid/codeView.ts`), hộp thoại dùng chung `shared/codeView/`. Mã sinh ra để ĐỌC, không chạy và không gửi đi đâu. Golden test ở `e2e/code-view.spec.ts`. L2 (lộ trình, huy hiệu cấp lập trình) còn lại.
- A3 (Nhóm 10) xong 8/12, không migration: thành phần ẩn TinyDB lưu khoá-giá trị ở máy em bằng `localStorage` (ngăn riêng cho dự án đang làm và cho từng app đã cài), lệnh `StoreValue`, `ClearTag`, `ClearAll` và khối đọc `db_get`. Mô tả ở mục "Xưởng App kiểu App Inventor" của `AGENTS.md`. Khác plan: chỉ lưu số, chữ, đúng/sai (chưa lưu danh sách); đọc là khối giá trị riêng vì lệnh `call` không có giá trị trả về; trần 100 mục, 500 ký tự mỗi chữ, 40.000 ký tự mỗi ngăn.
- A4 (Nhóm 10) xong 8/12, không migration: thành phần `Canvas` (vẽ điểm, đường, hình tròn; chạm và kéo), nhân vật `ImageSprite` và `Ball` (vị trí, tốc độ, hướng, chạm cạnh, va chạm, kéo, bật lại). Mô tả ở mục "Xưởng App kiểu App Inventor" của `AGENTS.md`. Khác plan: sự kiện không có tham số (thông tin đọc qua thuộc tính chỉ-chạy như `TouchedX`, `Edge`, `Other`); khung vẽ tối đa 300 điểm ngang (vừa khung điện thoại); nhân vật di chuyển bằng `requestAnimationFrame` theo thời gian thực (bước tối đa 100 ms) thay vì đồng hồ 100 ms của Timer, ngân sách 5000 bước vẫn tính riêng cho từng sự kiện; trần 20 nhân vật mỗi Canvas và 1000 hình vẽ.
- L2 (Nhóm 10) xong 8/12, V89: bốn huy hiệu cấp lập trình (`CODE_ROBOT`, `CODE_STAGE`, `CODE_APP`, `CODE_TEXT`) trao khi em đạt điểm tối đa ở một bài loại đó, và khung khoá mẫu "Lập trình 5–14" (`course-templates/lap-trinh-5-14.json`, khung trống chờ giáo viên điền). Chặng Sân khấu Bé thêm ở J1. Mô tả ở mục "Xưởng App kiểu App Inventor" của `AGENTS.md`.
- J1 (Nhóm 10) xong 8/12, V90, snapshot `schema: 14`: phần api của Sân khấu Bé (loại bài `BLOCK_JR`, ScratchJr chuyển sang Moov App): `content.JrInspector` (hàm thuần kiểm file "moov-jr v1", danh sách opcode cho phép đúng theo ScratchJr), nội dung bài `ActivityContent.Jr` (đề, dự án mẫu `JR_PROJECT`, rubric `minSprites`, `minPages`, `requiredOpcodes`, `minBlocks`), bảng `jr_projects` (dùng chung bảng dọn file `stage_file_trash` và `StageFileJanitor` với Sân khấu Khối), `JrProject*` ở `workshop`, đường nộp tin cậy của `learning` nhận cả hai loại dự án (mỗi endpoint chỉ chấm loại của nó), huy hiệu `CODE_JR`, Caddy `@jr_upload`. Mô tả ở mục "Sân khấu Bé" của `AGENTS.md`. Khác plan: dự án là JSON `{v, project, files}` (không zip, đuôi tải `.json`); media kind mới `JR_PROJECT` (cột `media_assets.kind` nới `varchar(16)`); trang chỉ có thêm `num` và `bkg`; thư viện dựng sẵn của ScratchJr nhận ra bằng tên chứa `/`. Web (J2 xong 9/12, J3 còn lại); khung "Lập trình 5–14" thêm chặng Sân khấu Bé ở J2.
- G1 (Nhóm 10) xong 8/12, V91: phần api của Phòng trưng bày (module `workshop`): em gửi dự án ĐÃ LƯU của một bài (Xưởng App, Sân khấu Khối, Sân khấu Bé) lên phòng trưng bày của trung tâm mình, giáo viên duyệt (`PENDING`, `APPROVED`, `HIDDEN`) thì bạn cùng trung tâm mới thấy; bảng `showcase_items` (bản chụp: APP giữ `design`, `blocks`, `asset_ids`, STAGE và JR sao file sang key mới ở bucket riêng tư), `showcase_reactions` (một em một cảm xúc, khoá `LIKE`, `LOVE`, `WOW`, `CLAP`, `STAR`), `showcase_reports` (một em một báo cáo, đủ `showcase.report_hide_threshold` em thì tự ẩn); `like_count` và `report_count` do trigger DB giữ khớp, trigger xoá mục đặt file vào `stage_file_trash` và janitor tính cả `showcase_items`. Công tắc `showcase.enabled` mặc định TẮT là nút dừng khẩn. Chỉ biệt danh ra ngoài (không tên thật, id, liên hệ), chữ APP quét như khi cài app, chữ trong file STAGE và JR do giáo viên duyệt chặn. Endpoint `/api/student/showcase/*` và `/api/admin/showcase/*`; mô tả ở mục "Phòng trưng bày" của `AGENTS.md`. Khác kế hoạch ở `docs/MOOV_APP_NHOM_10_CHI_TIET.md`: tên hiện CHỈ là biệt danh (không "Tên + chữ đầu họ"). Còn lại: G2 (web, xong, xem bullet kế), G3 (remix).
- G2 (Nhóm 10) xong 8/12, chủ yếu web (api chỉ thêm `GET /api/student/showcase/submittable`, không qua cổng "máy đang học"; không migration): màn học sinh `/showcase` (menu Em, ẩn khi `showcase.enabled` tắt; thư viện tác phẩm đã duyệt lọc theo loại, năm cảm xúc bật tắt, báo cáo có chọn lý do và xác nhận, tab "Của em" có trạng thái và xoá, hộp "Chia sẻ dự án" lấy các bài APP_BUILDER, BLOCK_STAGE, BLOCK_JR ở khoá còn hạn từ `/submittable`; gửi lại cùng bài thay bản cũ) và `/showcase/<id>` (APP chạy bằng `RunnerView` của `/run`, Sân khấu Khối chạy chỉ xem trong iframe cách ly nạp `/file`, Sân khấu Bé hiện lời nhắn vì chưa có trình chạy web); màn giáo viên `/admin/showcase` (Chờ duyệt, Đã duyệt, Đã ẩn, Tất cả; số báo cáo, lý do ẩn, xem trước cùng trình chạy qua đường `/api/admin/showcase`, duyệt, ẩn, xoá có hỏi lại). Phần dùng chung ở `web/src/features/showcase/`. e2e `showcase.spec.ts` (desktop và phone). Khác kế hoạch: (1) KHÔNG làm trang chơi Sân khấu Khối riêng cho điện thoại (PWA theo mẫu `PublishDialog`): api G1 không có publication cho Sân khấu Khối (chỉ file của mục trưng bày đã duyệt, và bản chạy xem đã mở được trên điện thoại ở `/showcase/<id>`); cần thêm bảng và endpoint kiểu `app_publications` cho `stage_projects` nên để làm sau (không thêm api trong G2). (2) Danh sách bài em gửi được không lọc theo `done` mà theo `saved` (api chỉ đòi đã LƯU dự án; bài chưa lưu bị khoá trong hộp). (3) Cảm xúc chỉ có tổng số (api chỉ trả `likeCount` chung, không đếm theo từng emoji). (4) Lối vào chỉ ở menu Em (thanh dưới đã đủ 5 mục); trạng thái bật tắt suy từ 403 `SHOWCASE_OFF` của danh sách cỡ 1. (5) e2e chưa phủ Sân khấu Bé (chưa có file mẫu `moov-jr`). Còn lại: G3 (remix), link chơi Sân khấu Khối trên điện thoại.
- G3 (Nhóm 10) xong 8/12, V92 (api và web): em bấm Remix ở tác phẩm ĐÃ DUYỆT của bạn cùng trung tâm để sao thành "dự án tự do" của riêng mình (không thuộc bài nào, không chấm điểm, không lượt làm bài, không tính huy hiệu hay điểm). Bảng mới `free_projects` (các bảng dự án hiện có khoá theo bài tập nên không dùng được): APP giữ thiết kế và khối trong dòng, STAGE sao file sang key mới `centers/<c>/free/...` (APP sao cả media) (trigger xoá + janitor an toàn). Tối đa `showcase.free_projects_max` (10) dự án mỗi em (409 `FREE_PROJECT_LIMIT`), `showcase.remixes_per_hour` (20); remix một mục chỉ một lần (lần sau trả bản đã có); nhãn "Remix từ dự án của <biệt danh hay Bạn nhỏ>" tra lại lúc đọc, không lưu tên; `showcase_items.remix_count` do trigger giữ khớp và hiện ở thẻ tác phẩm. Web: nút Remix ở `/showcase/<id>`, tab "Dự án tự do", trang `/showcase/free/<id>` (xem, chạy thử, xoá). e2e `showcase.spec.ts` (ca remix, desktop và phone), `ShowcaseIT` thêm 5 ca. Khác kế hoạch: (1) dự án tự do chỉ XEM và CHẠY THỬ, chưa SỬA: trình sửa Xưởng App và Sân khấu Khối gắn với endpoint theo bài (có version) và chấm điểm; làm được cần PUT có version riêng cho `free_projects` rồi cho player nhận nguồn khác (khoá, bài): ghi là việc sau (G3b). (2) Mục của chính em không remix được (403), như thả cảm xúc. (3) Tên tab là "Dự án tự do" (không phải "Dự án của em") vì "Của em" đã là tab các tác phẩm em đã gửi. (4) Sau review: dự án APP tự chứa (media sao sang key của em, `free_project_media`); kiểm duyệt đi theo bản sao (giáo viên ẩn hay đủ báo cáo thì bản sao của phiên bản đó `taken_down`, duyệt lại thì mở, giáo viên xoá mục thì xoá bản sao, em tự xoá mục đã duyệt thì bản sao còn); chỉ remix APP và STAGE (Sân khấu Bé 409 `REMIX_KIND_UNSUPPORTED` tới J2); đăng xuất xoá TinyDB của mọi ngăn trừ app đã cài. Còn lại: sửa dự án tự do (G3b), link chơi Sân khấu Khối trên điện thoại.
- J0 (Nhóm 10) xong 8/12, chỉ `tools/jr-build` (không api, không web): bộ hình riêng của Moov (16 nhân vật, 8 nền, 10 âm thanh tự vẽ, tự tổng hợp; `art/`, giấy phép `art/LICENSE-ART.md`), `build.sh` ghim ScratchJr `ff15b0f` cộng patch 0001 đến 0005 (chỉ trang soạn, thư viện Moov, font và logo, tiếng Việt, `jr-exit` và chế độ chỉ chơi), shim và bộ nạp `postMessage`, kiểm bằng Playwright (Chromium, WebKit), `JrInspector` thật và tablet Android giả lập. Mô tả ở `tools/jr-build/README.md`.
- J2 (Nhóm 10) xong 9/12 (web, api chỉ đổi remix; không migration): bài Sân khấu Bé chạy trong app học sinh (`features/activities/jr/`: `jrHost`, `jrProject`, `JrFrame`, `BlockJrPlayer`; tự lưu, nháp trên máy, xung đột, nộp qua `.../jr/submit`; dưới 768 px chỉ chơi), gói ghim bằng `web/jr.lock.json` + `scripts/copy-jr.mjs` (`JR_REQUIRED=1` ở Dockerfile), CSP `/jr/*` không `unsafe-eval` và không `unsafe-inline`. Phòng trưng bày và dự án tự do chơi xem Sân khấu Bé (`JrViewer`); remix JR mở ở api (`FreeProjectService`, key `.json`). Khung "Lập trình 5–14" có chặng 1 Sân khấu Bé (5 chặng). Mô tả ở mục "Sân khấu Bé" của `AGENTS.md`. Khác plan: (1) chạy thử với CSP thật lộ ra hai chỗ của bản gốc vi phạm CSP mà spike không thấy (máy chủ thử không có CSP): script inline trong `editor.html` và `eval` các biểu thức CSS; vá bằng patch 0006 (bộ tính chỉ nhận năm dạng biểu thức có trong CSS), gói dựng lại thành `ff15b0f-a60a04b1`, `verify-dist.mjs` và `test/serve.py` giờ kiểm CSP; (2) trình soạn chỉ có ở bài (không có Editor trong Studio: đó là J3). (3) sau review: tin `jr-loaded` mới của khung (trình soạn nạp xong dự án) làm mốc "trình soạn tự ghi lúc mở", vì bundle chỉ tải sau `jr-init` nên mốc 3 giây tính từ `jr-init` coi việc mở bài là em sửa và tự lưu. e2e `jr.spec.ts` (desktop và phone), `jr-project.spec.ts` (hàm thuần), ca Sân khấu Bé ở `showcase.spec.ts`; `ShowcaseIT` (remix JR), `CodingPathTemplateTest`. Sửa kèm test đã lệch từ J1, G1 (snapshot `schema: 14`, 152 setting) ở `CourseLanguagesIT`, `CenterWorldIT`, `ExamStudioIT`, `StudioTreeIT`, `SettingsAndAuditIT`, và hai e2e cũ: `auth.spec.ts` bỏ dòng cổng thanh toán đã gỡ ở form đăng ký, `ai.spec.ts` tự tắt AI thay vì dựa vào giá trị trong DB dev. Việc deploy: tải `tools/jr-build/dist/jr-ff15b0f-a60a04b1.tar.gz` lên `url` của lock TRƯỚC khi build image. Còn lại: kiểm iPad Safari và máy thật.
- J3 (Nhóm 10) xong 9/12 (web, api một endpoint; không migration): Studio soạn bài Sân khấu Bé (`JrEditor`: đề, dự án mẫu, tiêu chí), dự án mẫu soạn ngay trong Studio bằng trình soạn của học sinh rồi lưu thành media `JR_PROJECT` mới, mở lại qua `GET /api/admin/media/{id}/file` (mới: chỉ dự án của trung tâm, cả `.sb3` của Sân khấu Khối), giáo viên xem bài làm và chơi thử ngay trong Studio (`JrTeacherView`), hộp giấy phép BSD (`JrLicense`, câu bản quyền nguyên văn), service worker cache `/jr/`. Khác plan: (1) plan theo mẫu S3 (dự án mẫu tải file lên); Sân khấu Bé không có công cụ ngoài nào làm ra file nên thêm trình soạn trong Studio và endpoint tải file; (2) giáo viên xem bài làm bằng khung chỉ xem thay vì chỉ tải file. Mô tả ở mục "Sân khấu Bé" của `AGENTS.md`. e2e `jr-studio.spec.ts` (desktop và phone), `JrIT` (tải file dự án mẫu, A/B).

| Lát | Nội dung | Trạng thái |
|---|---|---|
| Lát 0 | Go-live GĐ2: deploy, bật tắt từng tính năng AI, backup và giám sát, thanh toán và email thật, máy thật, dọn | G0a xong 2/12; G0b, G0f dev xong; G0c/G0d/G0e còn |
| B22 | Nền SSE, lõi Đấu trường | Xong 29/11, đã review và sửa, đã push |
| B23 | Thách đấu bằng mã, mời bạn | Xong 29/11, đã review và sửa, đã commit, đã push |
| U13 | Giao diện Đấu trường: sảnh, ghép trận, trong trận, kết quả (V2-10 đến V2-13) | Xong 29/11, đã review và sửa, đã commit, đã push |
| U14 | Giao diện thách đấu bằng mã, mời bạn (V2-18), `/moi/<mã>`, huy hiệu, gỡ nhãn "Sắp ra mắt" | Xong 29/11, đã review và sửa, đã commit, đã push |
| A10 | Moov admin: mùa, chủ đề, bộ câu Đấu trường | Xong 29/11, đã review và sửa, đã commit, đã push (chưa có frame Figma) |
| B24 | Loại bài `CODE_GRID` (lập trình Robot) | Xong 29/11, đã review và sửa, đã commit, đã push |
| U15 | Player khối lệnh (Blockly) | Xong 29/11, đã review và sửa, đã commit, đã push |
| A11 | Studio soạn màn chơi (V6-07) | Xong 29/11, đã review và sửa, đã commit, đã push |
| B25 | `PASSAGE`, giờ theo phần, thang điểm IELTS/TOEIC, chấm Writing | Xong 29/11, đã review và sửa, đã commit, đã push |
| U16 | Sảnh thi, phòng thi theo phần, kết quả band | Xong 29/11, đã review và sửa, đã commit, đã push |
| A12 | Soạn đề IELTS/TOEIC, chấm Writing | Xong 29/11, đã review và sửa, đã commit, đã push |
| U17 | Offline: hàng đợi bền, bài giữ trên máy | Xong 29/11, đã review và sửa, đã commit, đã push |
| B26, U18 | Web push: đăng ký, hàng đợi, VAPID bằng JDK, nút Bật thông báo | Xong 29/11, đã review và sửa, đã commit, đã push |
| B27 | `CODE_TEXT` (Python/JS), AI Code Debugger | Xong 29/11, đã review và sửa, đã commit, đã push |
| U19 | Bộ chạy mã trong iframe sandbox | Xong 29/11, đã review và sửa, đã commit, đã push |
| A13 | Studio soạn bài Python/JS | Xong 29/11, đã review và sửa, đã commit, đã push |
| B28 | `APP_BUILDER`, dự án, chạy thử trên máy khác | Xong 30/11, đã review và sửa, đã commit, đã push |
| U20 | Xưởng App: thiết kế, khối, bộ chạy | Xong 30/11, đã review và sửa, đã commit, đã push |
| A14 | Studio soạn dự án mẫu và rubric | Xong 30/11, đã review và sửa, đã commit, đã push |
| C1 | Đăng ký theo quốc gia (ngôn ngữ, cách thanh toán), giá credit mới, thời hạn mã 1/3/6/9/12 tháng, bỏ chia 20% tiền Kim cương cho trung tâm | Xong 1/12, đã review và sửa, đã commit, đã push |
| C2 | Mẫu khoá thay Kho Moov, AI điền theo mẫu, danh sách "Bắt đầu" | Xong 1/12, đã review và sửa, đã commit, đã push |
| C3 | Thư viện ảnh: kho ảnh chung Moov và Pixabay | Xong 1/12, đã review và sửa, đã commit, đã push |
| C4 | Thương hiệu mở rộng (màu thương hiệu có tác dụng ở app học sinh) | Xong 1/12, đã review và sửa, đã commit, đã push |
| C5 | Tên miền riêng của trung tâm | Xong 1/12, đã review và sửa, đã commit, đã push |
| C6 | App học sinh khớp Figma: HUD, màn game nền navy, Kim cương, XP và cấp, avatar, Luyện nói và Luyện viết | Xong 1/12, đã review và sửa, đã commit, đã push (còn hộp "+" Kim cương cho điện thoại và `ParentAi.tsx`, ghi ở mục Tiến độ) |
| C7 | Bản đồ lâu đài theo phòng trên điện thoại, nhân vật mặc đồ, đồ sưu tầm | Xong 1/12 với ảnh phòng AI (chờ chủ dự án duyệt), đã review và sửa, đã commit, đã push, đã deploy |
| D1 | Môn của khoá (V82): môn gợi ý dạng bài, AI chỉ sinh dạng của môn | Xong 3/12, đã review và sửa |
| D2 | Khoá nhiều ngôn ngữ (V83, snapshot 11): AI dịch thêm ngôn ngữ vào chính khoá, màn bản dịch trong Studio | Xong 3/12, đã review và sửa |
| D3 | Học sinh chọn ngôn ngữ học (V84): chọn sau khi kích hoạt, đổi ở bản đồ khoá, phát và chấm theo ngôn ngữ, lần thi chốt ngôn ngữ | Xong 3/12, đã review và sửa. Thêm sau đó: dịch tên khoá, chương, bài học bằng AI (ai-service `texts/translate`; ban đầu là nút "AI dịch tên" riêng, 3/12 gộp vào job dịch khoá: chỉ ô còn trống, không ghi đè ô đã dịch tay), dịch thêm 6 dạng bài, cảnh báo rời trang và nút Dừng khi AI chạy, quy mô khoá AI theo từng chương (`moduleSizes`, ai-service `module_sizes`) (phần này chưa qua review riêng) |
| D4 | Lưu trữ, khôi phục và xoá hẳn khoá của trung tâm (V85, chỉ chủ trung tâm): khoá lưu trữ ẩn khỏi danh sách và form tạo lô mã, không sửa được, mã đã phát vẫn kích hoạt được; xoá hẳn chỉ cho khoá chưa từng xuất bản và chưa có lô mã | Xong 3/12 (api, web, e2e), chưa qua review riêng |
| S0 | Nhóm 9: chạy thử TurboWarp trong iframe sandbox (cổng chặn trước S1) | Xong 7/12, cổng ĐẠT (có điều kiện: bắt buộc `unsafe-eval`, xem "Kết quả S0" ở mục S0). Chưa sửa gì ở `api/` hay `web/`; chỉ thêm `tools/stage-build/patches/` |
| E1 | Nhóm 9: api cài app của em (Xưởng App) lên điện thoại: `app_publications` (V86), SELF và LINK, link công khai, media, giáo viên gỡ | Xong 7/12 (api, test), đã review và sửa, đã commit (chưa push) |
| E2 | Nhóm 9: giao diện cài app của em (hộp xuất bản, trang `/my-apps/<token>`, manifest, service worker) | Xong 7/12 (web, e2e `app-publish.spec.ts` xanh, ca offline chạy trên bản production), đã review và sửa, đã commit (chưa push). Lộ và sửa lỗi E1: cookie `moov_pm` có Path `/api/student/parent` nên xuất bản LINK đi đường `/api/student/parent/courses/...`. Chưa thử tay trên iPhone và Android thật |
| W1–W4 | Nhóm 9: thế giới riêng của trung tâm (chép từ 8 thế giới mẫu) | W1 xong 7/12 (V87: `center_worlds`, `center_world_assets`, `courses.custom_world_id`; `WorldScenes` + 50 ca mẫu; 8 mẫu JSON hai bên; `CenterWorlds`, `WorldCollectibles`; `CourseState.customWorld`; `GET /api/student/worlds/{id}`; snapshot schema 12). W2 xong 7/12 (`RoomCanvas` thuần + vỏ học sinh `RoomsPath`; `placeLessons(modules, slotsPerRoom[])`; `useCustomWorld`; thế giới riêng dùng bản đồ phòng ở mọi khổ; e2e `rooms.spec.ts`). W3 xong 7/12 (`/api/admin/worlds`: mẫu, tạo, nhân đôi, nháp có kiểm version, xuất bản, lưu trữ (409 `WORLD_IN_USE` tính cả bản xuất bản mới nhất của khoá); tải ảnh phòng và hình dán (`WorldArtProcessor`, Caddy `@world_upload` 5MB); PATCH khoá nhận `customWorldId`, `clearCustomWorld`; `WorldAdminIT`). W4 xong 7/12 (trình soạn `/admin/worlds`: kéo bài, rương, đồ vật, tự lưu nháp, xem trước, xuất bản; `shared/worldScene.ts` chạy chung 52 ca mẫu; "Thế giới của trung tâm" ở Studio; e2e `world-editor.spec.ts`, `world-scenes.spec.ts`). Còn lại: web đọc `/api/public/worlds` thay danh sách cứng; chưa có xoá ảnh đã tải |
| S1–S4 | Nhóm 9: Sân khấu Khối (`BLOCK_STAGE`, trình soạn TurboWarp tự host) | S1 xong 7/12 (api: V88 `stage_projects`, `stage_file_trash`, media kind `PROJECT`; `content.Sb3Inspector` + `Sb3InspectorTest`; `ActivityContent.Stage`, `scoreStage`, snapshot schema 13; `POST /api/admin/media/projects`; `/api/student/.../stage/{project,project.sb3,submit}`; `learning.ProjectAttempts`; giáo viên xem `/api/admin/stage-projects`; Caddy `@stage_upload`; `StageIT`). Review sửa cùng lát: trigger V88 dọn file khi dòng dự án bị xoá cascade; `FreeTextPolicy.hasContact` bắt `discord.gg/x`; `If-None-Match` của `/api/student/worlds/{id}` theo RFC 9110; `WorldDetail.maxRooms`; danh sách ảnh thế giới không cắt ở 500; `AppBuilderPlayer` chờ lần lưu đang bay trước khi xuất bản; link app chưa đăng nhập luôn là "không tìm thấy". Lệch plan: dùng `FileStorage.openPrivate` có sẵn (không thêm `readPrivate`); chưa thêm `BLOCK_STAGE` vào `CourseSubjects` (làm ở S3 cùng bản sao web). S2 xong 7/12 (player và vendor: `tools/stage-build` có patch, `files/`, `build.sh` dựng lại được và ghi `web/stage.lock.json`; `web/scripts/copy-stage.mjs` kiểm sha256 rồi giải nén vào `public/stage/<phiên bản>/` ở predev và prebuild; `/stage/:path*` có CSP cách ly riêng, CORS `*`, cache immutable; `features/activities/stage/{stageHost,Player,localDraft}`: iframe `sandbox allow-scripts`, nạp và tự lưu 60 giây, nháp IndexedDB, dưới 768 px chỉ chạy xem; `ActivityRunner` lưu nốt rồi `POST .../stage/submit`, không có hàng đợi ngoại tuyến; `ActivityPlayer` xem trước chỉ đề và tiêu chí; i18n `student.learn.stage`; e2e `stage.spec.ts` trên desktop và phone). Lỗi tìm được khi chạy ca thật: khung đo SVG của scratch-svg-renderer là iframe con nên không chạy trong sandbox (patch `moov-svg-sandbox.js`), mọi costume SVG báo lỗi. Lệch plan: loại bài chưa vào palette và `ContentForm` của Studio (S3 làm cùng trình soạn); `BLOCK_STAGE` trong `ActivityRunner` không có chuỗi ngày và rương chặng ở kết quả nộp (`StageSubmitResult` không mang `streak`, `chest`). S3 xong 7/12 (Studio: `features/activities/stage/{Editor,TeacherView,opcodes}`; `BLOCK_STAGE` trong `editor/model.ts` (parse, serialize, `stageProblem`), `ContentForm`, `blockIcons` + `StageIcon`; dự án mẫu tải lên `POST /api/admin/media/projects` và chọn trong danh sách media `PROJECT`; tiêu chí chọn từ danh sách opcode hay gặp (tên thân thiện dùng chung với player); danh sách bài làm chỉ đọc và tải `.sb3` ở cột Thuộc tính; `CourseSubjects` thêm `BLOCK_STAGE` vào CODING và GENERAL ở api và bản sao web; không dùng trong đề thi; e2e `stage-studio.spec.ts`). Chưa có: soạn dự án mẫu ngay trong Studio (giáo viên làm file ở trình soạn khối ngoài rồi tải lên). S4 xong 7/12 (hộp "Giấy phép và mã nguồn" `StageLicense` dưới sân khấu: toàn văn GPL-3.0 ở `public/legal/turbowarp-gpl-3.0.txt`, link gói nguồn của bản đang chạy (`source.url` ở lock → `NEXT_PUBLIC_STAGE_SOURCE_URL`) và commit TurboWarp đã ghim (`upstream` ở lock); `build.sh --write-lock` ghi thêm `upstream` và `source.sha256`; `copy-stage.mjs` với `STAGE_REQUIRED=1` lỗi nếu lock thiếu `source.url` https hay `source.sha256`; `sw.js` cache `/stage/`; lưu nháp trên máy và lưu lỗi mạng đã có từ S2, S4 thêm e2e cho ca mất mạng). Đo cache: mở lần hai chỉ 2/29 request `/stage/` ra mạng nhờ cache HTTP immutable; service worker KHÔNG thấy request con của iframe sandbox (origin mờ), chỉ thấy lần mở trang khung, nên mất mạng hẳn thì không mở được sân khấu, em chỉ giữ bản nháp. **Việc của chủ dự án trước khi deploy prod:** tải `dist/stage-<phiên bản>.tar.gz` và `-source.tar.gz` lên bucket công khai, điền `url`, `source.url` vào `web/stage.lock.json` (Dockerfile đặt `STAGE_REQUIRED=1` nên build lỗi nếu thiếu); chép `@stage_upload` của Caddyfile lên VM; bật gzip hay brotli cho `/stage/` |
| S0-Jr, J0–J3, A1–A4, L1–L2, G1–G3, H1–H2 | Nhóm 10 (8/12): Sân khấu Bé (ScratchJr gốc), Xưởng App mở rộng, xem code, trưng bày, gợi ý (mục 4.11) | S0-Jr xong 8/12, cổng ĐẠT TẠM (Chromium và WebKit trong iframe sandbox; chưa thử iPad và tablet Android thật; kiểm `tools/jr-build/spike/run-script-check.cjs`). A1, A2, A3, A4, L1, L2, J0, J1, G1, G2, G3 xong 8/12, J2, J3, H1 xong 9/12, H2 xong 10/12 (nhiều màn hình, thủ tục và thành phần mới, TinyDB, khung vẽ và nhân vật, xem code, bộ hình và api Sân khấu Bé, Sân khấu Bé trong app học sinh và Studio, api và web Phòng trưng bày, remix thành dự án tự do; xem `AGENTS.md`). Còn lại: không (chờ review, commit, e2e) |
| B29, U21 | Giao diện FR, JA, KO | Chưa làm |
| B30, U22 | Giao diện người lớn | Chưa làm |
| Lát cuối | Đóng project | Chưa làm |

---

## 1. Phạm vi và quyết định đã chốt (28/11)

Chủ dự án chốt:
1. **Go-live trước.** Lát 0 đưa GĐ2 lên prod và xử lý việc chặn pilot. Tính năng GĐ3 làm sau.
2. **Đấu trường chạy trực tiếp qua SSE.** Server giữ câu hỏi và đồng hồ, em trả lời bằng POST.
3. **GĐ3 gồm:**
   - Đấu trường, thách đấu bằng mã, mời bạn.
   - Lập trình khối lệnh Robot.
   - Xưởng App kiểu App Inventor.
   - Python/JS chạy trên trình duyệt, kèm AI Code Debugger.
   - Đề IELTS/TOEIC.
   - Offline.
   - Web push.
   - Giao diện FR/JA/KO.
   - Giao diện người lớn.
4. **Bỏ hẳn (chủ dự án chốt 30/11: không có):** Stripe và VietQR. **Không làm:** rương mua bằng năng lượng (tab "Rương" của V2-04).
5. **Mức offline:** câu trả lời chưa gửi nằm trong hàng đợi bền (IndexedDB), máy giữ bài đang mở và bài kế tiếp. Đăng xuất thì xoá hết. Ảnh và audio vẫn đi qua URL ký.

**Ngoài project:** các mục sau có trong spec nhưng không giai đoạn nào nhận, nên không làm:
- Spec §4: dạng bài riêng của các nhóm Business, Skills, Gym & Sports (kịch bản rẽ nhánh, AI đóng vai, bấm giờ tập luyện). Ba nhóm này đã là phân hệ của trang tìm khoá từ 23/12 (V160, plan GĐ1 mục "Web công khai") và dùng các dạng bài đang có.
- `reward_point_wallet`.
- Academic Auditor Copilot.

## 2. Cách làm

- **Mỗi lát giữ cách làm của GĐ2:**
  - Code và test xanh, gồm test "trung tâm A không đụng được B" và `QueryCounter` cho mọi danh sách mới.
  - Cập nhật bảng Tiến độ và bảng module trong `AGENTS.md`.
  - Đổi DTO thì chạy `npm run gen:api`.
  - `/code-review`, rồi commit thẳng `main`.
  - Hỏi trước khi push.
- **Khác GĐ2:** làm theo NHÓM TÍNH NĂNG, api xong thì làm UI ngay sau, không làm hết api rồi mới tới UI. Hai lý do:
  - Prod đã chạy, nên xong nhóm nào là deploy được nhóm đó.
  - Bộ chạy khối lệnh có hai bản (Java và TS) phải khớp nhau.
- **Deploy sau mỗi nhóm, hỏi trước:**
  - Làm tay: build trên máy, `docker save` qua ssh.
  - Trước khi deploy: `pg_dump -Fc` và tag image `rollback-<ngày>`.
  - Tránh khung giờ học buổi tối và lịch thi (`AGENTS.md`).
  - CI GitHub Actions đã hết quota, nên mọi kiểm tra chạy trên máy.
- **Figma trước cho màn chưa có frame** (quy trình "Figma trước" ở plan GĐ1): dựng mockup HTML, đẩy bằng `html_to_figma`, chủ dự án duyệt rồi mới code. Mockup của nhóm sau dựng trong lúc nhóm trước đang code. Các màn cần làm:
  - Moov admin quản lý bộ câu Đấu trường.
  - Chấm Writing IELTS.
  - Màn học và màn soạn Python/JS.
  - Studio soạn Xưởng App.
  - Hỏi bật thông báo đẩy.
  - Toàn bộ giao diện người lớn.
- **UI:** load `ui-ux-pro-max` và `design-taste-frontend`, áp luật chung và chạy cổng kiểm tra của skill.
  - Chụp 1440 và 390 để so với frame (`docs/design/tools/build.py`, `shot.mjs`).
  - Chạy lint, typecheck, build và toàn bộ e2e.

## 3. Lát 0 — Go-live GĐ2 và việc chặn pilot

**G0a. Đưa `main` lên prod (dev, chủ dự án duyệt giờ deploy)**
- Chuẩn bị:
  - Đọc `flyway_schema_history` trên prod để biết migration sẽ chạy.
  - So `infra/.env.example` với `.env` của VM để tìm biến mới (PayPal, `MOOVAPP_AI_*`).
  - Chạy backup và tag rollback.
- Deploy `api`, `web`, `caddy`: chép compose và Caddyfile trước, đặt `IMAGE_TAG=<sha>`.
- Thử nhanh trên prod:
  - Đăng nhập bằng OTP email.
  - Kích hoạt mã.
  - Làm bài, nhận thưởng nhiệm vụ.
  - Đơn VNPAY sandbox.
  - Gợi ý AI.
  - Chế độ phụ huynh.
  - Ví doanh thu AI.
  - Moov admin.

**G0b. Bật tắt từng tính năng AI (dev).** Việc này plan GĐ2 B18 ghi "chưa làm". Hiện một công tắc `ai.enabled` bật mọi tính năng, mà ai-service chưa có chấm phát âm, nên bật AI là bài luyện nói trả `AI_FAILED`.
- Setting mới, seed bằng migration và có quy tắc ở `SettingValidator`:
  - `ai.hint_enabled`
  - `ai.pronunciation_enabled`
  - `ai.code_debug_enabled`
- `GET /api/student/ai/status` trả cờ theo từng tính năng.
- `AiPipeline` bước 1 xét cờ của đúng tính năng đang gọi.
- Nhiệm vụ luyện nói chỉ hiện khi `ai.pronunciation_enabled` bật.
- Màn Cài đặt của Moov admin có ba công tắc.

**G0c. Vận hành**
- (dev) Bật cron backup hằng ngày (script đã có, `infra/README.md`).
- (dev) Chép bản backup ra ngoài VM, vào bucket GCS riêng, giữ 30 ngày.
- (dev) Tập khôi phục một lần vào DB nháp, ghi kết quả vào mục Tiến độ.
- (chủ dự án) Cất `MOOV_PII_KEY` và `MOOV_JWT_SECRET` ngoài VM. Mất `MOOV_PII_KEY` là mất email của học sinh.
- (dev) Giám sát:
  - Uptime check `https://app.moovpark.com/api/health` và một trang trung tâm, có email cảnh báo.
  - Cảnh báo khi đĩa đầy quá 85%.
  - Nhịp báo của cron backup: cảnh báo khi backup không chạy.
  - Kiểm `restart: unless-stopped` và xoay vòng log.
- Cỡ VM: plan tải giả định e2-medium 4GB, nhưng prod là e2-small 2GB.
  - (dev) Chạy k6 trên một VM giống prod, theo mục tiêu ở plan GĐ1 mục 4.12.
  - (dev) Đo thêm Excel của lô 10.000 mã.
  - (chủ dự án) Chọn cỡ VM theo kết quả đo.

**G0d. Thanh toán và email thật**
- (dev) Chạy trọn luồng VNPAY sandbox thật: IPN, danh sách IP, chữ ký querydr.
- (kinh doanh) Cấp merchant thật.
- (dev) Chuyển cấu hình sang merchant thật và chặn sandbox ở prod.
- PayPal live: chỉ làm nếu có trung tâm ngoài VN.
- (kinh doanh, dev) Đặt SPF, DKIM, DMARC cho tên miền gửi thư.
- Gửi OTP, lời mời giáo viên và mã kích hoạt thật tới Gmail, Outlook, Yahoo. Ghi lại thư nào rơi vào Spam.

**G0e. Thử trên máy thật.** Theo checklist ở plan GĐ1 mục 7.2, ghi kết quả vào mục Tiến độ:
- iPhone, cả Safari và app đã cài:
  - Audio khi máy để chế độ im lặng.
  - Thu âm mp4.
- Android tầm trung: kéo thả.
- Quét QR từ thẻ in.

**G0f. Dọn**
- (dev) Sửa các nhãn "Sắp ra mắt" đã cũ ở trang công khai: PayPal, AI sinh bài, AI Credit, rương chặng.
- (dev) Sửa tài liệu cũ:
  - `AGENTS.md`: dòng "chuyển bài sang module khác chưa làm" (việc này đã làm).
  - `infra/README.md`: còn ghi e2-medium và Vercel CNAME.
  - Plan GĐ1 dòng 98.
- (dev) Thêm purger cho `study_days`.
- (dev) `WeeklyXpPurger` giữ advisory lock.
- (chủ dự án) Gỡ site tạm trên Vercel.

**Bên ngoài, chạy song song:**
- Luật sư: Điều khoản và Chính sách bản 2. Bản 2 thêm xử lý giọng nói của trẻ, phụ huynh trả tiền, Đấu trường, thông báo đẩy.
- Đội nội dung: nhập 2 khoá vào kho Moov.
- Pilot 5 trung tâm và UAT.
- ai-service: endpoint chấm phát âm (mục 7).

## 4. Tính năng GĐ3

### 4.1. Nhóm 1 — Đấu trường, thách đấu, mời bạn (V2-10..V2-13, V2-18)

**B22. Nền SSE và lõi Đấu trường (module mới `arena`)**

*Nền SSE (`shared.realtime.SseHub`)*
- Dùng `SseEmitter` của Spring MVC. Không thêm WebSocket hay broker.
- Gửi theo TRẠNG THÁI, không theo sự kiện: mỗi lần đổi gửi ảnh chụp trạng thái trận. Kết nối lại thì nhận ngay ảnh chụp mới nhất.
- Nhịp giữ kết nối 15 giây.
- Trần `arena.max_live_players` cho mỗi instance.
- Caddyfile: đường SSE không qua `encode`, đặt `flush_interval -1`. e2e đi qua Caddy kiểm cả hai.

*Trận đấu*
- Trạng thái trận nằm trong RAM của MỘT instance api. Ghi vào `AGENTS.md`: chỉ chạy một instance.
- Lúc api khởi động, trận còn dở được đánh dấu `ABANDONED`, không cộng hay trừ điểm hạng.
- Deploy làm rớt trận đang đấu, nên deploy ngoài giờ cao điểm.

*Bảng:* `arena_seasons`, `arena_topics`, `arena_questions`, `arena_matches`, `arena_match_players`, `arena_ratings` (theo học sinh, trung tâm, mùa).

*Câu hỏi*
- Mọi câu là trắc nghiệm 4 lựa chọn.
- "Toán nhanh" do server sinh theo cấp độ, không cần soạn.
- Các bộ câu khác (ví dụ "Từ vựng Movers") do Moov soạn.
- Đáp án đúng chỉ gửi đi SAU khi câu hết giờ.
- Câu trả lời sau hạn bị từ chối. Hạn tính theo đồng hồ của server.

*Ghép trận*
- Ghép em cùng trung tâm, cùng dải điểm hạng. Sau `arena.widen_after_seconds` thì nới dải.
- 1v1.
- Nhóm 4: bắt đầu khi đủ 4 em, hoặc khi hết giờ chờ mà đã có từ 2 em.
- Không có đối thủ máy.

*Endpoint (dưới `/api/student`)*
- `POST /arena/queue`, `DELETE /arena/queue`: vào và rời hàng chờ.
- `GET /arena/matches/{id}/events`: luồng SSE.
- `POST /arena/matches/{id}/answers {questionNo, optionId}`: trả lời.
- `GET /arena`: sảnh (mùa, hạng, trận gần đây, chủ đề).
- `GET /arena/board`: bảng tuần của trung tâm.

*Luật*
- Mặc định 10 câu, mỗi câu 10 giây.
- Hai em trả lời cùng lúc. Em đúng và nhanh hơn thì "bắn"; UI vẽ thành lượt.
- Đúng 3 câu liền thì có combo.
- Thắng, thua, hoà cộng hay trừ điểm hạng.
- Bậc: Đồng, Bạc, Vàng, Kim cương, mỗi bậc chia I đến III.
- Thưởng năng lượng qua API công khai mới của `learning` (`EnergyGrants`, gọi `EnergyLedger.apply`), khoá sổ `arena:<trận>:<em>`, trần mỗi ngày `arena.energy_daily_cap`.
- Mọi con số là setting.

*Cổng vào*
- `CurrentStudent` và `StudentDevices.requireActive`.
- `StudyGate`: giờ ngừng học, giới hạn phút.
- Em phải có biệt danh. Bạn chơi chỉ thấy biệt danh, cấp, bậc, không thấy tên thật.
- Em có `leaderboard_hidden` thì không hiện trên bảng.
- Hạn mức xếp hàng và trả lời qua `RateLimiter`.

*Test*
- Trận chạy bằng nhiều thread thật.
- Trả lời trễ, trả lời hai lần.
- Đáp án không lộ trước khi câu hết giờ: gài chuỗi "secret".
- Trung tâm A không ghép với trung tâm B.
- Thưởng năng lượng đúng một lần.

**B23. Thách đấu bằng mã và mời bạn**

*Thách đấu (`arena_challenges`)*
- Mã 6 ký tự, sống 10 phút. Chỉ bạn cùng trung tâm vào được.
- Cả hai bấm sẵn sàng thì tạo trận qua lõi B22.
- Chia sẻ: Sao chép, Gửi link (Web Share API), Gửi qua Zalo. Nút Zalo chỉ là link chia sẻ, không gọi API Zalo.

*Mời bạn (`referrals`)*
- Link `<slug>.app.moovpark.com/moi/<mã>` ghi mã mời vào cookie.
- Sau khi bạn kích hoạt mã đầu tiên ở trung tâm đó, app gọi `POST /api/student/referrals {code}`.
- Khi bạn học xong bài học đầu tiên, cả hai nhận `referral.energy` (100). Khoá sổ `referral:<id>`, cộng qua `EnergyGrants`.
- Không tự mời mình được. Trần `referral.max_per_month`.
- Danh sách "Bạn đã mời" chỉ hiện biệt danh và trạng thái.

**U13, U14. Giao diện**
- Màn theo frame:
  - V2-10: sảnh.
  - V2-11: ghép trận.
  - V2-12: trong trận (canvas bắn pháo, đồng hồ, combo).
  - V2-13: kết quả và bảng tuần.
  - V2-18: thách đấu và mời bạn.
- Thêm mục "Đấu trường" ở thanh điều hướng.
- Thêm huy hiệu "Chiến Thần Đấu Trường".
- Gỡ nhãn "Sắp ra mắt" của Đấu trường ở trang công khai.
- e2e:
  - Hai browser context đấu với nhau.
  - Mất kết nối SSE rồi nối lại.

**A10. Moov admin.** Quản lý mùa, chủ đề, bộ câu: thêm, sửa, ẩn, nhập CSV. Chưa có frame: làm Figma trước.

### 4.2. Nhóm 2 — Lập trình khối lệnh Robot (V2-14, V2-15, V2-15b, V6-07)

**B24. Loại bài `CODE_GRID`.** Làm đủ các bước "thêm loại mới" trong `AGENTS.md`, gồm migration `ck_activities_type` và snapshot `schema: 7`.

*Nội dung bài*
- Lưới tối đa 10×8.
- Loại ô: cỏ, kim loại, vũng nước, thùng, cây, xu, xuất phát (kèm hướng), đích.
- Danh sách khối được dùng, `maxBlocks` và mốc 3 sao.
- `sampleSolution` không bao giờ gửi cho học sinh. `ActivityCodec` chạy lời giải mẫu lúc lưu; lời giải không về đích thì trả 400.

*Bài làm của em*
- Là một cây lệnh JSON, không phải mã chạy được. Lệnh có: đi tới, quay trái, quay phải, nhảy qua, lặp lại N lần, nếu có vật cản, đợi, nhặt.
- Server chấm bằng `GridRunner` (Java): chạy tất định, trần 1.000 bước, không tin kết quả của client.
- Bộ chạy TS (`gridRunner.ts`) chỉ để vẽ hoạt hình.
- Hai bộ chạy dùng chung các ca mẫu JSON trong `api/src/test/resources/grid-cases/`, chạy ở cả JUnit và `node --test`.

*Kết quả*
- Về đích và nhặt đủ xu thì đủ điểm.
- Sao chỉ để hiển thị:
  - 3 sao: không vượt mốc số khối.
  - 2 sao: về đích và nhặt đủ xu.
  - 1 sao: chỉ về đích.
- Lỗi trả `{step, blockId, x, y, reason}`. `reason` là một trong `HIT_CRATE`, `HIT_TREE`, `WATER`, `OUT_OF_GRID`, `GOAL_NOT_REACHED`, `STEP_LIMIT`.
- Gợi ý khi lỗi viết sẵn theo `reason` (i18n), không dùng AI.

*Kỷ lục*
- Frame ghi "Kỷ lục lớp 5A", nhưng app không có khái niệm lớp, nên kỷ lục tính theo trung tâm.
- Bảng `activity_records` (module `learning`): trung tâm, bài tập, số khối ít nhất.
- Cập nhật bằng `UPDATE ... WHERE best > :new` trong transaction nộp bài.

**U15. Giao diện học sinh**
- Player dùng Blockly (Apache-2.0), nạp bằng `next/dynamic`.
- Định nghĩa khối đặt ở `features/activities/blocks/`, dùng chung với Xưởng App.
- Nút Chạy, Từng bước, Làm lại. Khối gây lỗi tô đỏ.
- Khối to, vùng chạm tối thiểu 44px.
- Trên điện thoại: lưới ở trên, khối ở dưới.
- CSP: Blockly chỉ cần `style-src 'unsafe-inline'` (đã có), không cần `unsafe-eval`. e2e kiểm console không có lỗi CSP.

**A11. Studio soạn màn chơi (V6-07)**
- Đặt ô lên lưới.
- Chọn khối được dùng, đặt số khối tối đa và mốc 3 sao.
- Soạn lời giải mẫu bằng chính Blockly; nút "Chạy thử" chạy lời giải đó.
- Đội nội dung soạn khoá kho "Lập trình Scratch cơ bản" (18 màn).

### 4.3. Nhóm 3 — Đề IELTS/TOEIC (V1-15)

**B25. Api**

*Loại bài `PASSAGE`*
- Một bài đọc hay bài nghe (khối chữ, ảnh, audio) kèm tối đa 15 câu con.
- Câu con có ba dạng:
  - Trắc nghiệm một hoặc nhiều đáp án.
  - True/False/Not Given: trắc nghiệm 3 lựa chọn.
  - Điền từ.
- Chấm từng câu con.
- Cần loại này vì một bài trắc nghiệm chỉ có một câu, mà TOEIC có 200 câu trong khi mỗi bài học tối đa 50 bài tập.

*Giờ theo phần (`lessons.section_minutes`, tuỳ chọn)*
- Đề làm lần lượt từng phần. Mỗi phần có `deadline` riêng theo đồng hồ DB.
- Hết giờ phần nào thì phần đó khoá, không quay lại được, như đề thật.
- Đề không đặt giờ theo phần thì chạy như hiện nay.

*Thang điểm (`lessons.score_scale`)*
- Ba kiểu: `IELTS_BAND`, `TOEIC_SCALED`, `NONE`.
- Kèm bảng quy đổi điểm thô sang điểm thang cho từng phần. Đội nội dung cung cấp bảng.
- IELTS overall là trung bình các kỹ năng, làm tròn tới 0,5.

*Chấm bài viết*
- Giáo viên chấm bài WRITING: nhập điểm và nhận xét.
- Endpoint đặt dưới `/api/admin/reports/...`, cần vai trò TEACHER, có ghi nhật ký.
- Kết quả IELTS hiện "chờ chấm Writing" tới khi có điểm.
- Phần Speaking chỉ có điểm phát âm, không quy ra band.

*Hiệu năng*
- Nợ cũ: nộp đề gọi `onAttempt` một lần cho mỗi bài trong lúc khoá dòng lần thi.
- Gộp các lần gọi theo đề, vì đề 200 câu sẽ chậm.

**U16. Giao diện học sinh**
- Sảnh thi liệt kê mọi đề của trung tâm, tab Cambridge và IELTS·TOEIC. Đây là việc còn mở từ GĐ1.
- Phòng thi chia theo phần, có đồng hồ cho từng phần.
- Kết quả hiện band hay điểm thang, kèm biểu đồ kỹ năng.

**A12. Studio và báo cáo**
- Màn soạn đề: giờ cho từng phần, bảng thang điểm.
- Trình soạn bài `PASSAGE`.
- Màn chấm Writing ở báo cáo học sinh. Chưa có frame: làm Figma trước.
- Đội nội dung tự viết đề thi thử. Không chép đề có bản quyền của Cambridge hay ETS.

### 4.4. Nhóm 4 — Offline và web push

**U17. Offline (V3-16)**

*Hàng đợi bền*
- IndexedDB `pending-attempts`, khoá theo `clientAttemptId`, gắn với id học sinh và trung tâm.
- Gửi lại khi có mạng và lúc mở app, vẫn với cùng `clientAttemptId`. Api đã trả `replay` cho lần gửi lặp.

*Bài giữ trên máy*
- Phần chữ của bài học đang mở và bài kế tiếp trong khoá.
- Đề thi, luyện nói và Đấu trường vẫn cần mạng.

*Xoá dữ liệu trên máy*
- Khi đăng xuất.
- Khi mở app bằng tài khoản học sinh khác.

*Giao diện và test*
- Banner mất mạng ghi rõ "đã lưu, sẽ gửi khi có mạng".
- e2e: `context.setOffline`, tải lại trang, câu trả lời không mất.

**B26, U18. Web push**

*Api (module `notification`)*
- `push_subscriptions` theo học sinh, trung tâm, `device_uid`. Endpoint và khoá được mã hoá bằng `PiiCipher`.
- `push_outbox` có worker, theo mẫu `email_outbox`. Không gọi mạng trong transaction.
- VAPID tự viết bằng JDK: JWT ES256 và mã hoá aes128gcm theo RFC 8291, kiểm bằng test vector của RFC.
- Khoá ở biến `MOOVAPP_VAPID_*`, có kiểm ở `ProductionConfigGuard`.
- Endpoint trả 404 hay 410 thì xoá đăng ký đó.

*Nguồn thông báo đẩy*
- Ba loại thông báo trong app hiện có.
- Lời mời thách đấu.
- Nhắc khoá sắp hết hạn (spec §5).

*Nội dung*
- Tiêu đề là tên app. Thân là một câu ngắn theo `kind`, viết theo ngôn ngữ của em.
- Không có tên giáo viên.

*Web*
- `sw.js` thêm handler `push` và `notificationclick`.
- Nút "Bật thông báo" ở hồ sơ và ở chế độ phụ huynh. Không bao giờ tự bật hộp xin quyền.
- iOS chỉ nhận thông báo đẩy ở app đã cài, từ iOS 16.4.

### 4.5. Nhóm 5 — Python/JS và AI Code Debugger (spec §4, chưa có frame)

**B27. Api**

*Loại bài `CODE_TEXT`*
- Gồm: ngôn ngữ (`PYTHON` hoặc `JAVASCRIPT`), đề, mã khởi đầu, giới hạn thời gian.
- Có bộ test, mỗi test có đầu vào, đầu ra mong đợi và cờ ẩn.
- Học sinh nhận mọi đầu vào, nhưng chỉ nhận đầu ra của test không ẩn.

*Chấm*
- Mã chạy trên trình duyệt. Em gửi `{code, outputs[]}`.
- Server so `outputs` (đã chuẩn hoá) với đầu ra mong đợi mà server giữ.
- Muốn gian lận thì phải tự tính đúng đầu ra, tức là đã giải được bài.
- Mã lưu tối đa 20KB. Server không chạy mã của học sinh.

*AI Code Debugger*
- Là một `Job` mới của `AiPipeline`:
  - Trừ AI Credit theo `ai.cost_code_debug`.
  - Cần phụ huynh cho phép.
  - Có cờ `ai.code_debug_enabled`.
- `POST /api/student/courses/{c}/activities/{a}/debug {requestId, code, error}`.
- Chỉ giải thích lỗi và chỉ ra dòng lỗi, không đưa lời giải.
- Nếu bài có lời giải mẫu ẩn: chặn câu trả lời của AI trùng với lời giải đó.
- Cần endpoint mới của ai-service (mục 7).

**U19. Bộ chạy mã**

*Trang `/runner`*
- Có header riêng `Content-Security-Policy: sandbox allow-scripts; script-src 'self' 'wasm-unsafe-eval'`.
- Thêm `unsafe-eval` chỉ khi Pyodide cần.
- App nhúng trang bằng `<iframe sandbox="allow-scripts">`, nên iframe có origin mờ:
  - Không đọc được cookie.
  - Không gọi được api của Moov.
  - Chỉ nói chuyện với app qua `postMessage`.

*Chạy mã*
- Python chạy bằng Pyodide, JS chạy bằng QuickJS-wasm.
- Cả hai đặt trên máy chủ của Moov dưới `/runner/`. Chỉ tải khi mở bài, rồi service worker cache lại.
- Mã chạy trong Worker. Quá giờ thì `terminate`.

*Player*
- Ô soạn mã có tô màu.
- Kết quả từng test.
- Nút "Nhờ AI tìm lỗi".

**A13. Studio**
- Trình soạn `CODE_TEXT`, có nút chạy lời giải mẫu trên trình duyệt để kiểm bộ test trước khi lưu.
- Màn học và màn soạn: làm Figma trước.

### 4.6. Nhóm 6 — Xưởng App kiểu App Inventor (V2-16, V2-17)

**B28. Api (module mới `workshop`)**

*Loại bài `APP_BUILDER`*
- Dự án mẫu: màn hình, thành phần, khối khởi đầu.
- Rubric: thành phần bắt buộc, sự kiện bắt buộc, số khối tối thiểu.
- Ảnh và âm thanh chỉ lấy từ media của bài. Em không tải file lên.

*Dự án của em (`app_projects`)*
- Khoá theo học sinh, trung tâm, bài tập. Lưu `design`, `blocks`, `version`.
- Tự lưu. Mỗi lần ghi kiểm `version`; lệch thì 409.
- `AppProjectCodec` kiểm chặt: tối đa 200KB, 100 thành phần, 500 khối.

*Nộp bài:* server chấm rubric trên JSON của dự án, tất định.

*Giáo viên:* xem dự án ở báo cáo học sinh, chỉ đọc.

*Chạy thử trên điện thoại*
- `POST .../preview-codes` cấp mã `MV-XXXX`, sống 10 phút.
- Máy thứ hai phải đăng nhập CÙNG tài khoản rồi nhập mã.
- Máy đó nhận bản mới qua SSE (dùng lại `SseHub`).
- Chỉ qua `CurrentStudent`, không giành chỗ "máy đang học".

**U20. Giao diện**

*Thiết kế (V2-16):* bảng thành phần, cây thành phần, bảng thuộc tính, xem trước Screen1.

*Khối (V2-17):* Blockly, có các nhóm Điều khiển, Logic, Toán, Văn bản, Danh sách, Biến, và khối riêng của từng thành phần.

*Bộ chạy TS*
- Thành phần:
  - Nút, Nhãn, Ảnh, Ô nhập.
  - Xếp ngang, Xếp dọc.
  - Âm thanh, Hẹn giờ.
  - Cảm biến lắc (DeviceMotion; iOS phải xin quyền).
- Chạy cây lệnh với trần số bước cho mỗi sự kiện.
- Không có khối gọi mạng, không dùng `eval`.

*Kiểm khối:* báo số lỗi và số cảnh báo, ví dụ "0 lỗi · 1 cảnh báo".

**A14. Studio.** Soạn dự án mẫu và rubric. Chưa có frame: làm Figma trước.

### 4.7. Nhóm 6b — Chỉnh theo yêu cầu chủ dự án 30/11 (C1 đến C7)

Chủ dự án xem app thật và Figma v3 rồi yêu cầu (30/11). Nhóm này làm TRƯỚC B29: C1 → C7, rồi B29/U21, B30/U22, Lát cuối. Mỗi lát theo cách làm ở mục 2 (api rồi UI, review, commit, hỏi trước khi deploy). Màn chưa có frame: mockup HTML ở `docs/design/v3/14-dieu-chinh-30-11.html`, đẩy lên Figma, chờ duyệt rồi mới code UI. Migration nối tiếp từ V74 (B29 lấy số sau).

**Quyết định của chủ dự án (30/11):**
- Mẫu khoá là KHUNG TRỐNG (chương, bài học, mục tiêu, gợi ý loại bài tập); trung tâm tự điền hoặc nhờ AI điền. Ẩn Kho Moov; khoá kho đã thêm vẫn học được tới hết hạn mã.
- Ảnh ngoài lấy từ Pixabay, tải về kho media của trung tâm. Ảnh của kho ảnh chung Moov cũng CHÉP vào kho của trung tâm khi dùng (luật "media thuộc trung tâm" giữ nguyên).
- Giá: Việt Nam 25.000đ = 1 credit (VNPAY), nước khác 1 USD = 1 credit (PayPal). Mã vẫn 1 credit cho mọi thời hạn 1, 3, 6, 9, 12 tháng.
- Tiền phụ huynh nạp Kim cương (AI Credit): Moov giữ 100%, BỎ phần chia 20% cho trung tâm, cùng ví doanh thu AI, đổi doanh thu sang credit và rút tiền.
- Thương hiệu: màu phụ, màu nền, kiểu bo góc, font, ảnh bìa, lời chào, linh vật, công tắc ẩn "Chạy trên Moov App".
- Tên miền riêng là địa chỉ chính (email, QR mới, link chia sẻ); `<slug>.app.moovpark.com` vẫn chạy cho thẻ đã in và app đã cài.
- XP: cấp mở khoá đồ, danh hiệu theo cấp, avatar có Lv và vòng tiến độ, chúc mừng khi lên cấp. "AI Credit" đổi tên thành "Kim cương" ở mọi chữ người dùng thấy.
- Khớp Figma trọn: màn game nền navy, thanh HUD ô icon 3D (V2-01), Luyện nói và Luyện viết có màn riêng; thanh trên chỉ có logo trung tâm (bỏ chevron chọn trung tâm của V1-01, chọn trung tâm chỉ còn ở menu Em).
- Bản đồ điện thoại: cảnh lâu đài theo phòng; làm bộ máy và trọn Lâu Đài Cổ Tích bằng ảnh AI trước, 7 thế giới còn lại giữ bản đồ cũ có thêm trang trí và nhân vật.
- Làm thêm: danh sách "Bắt đầu" cho trung tâm mới, bé xin kim cương qua QR hay Zalo, đồ sưu tầm giấu trong phòng, AI điền bài theo mẫu.

**Lỗi tìm thấy lúc lập plan, sửa trong nhóm này:** màu thương hiệu không có tác dụng ở app học sinh (`.kid-scope` đè `--accent*`); theme mua ở cửa hàng không đổi gì; form đăng ký không gửi quốc gia nên mọi trung tâm đăng ký qua web là VN; ngôn ngữ app học sinh theo trình duyệt chứ không theo trung tâm; giá seed là placeholder (1.000đ, 0,05 USD mỗi credit) lệch trang giá; khung avatar không hiện ở thanh trên; màn xong bài hiện "+XP" bằng icon năng lượng.

**C1. Đăng ký theo quốc gia, giá credit, thời hạn mã**

*Api*
- Đăng ký (`center/internal/CenterController.java`):
  - Bỏ `slug` và `locale` khỏi body.
  - `billingCountry` bắt buộc, kiểm bằng `shared.IsoCountries` (tên cũ: `BillingCountries`).
  - Không còn 409 `SLUG_TAKEN`.
  - Phản hồi vẫn là `{slug, adminUrl}`. Email đã có tài khoản vẫn trả như đăng ký thành công.
- `CenterSlugs` (mới, `center.internal`): sinh slug từ tên trung tâm, cách làm như `suggestSlug` ở `web/src/shared/slug.ts`.
  - Bỏ dấu, đ thành d, ký tự lạ thành "-".
  - Bỏ tiền tố "trung-tam-" nếu phần còn lại đủ 3 ký tự (mặc định, cho địa chỉ ngắn).
  - Dài 3 đến 30 ký tự (chừa chỗ cho hậu tố), không trùng từ cấm của `SlugPolicy`.
  - Trùng thì thử `-2` tới `-9`, rồi hậu tố ngẫu nhiên 4 ký tự. `CenterRegistrationService` thử lại khi gặp `ux_centers_slug`.
  - Tên không có chữ Latin thì dùng `center-<4 ký tự>`.
  - Bốn chỗ regex slug không đổi.
- `CenterLanguages.forCountry` (mới):
  - VN → vi; FR, BE, CH, LU, MC → fr; JP → ja; KR → ko; nước khác → en.
  - Chỉ trả ngôn ngữ có trong CHECK `centers.locale`. Hiện CHECK chỉ có vi và en, nên fr, ja, ko tạm về en cho tới B29.
  - Kết quả đặt cho `centers.locale` và `staff_users.locale` của chủ trung tâm (`StaffOnboardingService`).
- `PUT /api/admin/branding` nhận thêm `locale` (OWNER). Api đã đổi được `billingCountry` (`BrandingService`, chặn khi còn đơn chờ), nhưng web chưa gửi trường này.
- V74:
  - `topup.vnd_per_credit` = 25000, `topup.usd_cents_per_credit` = 100.
  - `code.credit_cost` thêm khoá "1" và "9" (1 credit) cho cả OWN và LIBRARY.
  - `ck_code_batches_duration` thành IN (1, 3, 6, 9, 12).
- Thời hạn mã, sửa cùng lúc mọi chỗ:
  - `CodeBatchService`: tập thời hạn và `creditPerCode`.
  - `CodeAdminController`: `@Min(1)`.
  - `SettingValidator`: đòi đủ 5 khoá.

*Web*
- `features/auth/ui/RegisterCenterForm.tsx`:
  - Bỏ ô địa chỉ app và ô chọn ngôn ngữ.
  - Thêm chọn quốc gia: tên nước theo `Intl.DisplayNames`, có ô tìm, đoán sẵn theo múi giờ trình duyệt.
  - Ghi rõ: ở Việt Nam thanh toán VNPAY bằng VND, nước khác thanh toán PayPal bằng USD.
- `i18n/request.ts`:
  - Host trung tâm: cookie em tự chọn → ngôn ngữ trung tâm (`getPublicCenter`) → vi.
  - Host Moov giữ như cũ: cookie → Accept-Language → vi.
- `BrandingScreen.tsx`: thêm chọn ngôn ngữ app và nước thanh toán.
- Thời hạn mã:
  - `codes/IssueWizard.tsx`.
  - `moov-admin/ui/SettingsScreen.tsx`.
  - Chữ `site.edu`: thời hạn 1 đến 12 tháng; "25.000đ ở Việt Nam, 1 USD ở nước khác".
- e2e `helpers.ts` (`registerCenter`) đang gõ slug vào ô "Địa chỉ app". Đổi sang đọc `slug` từ phản hồi đăng ký (`waitForResponse`).

*Bỏ chia doanh thu Kim cương (chủ dự án chốt 30/11: Moov giữ 100%)*
- Api:
  - Đơn nạp Kim cương mới ghi `center_share_percent = 0` (`AiOrderService`, không đọc setting nữa).
  - `TopupService.confirmAi` bỏ bước `AiRevenue.share`; vẫn cộng ví của em và đóng link trả tiền. Áp cho mọi đơn trả sau khi deploy, kể cả đơn tạo trước đó.
  - Bỏ setting `ai.center_share_percent` (migration xoá dòng setting, `SettingValidator`).
  - Bỏ endpoint ví doanh thu của trung tâm (`AiRevenueCenterController`: xem, đổi sang credit, xin rút tiền).
  - Bỏ endpoint chi trả của Moov admin (`AiRevenueMoovController`: tổng theo tháng, hàng chờ rút, đánh dấu đã trả hay từ chối).
  - Bỏ `AiRevenue` khỏi API công khai của `aicredit`, và `CreditLedger.creditAiRevenue` khi không còn chỗ gọi.
  - Loại dòng sổ credit `AI_REVENUE` vẫn hợp lệ cho dòng cũ.
- Dữ liệu:
  - KHÔNG xoá `center_ai_revenue`, `center_ai_revenue_ledger`, `ai_payout_requests`: sổ chỉ ghi thêm, giữ lịch sử.
  - Trước khi deploy, đọc trên prod số dư doanh thu và các yêu cầu rút đang chờ. Prod đang tắt AI nên dự kiến là 0. Nếu có số dư hay yêu cầu chờ thì hỏi chủ dự án cách xử lý (trả nốt hay đổi sang credit) trước khi gỡ endpoint.
- Web:
  - Bỏ `wallet/AiRevenueCard.tsx` và `wallet/aiRevenue.ts` khỏi `WalletScreen`.
  - Bỏ màn Moov admin `/moov-admin/ai-revenue` (`AiRevenueScreen`, mục menu trong `MoovAdminGate`) và ô tỉ lệ chia ở `SettingsScreen`.
  - Chữ: bỏ `price3c` "Trung tâm nhận 20% doanh thu AI của học sinh mình" ở trang giá (vi, en) và các chuỗi doanh thu AI không còn dùng. Giữ nhãn dòng sổ "Đổi từ doanh thu AI" cho dòng cũ.
- e2e: bỏ `ai-revenue.spec.ts`, `moov-ai-revenue.spec.ts` và `grantAiRevenue` (`devDb.ts`); `parent.spec.ts` không còn kiểm phần chia.
- Test api: sửa `AiTopupIT` (không còn phần chia, ví em vẫn cộng đúng một lần), bỏ `AiRevenueIT`, sửa `TestDb`; chạy `ModularityTests`, `SettingValidatorTest`.
- `AGENTS.md`: module `aicredit` bỏ "doanh thu AI 20%"; viết lại mục "Ví AI Credit và doanh thu AI"; mục Moov admin bỏ màn Doanh thu AI.

*Kiểm tra*
- `CenterRegistrationIT`: slug tự sinh, slug trùng, từ cấm, tên không có chữ Latin, ngôn ngữ theo nước, thiếu nước.
- `CodeEngineIT`: lô 1 và 9 tháng, giá.
- `TopupIT`: giá mới, cả VND và USD.
- `SettingValidatorTest`.
- e2e `auth`, `code-engine`, `public-site`.

*Ghi chú*
- Prod chưa có đơn VNPAY thật, nên không có số dư nào mua theo giá cũ.
- `min_topup.credits` = 0 giữ nguyên (mục 8, điểm 15).

**C2. Mẫu khoá thay Kho Moov, AI điền theo mẫu, danh sách "Bắt đầu"**

*Api (module `content`)*
- Chuyển `ai/internal/CourseOutlines` sang API công khai của `content`. `ai` dùng lại từ đó; `ai` đã phụ thuộc `content`.
- Bảng `course_templates`:
  - Cột: tiêu đề, mô tả, `world` (FK `worlds`), `teaching_language`, `levels`, `outline jsonb`, `published_at`, `created_by`, thời gian.
  - `outline` cùng hình với dàn bài AI: chương → bài học {title, objective, kind, plan [{type, topic}]}. Kiểm bằng `CourseOutlines.normalize`.
- Cột `lessons.plan jsonb`: gợi ý của mẫu cho từng bài học. Chỉ Studio thấy; không vào snapshot, không tới học sinh.
- Moov admin `/api/moov-admin/templates`:
  - Quyền do `SecurityConfig`; thêm vào `MoovAdminSecurityIT`.
  - Thêm, sửa, xuất bản, ẩn, xoá mẫu. Ghi `audit_log` `content.template_*`.
  - "Lấy khung từ khoá của trung tâm MOOV": tên chương, tên bài học, loại và tên bài tập thành `plan`. Dùng để chuyển khoá kho cũ sang mẫu.
- Trung tâm (TEACHER):
  - `GET /api/admin/templates` và `/{id}`.
  - `POST /api/admin/templates/{id}/use`: dựng khoá nháp qua `StudioDrafts.createCourse` → `CourseBuilder`, giữ thế giới, ngôn ngữ dạy và cấp độ của mẫu. Trả 201 kèm id khoá.
  - `LessonDraft` thêm `plan`.
- AI điền theo mẫu (module `ai`): `POST /api/admin/ai/course/from-template {templateId, outline}`.
  - Tạo job `COURSE` thẳng từ khung, cùng thân với `StudioCourseService.requestContent`. Không cần job `OUTLINE`, không có chữ nguồn.
  - Giữ đủ cổng: AI bật, `ai.studio_course_jobs_per_day`, `ai.studio_course_max_activities`.
  - Dựng khoá bằng `apply` như cũ, kèm `plan`.
- "Bắt đầu": `GET /api/admin/overview` (module `report`) trả thêm `onboarding`.
  - Các bước: có khoá riêng, đã xuất bản, đã có logo, đã nạp hoặc có số dư, đã tạo lô mã.
  - Chỉ ghép API công khai; số câu SQL cố định.
- Kho Moov: giữ api và `center_courses`. Khoá kho đã thêm, mã đã phát và học sinh không đổi.

*Web*
- Menu (`AdminShell.tsx`): mục "Kho Moov" thành "Mẫu khoá học" (`/admin/templates`).
  - Lưới thẻ: thế giới, số chương và bài, cấp độ.
  - Xem khung, rồi chọn "Dùng mẫu này" hoặc "Nhờ AI soạn theo mẫu" (chỉ hiện khi AI bật; dùng lại `CourseJobPanel`).
- `/admin/library` chuyển sang `/admin/templates`. Khoá kho đã thêm vẫn mở được từ thẻ khoá ở màn Khoá học.
- Studio: bài học có `plan` hiện danh sách "Làm theo mẫu". Bấm một dòng thì mở trình soạn đúng loại bài, điền sẵn tên.
- Moov admin: màn "Mẫu khoá học". Sửa khung bằng `studio/ai/OutlineEditor.tsx`, tách phần gửi khỏi `jobId`.
- Studio của trung tâm MOOV: khối "Đưa vào kho" (`CourseStudioScreen.tsx`) thành "Tạo mẫu từ khoá này".
- Tổng quan: thẻ "Bắt đầu" tự đánh dấu bước đã xong, ẩn khi xong hết hoặc khi bấm Ẩn. Bước "đã chia sẻ link hay QR app" lưu ở máy.
- Trang công khai: "Kho Moov" và "kho giáo trình" thành "Mẫu khoá học".

*Kiểm tra*
- `CourseTemplateIT`: quyền, trung tâm A/B, dùng mẫu, `plan` không vào snapshot và không tới học sinh.
- `StudioCourseIT`: job từ mẫu.
- `CenterOverviewIT`: onboarding, số câu SQL.
- `LibraryIT`: khoá kho cũ vẫn chạy.
- e2e: `templates.spec.ts` mới; sửa `library.spec.ts` theo.

*Figma trước:* lưới mẫu, xem khung, "Làm theo mẫu" trong Studio, màn mẫu của Moov admin, thẻ "Bắt đầu".

**C3. Thư viện ảnh: kho ảnh chung Moov và Pixabay**

*Api (module `content`)*
- `media_assets` thêm:
  - `source` (UPLOAD, MOOV, PIXABAY), `source_ref`, `attribution jsonb`. UNIQUE (trung tâm, source, source_ref) khi source không phải UPLOAD, để nhập lại thì trả ảnh cũ.
  - `shared_at`, `title`, `tags` cho ảnh của trung tâm MOOV.
- `FileStorage.copyPrivate(src, dst)`: GCS chép phía server, Local chép file.
- Kho ảnh chung:
  - `GET /api/admin/media/shared` (TEACHER): ảnh MOOV đã chia sẻ, có tìm; URL ký theo trung tâm MOOV.
  - `POST /api/admin/media/shared/{id}/import`: chép vào kho của trung tâm, tính quota, ghi dấu file mồ côi như upload.
  - `PUT /api/admin/media/{id}/shared` (OWNER, chỉ trung tâm MOOV).
- Pixabay:
  - `GET /api/admin/media/stock`: proxy. Khoá `MOOVAPP_PIXABAY_KEY` chỉ ở server, `safesearch=true`, ngôn ngữ theo người dùng, cache 24 giờ theo điều khoản Pixabay, hạn mức mỗi trung tâm.
  - `POST /api/admin/media/stock/{id}/import`: server tra ảnh theo id rồi tải về.
    - Chỉ https tới `pixabay.com` và `cdn.pixabay.com`, không theo redirect ra host khác.
    - Kiểm trần byte và trần điểm ảnh.
    - Đi qua đường `MediaService.upload` (nhận diện loại file, quota).
  - Không có khoá: 503 `STOCK_OFF`.
  - Bản `fake` cho dev và test; `ProductionConfigGuard` chặn bản này ở prod.
- Bài tập vẫn chỉ tham chiếu media của chính trung tâm: `checkMedia` và `MediaUrls` không đổi.

*Web*
- `MediaPicker` (`features/activities/editor/fields.tsx`) và `MediaScreen.tsx` có ba tab: "Của trung tâm", "Kho ảnh Moov", "Pixabay".
  - Nhập xong thì chọn luôn ảnh đó.
  - Ghi "Ảnh từ Pixabay" như điều khoản API yêu cầu.
  - Ẩn tab Pixabay khi api tắt.
- CSP: `img-src` thêm Pixabay CHỈ cho đường `/admin` (`proxy.ts`, `shared/csp.ts`).
- Trung tâm MOOV có công tắc chia sẻ, tên và thẻ cho từng ảnh.

*Kiểm tra*
- `MediaSharedIT`: chép, quota, nhập trùng, chỉ MOOV chia sẻ được, không nhập được ảnh MOOV chưa chia sẻ, A/B.
- `PixabayStockTest`: host lạ, redirect, quá cỡ, sai loại.
- `GcsFileStorageTest`: chép.
- e2e `media.spec.ts` với bản `fake`.

*Figma trước:* picker ba tab.

**C4. Thương hiệu mở rộng**

*Api (module `center`)*
- `centers` thêm các cột sau, mỗi cột có CHECK:
  - `accent_color`, `background_color`: dạng `#rrggbb`.
  - `corner_style`: ROUNDED, SOFT, SQUARE.
  - `font`: Lexend, Be Vietnam Pro, Nunito, Quicksand, Baloo 2 (đều có tiếng Việt).
  - `cover_url`.
  - `greeting`: tối đa 80 ký tự, kiểm qua `FreeTextPolicy`.
  - `mascot`: robot Moov hoặc một trong 8 linh vật thế giới.
  - `hide_moov_badge`.
- `PUT /api/admin/branding` mở rộng.
- `PUT /api/admin/branding/cover` (multipart, theo luật multipart của `AGENTS.md`):
  - Xử lý như `LogoProcessor`: nhận diện theo nội dung, vẽ lại, bỏ metadata.
  - Lưu ở bucket công khai; 10 lượt mỗi giờ.
- `GET /api/public/centers/current` trả thêm các trường mới.
- Bật `hide_moov_badge` thì email gửi học sinh và phụ huynh bỏ dòng nhắc Moov. GIỮ dòng "Moov không xác minh tên trung tâm" và link pháp lý.

*Web*
- `app/t/[slug]/(student)/layout.tsx` đặt biến CSS thương hiệu. Token của `.kid-scope` (`globals.css`) đọc biến đó, thiếu thì lấy màu Moov. Đây là chỗ sửa lỗi màu không có tác dụng.
- Chữ trên nút tự chọn trắng hay navy theo độ tương phản.
- `manifest.webmanifest/route.ts`: `theme_color` và `background_color` theo thương hiệu; `themeColor` của viewport cũng vậy.
- Font bằng `next/font` (subset vietnamese), chỉ tải font đang dùng.
- Trang chủ học sinh: ảnh bìa, lời chào, linh vật.
- Màn chào và đăng nhập (V3-01): ẩn "Chạy trên Moov App" khi bật công tắc.
- `BrandingScreen.tsx` làm lại: có khung điện thoại xem trước trực tiếp, báo khi màu tương phản kém.

*Kiểm tra*
- `BrandingIT`: giá trị sai, ảnh bìa, A/B.
- e2e: màu và font áp vào app học sinh (đọc computed style), manifest.

*Ghi chú:* BrighFT đang chạy. Sau C4, màu chính họ đã chọn bắt đầu hiện trên app: xem lại trước khi deploy.

*Figma trước:* màn Thương hiệu mới.

**C5. Tên miền riêng**

*Api (module `center`)*
- Bảng `center_domains`:
  - Cột: host (chữ thường, punycode, UNIQUE), `verify_token`, `status`, `verified_at`, `last_checked_at`.
  - Mỗi trung tâm một tên miền đang dùng.
  - Không nhận tên miền của moovpark hay `APP_DOMAIN`.
- Xác minh bằng DNS. KHÔNG gọi HTTP tới host người dùng nhập, để tránh SSRF.
  - Bản ghi TXT `_moov-verify.<host>` đúng token.
  - Host phân giải ra IP của VM (`moovapp.domains.public-ips`). Tên miền con trỏ CNAME tới `domains.app.moovpark.com`; tên miền gốc trỏ bản ghi A.
  - Job 6 giờ một lần kiểm lại. DNS hết trỏ về VM thì ngừng cấp chứng chỉ.
  - Dev có cờ bỏ kiểm DNS; `ProductionConfigGuard` chặn cờ này ở prod.
- Phân giải tenant:
  - Interface tra host đặt ở `shared.tenant` (module OPEN), `center` cài, có cache hết hạn.
  - `TenantResolver` và `CurrentTenant` nhận host riêng đã xác minh của trung tâm ACTIVE.
- Bảo mật:
  - `OriginCheckFilter` cho host trung tâm đã xác minh.
  - `PlatformOnlyFilter` chỉ cho `/api/moov-admin/**` trên host Moov. Đây là lỗ có sẵn, sẽ hở ra khi Caddy nhận mọi host.
  - Endpoint `ask` cho Caddy ở `/internal/...`, nằm ngoài `/api` nên Caddy không chuyển ra ngoài, và chỉ nhận từ mạng nội bộ. Chỉ trả 200 cho tên miền đã xác minh của trung tâm ACTIVE.
- Cookie học sinh (`StudentCookies`): trên host riêng không đặt `Domain`, xoá cookie cũng vậy.
- Link cho học sinh theo `CenterLookup.appOrigin`: tên miền riêng nếu có, không thì subdomain.
  - Email mã kích hoạt, nhắc hết hạn, báo cáo tuần.
  - QR và Excel của lô MỚI (`CodeExportWriter`).
  - `HomeService` trả `origin` cho danh sách trung tâm của em.
  - Pass Code (`CodeLookupController`) trả `url`.
  - Trang trả tiền AI, danh bạ.
  - Link cho nhân sự vẫn dùng subdomain.

*Web*
- `proxy.ts`:
  - Host lạ: tra slug qua api, cache cả kết quả có lẫn không.
  - `/admin` trên host riêng: chuyển 308 về subdomain.
- Manifest route nhận host riêng.
- `shared/urls.ts`: `platformUrl` và `safeNext` không suy từ host. `centerLinks.ts` dùng `origin` api trả.
- `BrandingScreen`, khối "Địa chỉ app":
  - Thêm tên miền, hướng dẫn bản ghi DNS, nút "Kiểm tra", trạng thái.
  - Ghi rõ: học sinh đăng nhập lại một lần trên địa chỉ mới.

*Infra*
- `infra/Caddyfile`:
  - Tách các route vào snippet.
  - Thêm `on_demand_tls { ask ... }` và khối `https:// { tls { on_demand } ... }`.
  - HSTS trên host riêng KHÔNG có `includeSubDomains`, nếu không sẽ ép HTTPS lên mọi tên miền con của khách.
- `infra/README.md`: bản ghi `domains.app.moovpark.com` và hướng dẫn DNS cho trung tâm.

*Kiểm tra*
- `CustomDomainIT`:
  - A trên tên miền riêng không đọc được dữ liệu của B.
  - Cookie không có `Domain`.
  - Kiểm Origin.
  - `ask` chỉ nhận tên miền đã xác minh.
  - Khu Moov admin chỉ chạy trên host Moov.
- `TenantResolverTest`.
- e2e host `*.localhost` ở dev.
- Thử trên VM bằng một tên miền thật trước khi bật cho trung tâm.

*Figma trước:* khối "Địa chỉ app".

**C6. App học sinh khớp Figma, Kim cương, XP, avatar**

*Đối chiếu trước*
- Dựng các frame V1-01, V1-03, V2-01 đến V2-06, V2-09, V3-07, V3-17 bằng `docs/design/tools/build.py`, chụp bằng `shot.mjs`.
- Chụp app ở 1440 và 390.
- Lập bảng khác biệt từng màn, ghi vào mục Tiến độ.

*Khung*
- Màn học (trang chủ, bản đồ, bài học, đề thi): nền sáng như V1-01.
  - Thanh trên trắng: chỉ logo và tên trung tâm, không chevron. Chữ "Chạy trên Moov App" theo công tắc của C4.
  - Nav theo V1-01; Nhiệm vụ, Phòng thi, Đấu trường đặt theo frame.
  - Chip chuỗi ngày, năng lượng, Kim cương có nút "+", avatar có Lv.
- Màn game (Nhiệm vụ, Xếp hạng, Hồ sơ, Cửa hàng, Sổ tay, Thông báo): nền navy như V2.
  - Laptop có HUD ô icon 3D của V2-01:
    - Trái: Thách đấu, Luyện nói, Luyện viết, Từ vựng.
    - Giữa: năng lượng, avatar Lv, Kim cương.
    - Phải: Xếp hạng, Nhiệm vụ, Sổ tay, Thông báo.
  - Màn con có nút quay lại và ribbon tiêu đề (V2-02 đến V2-05). Nhiệm vụ là khung nổi trên hub (V2-01).
  - Icon có sẵn ở `docs/design/assets`.
  - Sửa ghi chú "không HUD ô icon to, không ribbon có đuôi" ở `docs/design/v3/kit.css` cho khớp quyết định mới.
- Điện thoại: thanh tab dưới theo V3-17. Màn game cũng nền navy.
- Chọn trung tâm: bỏ khỏi thanh trên (`hub/CenterSwitcher.tsx`). Chỉ còn ở menu Em, mục "Trung tâm của em" (`MeScreen.tsx`). Chế độ phụ huynh cũng chỉ hiện logo trung tâm.
- Theme đã mua đổi ảnh nền màn game.

*Luyện nói, Luyện viết*
- `GET /api/student/practice?type=SPEAKING|WRITING` (module `learning`):
  - Trả các bài có loại đó trong bản xuất bản mới nhất của các khoá còn hạn ở trung tâm.
  - Lấy từ cache `PublishedCourses`; số câu SQL cố định.
  - WRITING chỉ có trong đề thi, nên Luyện viết là danh sách đề có phần Viết.
- Màn danh sách mới, nền navy.

*Kim cương*
- Đổi "AI Credit" thành "Kim cương" (vi) và "Diamonds" (en) ở mọi chữ người dùng thấy:
  - Khoảng 32 chuỗi mỗi file ngôn ngữ, gồm cả khu trung tâm, Moov admin, trang công khai.
  - Email link trả tiền (`EmailTemplates`).
  - Tên trong code, api và mã lỗi giữ nguyên.
- Nút "+":
  - Học sinh: mở "Xin bố mẹ" (`ai/HintPanel.tsx`, theo V2-09).
    - "Gửi cho bố mẹ": `navigator.share`, trên điện thoại hiện Zalo; máy không hỗ trợ thì chép link.
    - "Hiện mã QR": tạo QR ở máy từ link trả tiền, bằng thư viện nhỏ ghim phiên bản.
  - Chế độ phụ huynh: mở gói Kim cương (`ParentAi.tsx`).

*XP và cấp (module `learning`)*
- `shop_items.required_level`. `Shop.buy` báo `ITEM_LOCKED` kèm lý do cấp. Cấp của từng món ghi ở mục 8.
- Web:
  - Cửa hàng hiện "Mở ở cấp N".
  - Danh hiệu theo dải cấp (i18n).
  - Avatar có Lv và vòng tiến độ (`levelXp`, `nextLevelXp` đã có ở `/progress`).
  - Hộp chúc mừng lên cấp, kèm món vừa mở.
  - `lesson/LessonComplete.tsx`: XP dùng icon sao.
- `AvatarFace.tsx` vẽ khung ở mọi cỡ (thanh trên 44px).

*Kiểm tra*
- `ShopIT`: khoá theo cấp.
- `PracticeIT`: A/B, số câu SQL.
- e2e ở 1440 và 390: Kim cương (tên mới, nút "+", QR), khung avatar, theme, Luyện nói, màn game.

*Figma trước:* chỉ các màn chưa có frame: Luyện nói và Luyện viết, hộp lên cấp, hộp "+" Kim cương ở điện thoại.

**C7. Bản đồ lâu đài theo phòng (điện thoại), nhân vật, đồ sưu tầm**

*Đối chiếu trước:* chạy một khoá thật của thế giới Lâu Đài ở 390, ghi lại các vấn đề của `map/LessonPath.tsx`.

*Bộ máy cảnh (`features/student/ui/map/rooms/`)*
- Mỗi thế giới có một gói cảnh: danh sách phòng. Mỗi phòng có nền nhiều lớp, đồ vật kèm kiểu chuyển động (bay, đung đưa, nhấp nháy, nhảy), các điểm đặt bài học và đường đi.
- Mỗi chặng là một phòng; phòng cuối là đích.
  - Nhiều chặng hơn số phòng thì lặp các phòng giữa.
  - Chặng có hơn 6 bài thì phòng nối thêm đoạn.
- Cuộn dọc từ cổng lên đỉnh tháp. Phòng chưa mở phủ sương và có khoá; mở chặng mới thì sương tan. Rương ở cuối mỗi phòng.
- Nhân vật là avatar mặc đồ đã mua, đứng ở bài đang học. Học xong thì đi tới bài kế theo đường (CSS `offset-path`).
- Chạm đồ vật: nảy lên và có tiếng (`fx/sfx.ts`).
- Chỉ dùng CSS keyframes và IntersectionObserver, không thêm thư viện hoạt hình.
- Tôn trọng `prefers-reduced-motion`. Phòng nằm dưới màn hình thì tải sau; mỗi phòng có ảnh `-sm`.

*Lâu Đài Cổ Tích*
- Khoảng 7 phòng và đích: cổng, sân trong, đại sảnh, thư viện phép thuật, bếp kẹo, vườn cầu vồng, tháp chuông, phòng ngai vàng.
- Ảnh AI, tách nền đồ vật; chủ dự án duyệt từng phòng.
- Danh sách phòng và prompt của 7 thế giới còn lại ghi ở `docs/design/worlds/rooms.md`.
- Thế giới chưa có ảnh dùng `LessonPath`, thêm lớp trang trí nhẹ và nhân vật mặc đồ.

*Đồ sưu tầm (module `learning`)*
- Bảng `student_collectibles` (học sinh, trung tâm, thế giới, món, thời điểm).
- Danh mục cố định trong code, api có danh sách cho phép.
- Mỗi phòng đã mở giấu một món; chạm đúng đồ vật thì tìm thấy.
- `POST /api/student/collectibles` (chỉ cần đăng nhập). Album ở Hồ sơ.
- Không thưởng năng lượng.

*Desktop:* `WorldStage` giữ nguyên, thay linh vật bằng nhân vật mặc đồ.

*Kiểm tra*
- `CollectiblesIT`: danh sách cho phép, tìm lặp, A/B.
- e2e bản đồ phòng ở 390: đi tới bài, sương, đồ sưu tầm, giảm chuyển động.
- Đo cỡ ảnh tải ở phòng đầu.

### 4.8. Nhóm 7 — Giao diện FR, JA, KO

**B29, U21**

*Api*
- Migration nới CHECK ngôn ngữ ở `centers`, `staff_users`, `students`.
- `EmailTemplates` bỏ `boolean en`, chuyển sang file chữ cho từng ngôn ngữ.
- PDF thẻ in nhúng font Noto CJK (chỉ phần chữ dùng tới) cho ja và ko.

*Web*
- Thêm fr, ja, ko vào `locales`.
- `messages/fr|ja|ko.json`, mỗi file 3146 chuỗi:
  - AI dịch nháp từ bản en, đánh dấu "bản dịch nháp".
  - Người bản ngữ duyệt (việc của kinh doanh).
- Font Noto Sans JP/KR chỉ nạp khi chọn ja hay ko.
- e2e: chạy một vòng các màn chính ở mỗi ngôn ngữ và kiểm không thiếu khoá i18n.

*Không làm*
- Dịch khoá học sang fr, ja, ko: ai-service chỉ dịch vi và en.
- Dịch tên chương và bài học: cần ai-service thêm endpoint.

### 4.9. Nhóm 8 — Giao diện người lớn (spec §3.2, chưa có frame)

**B30, U22**

*Chọn đối tượng*
- `courses.audience` (`KID`, `ADULT`) chọn ở Studio và đi vào snapshot.
- App của trung tâm vào chế độ người lớn khi MỌI khoá còn hạn của em ở trung tâm đó là `ADULT`.

*Chế độ người lớn*
- Ẩn năng lượng, nhiệm vụ, cửa hàng, rương và chế độ phụ huynh.
- Bảng xếp hạng là tuỳ chọn.
- Trang chủ tập trung vào tiến độ. Chữ dễ đọc.
- Giao diện sáng và tối: theo `prefers-color-scheme`, có nút đổi, lưu bằng cookie.
- Nghe khi tắt màn hình: phát qua `<audio>` kèm Media Session API.
  - iOS PWA có giới hạn; ghi rõ vào plan sau khi thử máy thật.

*Không đổi*
- Api giữ nguyên luật học và cách tính điểm. Chỉ giao diện khác.

*Thiết kế:* mọi màn của chế độ này làm Figma trước.

### 4.10. Nhóm 9 — Thế giới riêng, Sân khấu Khối, cài app của em (chủ dự án 7/12, làm TRƯỚC B29)

Chủ dự án chốt 7/12:
- 8 thế giới Moov thành MẪU. Trung tâm chép một mẫu thành thế giới riêng: đổi tên, tải ảnh từng phòng, thêm bớt và xếp lại phòng, kéo điểm bài học (tối đa 6 mỗi phòng), rương và đồ vật (kèm kiểu chuyển động). Không làm trình dựng tự do.
- "Lập trình Scratch": tự host trình soạn mã nguồn mở TurboWarp (GPL-3, fork của scratch-gui; scratch-gui mới là AGPL-3) trong iframe sandbox, loại bài mới `BLOCK_STAGE`. Không gọi sản phẩm là "Scratch" (thương hiệu của Scratch Foundation); tên tạm "Sân khấu Khối". Máy tính và iPad soạn được, điện thoại chỉ chạy xem.
- Xưởng App: em cài app của mình lên điện thoại bằng PWA (link và QR riêng, "Thêm vào màn hình chính"). Không build APK, không xuất `.aia`.

Thứ tự: S0 (song song E1) → E1, E2 → W1–W4 (mockup HTML trình soạn trước W4) → S1–S4. Migration từ V86. Mỗi lát: api rồi UI, review, sửa, commit.

**S0. Chạy thử TurboWarp (cổng chặn trước S1)**
- Build ở một commit ghim, chạy trong `sandbox="allow-scripts"` (origin mờ). TurboWarp đụng `localStorage`/IndexedDB (ném lỗi ở origin mờ): patch được thì giữ, không được thì dùng tên miền sandbox riêng.
- Đo cỡ bundle; soát giấy phép ở commit đó (không lẫn code AGPL của scratch-gui mới).
- **Kết quả S0 (7/12): cổng ĐẠT, S1–S4 làm tiếp được.** Thử ở scratchpad, không đụng `api/` và `web/`.
  - Nguồn: `scratch-gui` (TurboWarp) ghim commit `b644dd6c1cf2806290dfede6d550cfd5bd0e0de5`, package 3.2.37. Giấy phép `GPL-3.0` (LICENSE GPLv3), không có AGPL trong LICENSE và `package.json` của repo. Soát sâu từng phụ thuộc (vm, render, parser là MPL-2.0) làm lại ở S2 khi viết `build.sh` và trang "Giấy phép và mã nguồn".
  - Chạy trong `<iframe sandbox="allow-scripts">` với CSP của `/stage/` đúng như plan: bộ soạn dựng đủ (Code, Costumes, Sounds, sân khấu), `window.origin` là `null`, KHÔNG có request ra ngoài origin (không extension gallery, cloud, thư viện tải qua mạng ở lần mở đầu).
  - Nạp một `.sb3` thử (sprite, biến, vòng lặp) bằng menu File, bấm cờ xanh: biến `score` hiện 42 như tính tay. Trình biên dịch chạy được trong origin mờ.
  - **`unsafe-eval` là bắt buộc**: bỏ nó khỏi CSP thì TurboWarp hiện hộp "Browser is not supported: Unable to compile JavaScript with new Function()" và không chạy gì. Giữ như plan (chỉ chấp nhận được vì origin mờ, không cookie, không chạm được trang cha).
  - `localStorage`/IndexedDB: ở origin mờ không thấy SecurityError nào trong console và bộ soạn chạy bình thường (chưa soát từng chỗ gọi). Còn đúng một lỗi vặt: `navigator.storage.persist()` bị từ chối (pageerror `Uncaught (in promise)`, không ảnh hưởng chạy). Không cần tên miền sandbox riêng. S2 vẫn thêm shim lưu trữ vào `moov-bridge.js` (bỏ `persist`, `localStorage` giả trong RAM) để console sạch và để e2e "không lỗi CSP/console" xanh.
  - Hai patch đã cần để dựng được dưới CSP (lưu ở `tools/stage-build/patches/`): (1) `render-interface.jsx` tắt `isInvalidEmbed` (TurboWarp từ chối chạy khi bị nhúng ở origin lạ: hiện "Invalid TurboWarp Embed"); (2) `index.ejs` bỏ script inline (CSP không cho) và thay bằng `moov-splash.js` đặt `window.SplashEnd`. Phải chạy `moov-splash.js` ở gốc thư mục build (đường dẫn `moov-splash.js`, không phải `static/`).
  - Còn thương hiệu TurboWarp: menu "See Project Page", "TurboWarp Feedback", "Addons", "Advanced", "Package project": S2 gỡ theo danh sách patch ở trên (đây là việc đã định, S0 chưa làm).
  - Cỡ: trang soạn tải 40 request, ~21,6 MB chưa nén, JS gzip ~6,5 MB. Thư mục build không kể `.map`: JS 35,7 MB (nén gzip ~6,5 MB), `static/` 6,3 MB, `microbit/` 1,2 MB (bỏ). `.map` 29 MB không đưa lên bucket. Nặng nhất: `vendors~editor~embed~fullscreen~player.js` 10,1 MB, `sb.js` 5,4 MB, `editor.js` 3,7 MB. Cần: Caddy/bucket phát gzip hoặc brotli cho `/stage/`, cache `immutable` theo `stage.lock.json`; chỉ học sinh mở bài `BLOCK_STAGE` mới tải (không vào gói app chung); đo lại sau khi S2 gỡ addon và thư viện.
  - Chưa thử: iPad Safari thật (cần thử tay ở S2), WebGL trên máy yếu (có cảnh báo "GPU stall ReadPixels" ở headless, vô hại).

**E1, E2. Cài app của em (module `workshop`)**
- Bảng `app_publications`, mỗi dự án một dòng: `student_id`, `center_id`, `course_id`, `activity_id`, `token_hash` (UNIQUE), `generation` (token = HMAC của id + generation bằng khoá server: dựng lại được để hiện QR, DB không giữ bản rõ), `visibility` `SELF|LINK`, `name` (tối đa 30, `FreeTextPolicy`), `icon` (icon dựng sẵn), bản chụp `design`/`blocks`, `asset_ids` (tối đa 20), `version`, `revoked_at`.
- Dữ liệu trẻ em: mặc định `SELF` (chỉ chính em, đăng nhập cùng tài khoản; iOS app đã cài có cookie riêng nên đăng nhập lại trong app). `LINK` (ai có link cũng mở) cần phụ huynh mở khoá (`ParentMode.requireUnlocked`) và setting `workshop.link_publish_enabled`. Xuất bản quét chữ trong dự án: có SĐT, email hay URL thì 400 `APP_TEXT_NOT_ALLOWED`. Không hiện biệt danh; trang `noindex`, `Referrer-Policy: no-referrer`. OWNER gỡ được mọi app (`audit_log`).
- Endpoint: `GET|PUT|DELETE /api/student/courses/{c}/activities/{a}/publication`, `POST .../publication/rotate` (link mới, link cũ chết); `GET /api/public/apps/{token}` (chỉ LINK, host phải là trung tâm của app), `GET /api/student/apps/{token}` (SELF), `GET /api/public/apps/{token}/meta` (cho manifest), `GET /api/public/apps/{token}/media/{id}` (chỉ media đã chụp lúc xuất bản, stream qua `FileStorage.readPrivate`, cache immutable: URL ký 1 giờ không chạy offline được); `GET|DELETE /api/admin/app-publications`.
- Web: trang `app/t/[slug]/my-apps/[token]/` NGOÀI `(student)` (không bị `PwaRuntime`, `sw.js` của app học sinh bọc), manifest riêng với `id`, `start_url`, `scope` = `/my-apps/<token>`, service worker scope `/my-apps/` (chỉ app LINK cache offline; token 404 thì xoá cache của app đó). `features/workshop/publish/` dùng lại `qrcode`, `ShareButtons`, `RunnerView`, `interpreter.ts`. Icon là PNG dựng sẵn ở `public/app-icons/`.
- Setting: `workshop.max_publications_per_student`, `workshop.publishes_per_hour`, `workshop.public_reads_per_minute`, `workshop.link_publish_enabled`.
- Kiểm tra: `AppPublicationIT` (quét chữ, cổng phụ huynh, đổi link, gỡ, host lệch, danh sách media, A/B); e2e `app-publish.spec.ts`; thử tay "Thêm vào màn hình chính" trên iPhone và Android.

**W1–W4. Thế giới riêng (module `content`; đồ sưu tầm vẫn ở `learning`)**
- Thế giới riêng có nháp (`draft_scene`, tự lưu kiểm version, 409 `WORLD_VERSION_CONFLICT`) và bản xuất bản riêng (`published_scene`, nút "Xuất bản thế giới"), không gắn vào xuất bản khoá. Snapshot khoá chỉ ghi `customWorldId` (schema 12); học sinh luôn thấy bản xuất bản mới nhất. Thế giới bị ẩn hay chưa xuất bản thì rơi về mẫu gốc.
- `courses.custom_world_id` (null được, FK ghép `(custom_world_id, center_id)`); `courses.world` vẫn là slug của mẫu gốc, nên theme, hành tinh, đồ mặc, thẻ in và đồ sưu tầm không đổi.
- Bảng `center_worlds` (`id`, `center_id`, `base_world` FK `worlds`, `name`, `draft_scene`, `draft_version`, `published_scene`, `published_version`, `archived_at`) và `center_world_assets` (`kind` ROOM hay STICKER, `url`, `url_sm`, `key`, `sha256`, cỡ; UNIQUE `center_id, kind, sha256`).
- 8 cảnh TS (`rooms/scenes.ts`) thành JSON, bản web `rooms/templates/<slug>.json` và bản api `resources/worlds/<slug>.json` (test kiểm giống hệt). Khoá không có thế giới riêng vẫn dùng JSON đóng gói (offline, không thêm lời gọi api).
- Luật cảnh `WorldScenes` (hàm thuần, dựng lại từ trường đã kiểm như `AppProjects`; web có bản sao `shared/worldScene.ts`, chung ca mẫu: làm ở W4, xong 7/12): ảnh nền `{moov:"<thế giới>/<phòng>"}` hay `{asset:<uuid>}` của chính trung tâm, không URL tự do, không CSS; `sky` 3 màu `#rrggbb`; 1–12 phòng, mỗi phòng 1–6 điểm bài học và tối đa 12 đồ vật; chuyển động `float|sway|blink|hop|none`; tên phòng qua `FreeTextPolicy`; cả cảnh tối đa 64 KB. Đường đi là thứ tự các điểm rồi tới rương (không vẽ tự do ở bản đầu).
- Đồ sưu tầm: chỉ món trong danh mục của thế giới gốc, mỗi món tối đa một lần, mỗi phòng tối đa một món. Danh mục chuyển sang API công khai `content.WorldCollectibles`, `learning` dùng làm danh sách cho phép.
- Endpoint (TEACHER, `CenterWorldController`, DTO tiền tố `World…`): `GET /api/admin/worlds/templates`, `GET|POST /api/admin/worlds`, `POST /{id}/duplicate`, `GET /{id}`, `PUT /{id}/draft`, `POST /{id}/publish`, `DELETE /{id}` (409 `WORLD_IN_USE`, không thì lưu trữ), `POST /api/admin/worlds/assets/{kind}` (multipart theo luật `UploadedFile`; `WorldArtProcessor` (tên thật) chép luật `CoverProcessor`: phòng JPEG 720×1080 và 360×540, đồ vật PNG tối đa 256 px; `putPublic` vào `center-worlds/<center>/<hash>/`). PATCH khoá nhận `customWorldId`. Học sinh: `CourseState.customWorld`, `GET /api/student/worlds/{id}` (trung tâm khác 404).
- Setting: `world.max_per_center`, `world.max_rooms`, `world.uploads_per_hour`, `world.max_assets_per_center`.
- Web: tách `RoomsPath.tsx` thành `RoomCanvas` (thuần) và vỏ học sinh; `placeLessons(modules, slotsPerRoom[])`; thế giới riêng dùng phòng ở mọi khổ màn hình. Trình soạn `features/center-admin/ui/worlds/` (Pointer Events, phím mũi tên, xem trước bằng `RoomCanvas`), mục "Thế giới" ở menu quản trị, nhóm "Thế giới của trung tâm" ở Studio. Web đọc `/api/public/worlds` thay danh sách cứng: CHƯA làm (hẹn lát riêng, không chặn W).
- Lát: W1 dữ liệu, codec, JSON mẫu, endpoint học sinh; W2 tách renderer (giao diện không đổi); W3 tải ảnh và endpoint soạn; W4 trình soạn (mockup HTML trước), chọn ở Studio, xuất bản.
- Kiểm tra: `WorldScenesTest`, `CenterWorldIT` (A/B), `CollectiblesIT`; e2e `rooms.spec.ts` giữ nguyên, `world-scenes.spec.ts`, `world-editor.spec.ts`; chụp 390 và desktop trước và sau.

**S1–S4. Sân khấu Khối (loại bài `BLOCK_STAGE`)**
- Build: `tools/stage-build/` (SHA ghim, patch, `build.sh`): bỏ thương hiệu TurboWarp/Scratch, community, cloud, login, addons, trình nạp extension tuỳ ý, thư viện asset qua mạng; thêm `moov-bridge.js` (nạp, lưu, chỉ chạy qua postMessage). Bản build và tarball mã nguồn trên bucket công khai; `web/scripts/copy-stage.mjs` (predev, prebuild) kiểm sha256 theo `stage.lock.json` rồi giải nén vào `public/stage/<ver>/` (ngoài git). GPL: hộp "Giấy phép và mã nguồn" trỏ tarball mã nguồn; app chỉ nói chuyện với bundle qua postMessage.
- CSP `/stage/:path*` (theo mẫu `/runner/`): `sandbox allow-scripts; default-src 'none'; script-src 'self' 'unsafe-eval' 'wasm-unsafe-eval'` (trình biên dịch TurboWarp sinh JS lúc chạy; chấp nhận vì origin mờ), `worker-src blob:`, ảnh, âm, font `'self' data: blob:`, `connect-src 'self' blob: data:`, `frame-ancestors 'self'`. Không cấp camera, micro. Codec từ chối `extensionURLs` và extension ngoài danh sách (pen, music).
- Lưu (module `workshop`, bảng `stage_projects`): `.sb3` ở bucket riêng tư, mỗi lần lưu một key mới, ghi file ngoài transaction rồi một câu UPDATE kiểm version (bên thua 409 xoá file của mình, file bản cũ xoá sau commit). Trần `stage.max_project_bytes` (10 MB); thân octet-stream, version ở header `X-Project-Version`; Caddy `@stage_upload` 11 MB; `FileStorage.openPrivate` (có sẵn từ E1) để api stream khi nạp và tải về.
- `Sb3Inspector` (hàm thuần): tối đa 300 mục, tên `project.json` hay `[0-9a-f]{32}.(png|svg|jpg|wav|mp3)` không trùng; đếm byte giải nén thật (mỗi mục 10 MB, tổng 50 MB, tỉ lệ nén tối đa 100); `project.json` tối đa 5 MB; costume và sound phải có file trong zip. Ra `facts` (sprite, số lần mỗi opcode, số khối) lưu ở dòng dự án.
- Chấm: `POST .../stage/submit` đọc `facts` đã lưu, gọi `learning.ProjectAttempts.submit`; `/attempts` chung từ chối `BLOCK_STAGE`; `ActivityScorer.scoreStage` chấm rubric tất định (`requiredSprites`, `requiredOpcodes`, `requiredEvents`, `minBlocks`).
- Loại bài: `ActivityContent.Stage` với `starterMediaId` trỏ `media_assets.kind = 'PROJECT'` (dùng lại quota, `checkMedia`, `MEDIA_IN_USE`); snapshot schema 13; không dùng trong đề thi, không AI sinh, không AI dịch; môn CODING, GENERAL (thêm vào `CourseSubjects` ở S3, cùng bản sao web).
- Web `features/activities/stage/`: `stageHost.ts` (ArrayBuffer transferable, kiểm `event.source` hai chiều), `Player.tsx` (dưới 768 px chỉ chạy xem), `Editor.tsx`, `TeacherView.tsx`; đăng ký ở `ActivityPlayer`, `ActivityRunner` và các danh sách loại bài; `sw.js` cache `/stage/`.
- Lát: S1 api; S2 player và vendor; S3 Studio, giáo viên xem, tải `.sb3`; S4 trang mã nguồn, offline, nháp trên máy.
- Kiểm tra: `Sb3InspectorTest` (zip bomb, path traversal, tên trùng, extension cấm), `StageIT` (409, cỡ, chấm, A/B), `GcsFileStorageTest` (`readPrivate`); e2e `stage.spec.ts` (không request ra ngoài origin, không lỗi CSP, lưu rồi tải lại, điện thoại chỉ xem); thử tay trên iPad.

### 4.11. Nhóm 10 — Lập trình sáng tạo: Sân khấu Bé, Xưởng App mở rộng, trưng bày, xem code (chủ dự án 8/12)

Hiện trạng 8/12: Scratch đã có (`BLOCK_STAGE`, Nhóm 9), App Inventor đã có (`APP_BUILDER`, B28 và V86), ScratchJr CHƯA có (`CODE_GRID` chỉ là giải mê cung bằng Blockly có chữ).

Chủ dự án chốt 8/12:
- ScratchJr: port BẢN GỐC (`scratchfoundation/scratchjr`, BSD-3), tự host trong iframe cách ly như TurboWarp, loại bài `BLOCK_JR`, tên tạm "Sân khấu Bé" (không gọi là ScratchJr). Qua spike S0-Jr trước; không đạt thì đề xuất tự làm "Khối Bé".
- Làm cả bốn hướng: Xưởng App mở rộng, phòng trưng bày + remix, lộ trình + xem code chữ, AI gợi ý cho dự án mở.

Thứ tự: S0-Jr (song song A1, A2) → L1 → A3, A4 → J0 (bộ hình) song song J1 (chỉ khi S0-Jr đạt) → kiểm máy thật (iPad Safari, tablet Android, chạm, offline: phải qua TRƯỚC J2) → J2 → J3 → G1–G3 → H1, H2. Migration từ V90 (V89 đã dùng cho L2). Mỗi lát: api rồi UI, review, sửa, commit.

Chi tiết từng lát: `docs/MOOV_APP_NHOM_10_CHI_TIET.md`; xong lát nào thì ghi kết quả vào mục Tiến độ.

- **S0-Jr** Chạy thử ScratchJr: dựng ở commit ghim vào `tools/jr-build/`, viết lớp thay cho `OS` (SQLite, file, âm thanh, camera) bằng `postMessage`, soát giấy phép hình nhân vật và nền riêng với mã. Đạt khi soạn, chạy, lưu và nạp lại được trên Chrome, iPad Safari, Android; gzip dưới khoảng 5 MB.
  - **Kết quả S0-Jr (8/12): cổng ĐẠT TẠM (Chromium và WebKit trên Linux; còn máy thật và bộ hình riêng).** Thử ở scratchpad, chưa có `build.sh`.
    - Nguồn: `scratchfoundation/scratchjr` commit `ff15b0f5` (bản 1.2.0), giấy phép BSD-3, `npm ci --ignore-scripts` rồi `NODE_OPTIONS=--openssl-legacy-provider webpack --mode=production` trên Node 22 dựng được trong 10 giây (`app.bundle.js` 929 KiB).
    - Lớp native gọn: app tự nhận "chạy trên Android" khi có `window.AndroidInterface`, nên chỉ cần một file JS định nghĩa đối tượng này TRƯỚC bundle, KHÔNG phải sửa mã ScratchJr. SQL chỉ 5 dạng câu (insert, update, delete theo `id`, select) trên 3 bảng (`projects`, `usershapes`, `userbkgs`): tự viết bộ lọc nhỏ trong JS, không cần SQLite. Mẫu: `tools/jr-build/spike/moov-jr-shim.js` (kho bộ nhớ, MD5 tên tệp, âm thanh, hũ cookie) và `moov-jr-loader.js` (bắt tay `postMessage` với trang cha rồi mới nạp bundle).
    - Chạy trong `<iframe sandbox="allow-scripts">` (origin `null`) với Chromium và WebKit (Playwright): màn dự án, tạo dự án, soạn khối, lưu, nạp lại iframe vẫn còn dự án (trạng thái nằm ở trang cha), cờ xanh chạy đúng (sprite đi từ x=240 tới 432 với hai khối "tiến 4"; `tools/jr-build/spike/run-script-check.cjs`).
    - Cỡ gói: gzip 3,7 MB nếu bỏ video `assets/lobby/intro.mp4` (12 MB) và màn lobby; đạt mục tiêu dưới 5 MB.
    - Ba vướng mắc đã gặp ở origin mờ, shim đã xử lý: (1) `document.cookie` bị cấm (ScratchJr lưu tuỳ chọn ở đó): thay bằng hũ trong bộ nhớ; (2) ảnh tải từ URL làm canvas "tainted" nên hình thu nhỏ lỗi `toDataURL`: đặt `crossOrigin='anonymous'` cho mọi `<img>` không phải `data:`, nên máy chủ `/jr/` PHẢI trả `Access-Control-Allow-Origin: *`; (3) bundle nạp sau sự kiện `load` nên phải gọi tay `window.onload`. Ghi trạng thái phải gửi NGAY (không hoãn): bấm "+" chuyển trang tức thì và `postMessage` lúc `pagehide` không đáng tin. Bản thật nên gửi phần thay đổi thay vì cả trạng thái (hiện gửi cả state nhưng chỉ sau câu lệnh ghi). Sau `/code-review` S0-Jr, loader đã bỏ lưu lúc `pagehide` và bỏ phương án "chạy trống sau 3 giây" (cha trả lời chậm sẽ xoá dự án đã lưu): con chờ `jr-init`, con tự sinh mã phiên `sid` ngẫu nhiên mỗi lần nạp trang, cha nhớ `sid` mới nhất và chỉ nhận `jr-save` đúng `sid` đó (trang cũ đã đi không ghi đè được).
    - **Phát hiện lớn cho J: repo KHÔNG kèm thư viện hình.** `media.json` chỉ có 1 nhân vật (Star), 1 nền (Farm), 10 âm UI; thư viện nhân vật, nền và âm thanh thật của ScratchJr không nằm trong mã nguồn mở. Phải có bộ hình riêng của Moov (SVG nhân vật, nền, âm thanh) trước khi cho học sinh dùng: thêm lát J0 (bộ hình, cần người vẽ hoặc bộ có giấy phép rõ). `TRADEMARK` cấm dùng tên và hình Scratch Cat, Gobo, Pico, Nano, Tera, Giga để quảng bá: không dùng.
    - Còn thiếu của app gốc cần xử lý ở J2: font Verdana không kèm (404, `assets/fonts/verdana*.ttf`, dùng font tự do thay), phải ẩn màn lobby gốc (nút Back chữ đỏ, trợ giúp, cài đặt, phần dành cho phụ huynh, chia sẻ, câu hỏi ngôn ngữ ban đầu, video hướng dẫn), thu âm và camera đang tắt (`io_getsettings` trả `NO`), chuỗi giao diện tiếng Anh (có `localizations/`, cần thêm tiếng Việt).
    - Chưa kiểm: iPad Safari thật và máy tính bảng Android thật (adb không thấy thiết bị). WebKit trên Linux chỉ là thay thế gần đúng. Chạm trên máy cảm ứng chưa thử (kiểm bằng chuột). Chưa kiểm offline.
    - **Kiểm tablet Android (8/12, giả lập, chưa phải máy thật):** Chrome 124 thật trong AVD Android 35 (tablet 1280×800 dp), chạm bằng `adb input` (cảm ứng thật, không phải chuột giả), đọc trạng thái qua CDP (`tools/jr-build/spike/android-touch-check.cjs`). ĐẠT: lobby và editor lên; iframe ở origin mờ (`window.origin === 'null'`); kéo khối cờ xanh và khối tiến bằng ngón tay, hai khối nối nhau; bấm cờ thì nhân vật đi đúng 1 bước (x 240 → 264); về nhà thì dự án lưu về trang cha đúng cấu trúc khối; nạp lại iframe thì dự án còn trong danh sách và mở lại còn đủ khối. Lưu ý cho J2: (1) `parent.html` của spike rộng cứng 1024 px, máy 1280 dp để trống bên phải: trang J2 phải co giãn vừa khung; (2) lần mở đầu chậm vì giả lập GPU phần mềm, không đại diện cho tablet thật; (3) CHƯA kiểm: iPad Safari, máy thật, xoay dọc, điện thoại, âm thanh phát ra, offline (cache `/jr/` thuộc J2/J3).
    - Ước lượng: J1 giống S1 (api, 1 lát), J2 khoảng 1,5 lát (shim thật, ẩn lobby, khoá gói, tiếng Việt), J3 giống S3, cộng J0 bộ hình (tuỳ nguồn hình).
- **J0** Bộ hình riêng (nhân vật, nền, âm thanh, SVG) cho `media.json`; nguồn chưa chốt (xem kết quả S0-Jr).
- **J1–J3** `BLOCK_JR`: api (V89 `jr_projects`, rubric, chấm qua `ProjectAttempts.submit`), web (Editor và Player), Studio và giáo viên xem. Mẫu: Sân khấu Khối.
- **A1–A4** Xưởng App: nhiều màn hình (tối đa 5), khối thủ tục, Notifier, Slider, CheckBox, TextToSpeech, TinyDB, Canvas, ImageSprite, Ball. Dự án cũ đọc như một màn `Screen1`.
- **L1, L2** "Xem code" JS và Python từ khối (Xưởng App, Robot); lộ trình "Lập trình 5–14" kèm huy hiệu.
- **G1–G3** Trưng bày trong trung tâm (giáo viên duyệt, chỉ emoji, có báo cáo), link chơi Sân khấu Khối trên điện thoại, remix thành dự án tự do.
- **H1, H2** Gợi ý: phần tất định (so `facts` với rubric) rồi AI qua `AiPipeline` (`ai.hint_enabled`); giữ 10 bản lưu gần nhất, giáo viên xem dòng thời gian.
  - **H1 xong 9/12 (V93):** phần tất định: `PUT` và `GET .../stage|jr/project` trả `checks` của bản đã lưu (`PublishedCourses.projectChecks`, chấm thử không ghi lần nộp, không kèm lời giải thích); app hiện ✓ ✗ ở danh sách tiêu chí và câu "còn n tiêu chí". Xưởng App đã tự tính tiêu chí ở máy từ B28 nên không thêm. Phần AI: ba loại dự án vào `ActivityType.hintable` (giáo viên bật Auto-Hint từng bài, gợi ý chỉ sau lần nộp chưa đạt, như bài trắc nghiệm), AI chỉ nhận đề, rubric và tóm tắt khối (`HintContexts.project`). Khác plan: thêm công tắc riêng `ai.project_hint_enabled` (mặc định tắt) vì ai-service chưa có loại prompt này (mục 7, điểm 3); tắt thì khung gợi ý ẩn ở bài dự án.
  - **H2 xong 10/12 (V94):** bảng `project_history` giữ các bản CŨ của dự án (APP: `design`, `blocks`; STAGE, JR: key file riêng tư và `facts`); `ProjectHistoryStore.keep` chạy trong transaction lưu của cả ba loại, giữ bản vừa bị thay nếu bản lịch sử mới nhất cũ hơn nó ít nhất `workshop.history_interval_minutes` (10) phút (tự lưu chạy mỗi phút, giữ hết thì 10 bản chỉ là 10 phút gần nhất); `StageFileJanitor` xoá các bản ngoài `workshop.history_keep` (10); trigger đặt file của bản bị xoá vào `stage_file_trash`. Giáo viên xem dòng thời gian và mở lại bản bất kỳ (chỉ đọc) ở Studio, thuộc tính bài: Sân khấu Bé xem được ngay, Sân khấu Khối tải .sb3, Xưởng App chạy lại trong bộ chạy (không có ảnh và âm thanh vì api trả `design` và `blocks`). Khác plan: giữ theo khoảng cách thời gian chứ không phải 10 lần lưu liền nhau (tự lưu mỗi phút sẽ đẩy hết bản cũ ra sau 10 phút); hai setting `workshop.history_keep`, `workshop.history_interval_minutes` có ở Moov admin (Cài đặt, hạn mức Xưởng App). Kiểm tra: api `ProjectHistoryIT`, `JrIT`, `StageIT` (hai test dọn file sửa theo: v1 vào lịch sử), `WorkshopIT`, `SettingsAndAuditIT` (155 setting), `SettingValidatorTest`, `ModularityTests`; web typecheck và lint sạch. Đã `/code-review` high (6 nit, đã sửa 6: file bản lịch sử bị dọn có hạn 10 phút, timeline bỏ bản trùng, ghi chú Auto-Hint cho bài dự án, bảng module của `AGENTS.md`, Javadoc, Player không làm mới tiêu chí sau khi huỷ nạp), commit `5f71747` cùng H1. Chưa chạy e2e (stack dev đang tắt).

### 4.13. Nhóm 12 — Ví Kim cương chung, phòng thi linh hoạt, AI tạo đề, tài khoản gia đình (chủ dự án 11/12)

#### Context

Chủ dự án yêu cầu (11/12) bốn việc cho moov-app:

1. **Kim cương:** hiện mỗi (học sinh, trung tâm) có một ví riêng (`student_ai_wallets` PK `(student_id, center_id)`, V46). Lý do cũ là trung tâm được chia 20%, nhưng phần chia này đã bỏ ở V74. Chủ dự án muốn một ví dùng ở mọi trung tâm.
2. **Phòng thi:** giáo viên phải đặt được thời gian, số câu, điều kiện đạt và số lần thi lại.
   - Phần lớn đã có (`exam_rules`, `exam_draw`, `time_limit_minutes`), nhưng chỉ chạy khi đề có `exam_role`.
   - Chưa có: đạt theo số câu đúng, đảo câu, chọn lúc hiện đáp án, bốc N câu không cần gắn thẻ.
   - Màn của em không báo đạt/không đạt và số lần còn lại. Hai thẻ ở Studio đang ghi chữ cố định.
3. **AI tạo đề:** AI chỉ thêm câu vào đề đã có. AI chưa tạo được đề, luật thi hay ngân hàng câu.
4. **Nhiều con:** `students.email` là duy nhất. Hai con dùng chung một email thành MỘT tài khoản, chung tiến độ, XP và Kim cương. Hiện chưa có tài khoản phụ huynh hay bảng liên kết anh chị em.

Chủ dự án đã chốt bốn điểm:

- Một ví, giới hạn AI tính chung.
- Tài khoản gia đình: một email, chọn hồ sơ con.
- Đạt theo % hoặc theo số câu đúng.
- AI tạo trọn đề.

Thứ tự làm: Kim cương (W), rồi phòng thi (E), rồi AI tạo đề (X), rồi tài khoản gia đình (F).

Mỗi lát làm theo cùng một vòng ([[phase-review-then-full-tests]]):

1. Viết code.
2. Chạy /code-review và sửa hết các điểm tìm được.
3. Chạy toàn bộ test một lần.
4. Chỉ commit khi người dùng bảo, và commit thẳng trên `main`.

**Plan doc:** gộp nội dung này vào `docs/MOOV_APP_GIAI_DOAN_3_PLAN.md` thành mục mới "4.13. Nhóm 12", cập nhật bảng Tiến độ và mục 8 "Cần sếp xác nhận". Không tạo file plan mới ([[single-plan-doc]]). Sửa `AGENTS.md`: mục "Ví AI Credit", "AI cho học sinh", "Luật phòng thi", bảng module `student`/`aicredit`. Migration mới bắt đầu từ V114.


#### W. Ví Kim cương chung (làm trước)

**W1 api, V114**

- Bảng mới `student_ai_balances (student_id PK, balance >= 0, timestamps)`. `student_ai_wallets` giữ nguyên làm lịch sử, như `center_ai_revenue`.
- Thay đổi ở `ai_credit_ledger`:
  - Thêm `scope` (`CENTER` cho dòng cũ, `STUDENT` cho dòng mới).
  - Thêm loại `MERGE`.
  - Thêm chỉ mục duy nhất từng phần `(student_id, idempotency_key) WHERE scope='STUDENT'`.
  - `center_id` giữ NOT NULL, nghĩa mới là "phát sinh ở trung tâm nào".
- Gộp số dư: mỗi ví cũ có số dư > 0 thành một dòng `MERGE`, khoá `ai-merge:<center>`. `balance_after` là tổng cộng dồn theo `center_id`, nên sổ liền mạch. Sau đó `INSERT student_ai_balances` bằng tổng.
- Sửa `aicredit/AiWallets` và `internal/AiWalletService`:
  - Thêm `balance(studentId)`, `lock(studentId)`.
  - Bản cũ `(s, c)` thành `@Deprecated` và gọi sang bản mới.
  - `purchase/charge/refund` giữ tham số `centerId` làm "nơi phát sinh".
  - `history` gộp mọi trung tâm, kèm tên trung tâm qua MỘT câu `CenterLookup`.
- Sửa `ai/internal/AiPipeline`:
  - Khoá chờ: `ai-cd:<student>`.
  - Trần ngày: `ai-day:<student>:<ngày>`, ngày theo setting mới `ai.daily_cap_zone` (seed `Asia/Ho_Chi_Minh`).
  - Khoá trừ và hoàn dùng id dòng `ai_requests`, không dùng `requestId` của client. Nếu dùng `requestId`, cùng một id gửi ở hai trung tâm sẽ đụng chỉ mục duy nhất và trả 500.
  - Trần Buddy theo khoá học giữ nguyên.
- Vẫn giữ theo trung tâm: `ai_requests` và `topup_orders.center_id`.
- Mua vẫn đòi em có khoá ở trung tâm của host (`AiOrderService.requireProfile`). Cổng thanh toán, tiền tệ và thương hiệu theo trung tâm đó.
- Sửa thêm:
  - `AiOrderService.ordersOf` trả đơn của mọi trung tâm.
  - `AiCreditStudentController` trả số dư chung và sổ phụ huynh có nhãn trung tâm.
  - Đổi các chỗ đọc số dư sang `balance(student)`: `HintService`, `PronunciationService`, `CodeDebugService`, `BuddyService`, `AiStudentController.status`.
- Deploy: dừng api, chạy migration, rồi bật lại. Không chạy cuốn chiếu, vì instance cũ còn ghi vào bảng cũ sẽ làm mất Kim cương. Kèm một câu SQL kiểm tổng sau khi gộp.

**W2 web.** Chỉ đổi chữ. `HubTopBar`, `GameHud`, `ParentAi` vẫn dùng endpoint cũ. Sổ phụ huynh hiện thêm cột trung tâm và dòng "Gộp từ <trung tâm>".

**Test:** `AiWalletIT`, `AiIT`, `AiTopupIT`, `StageAiIT`, `ModularityTests`. Ca cần có:

- Gộp hai trung tâm và `balance_after` liền mạch.
- Mua ở A, dùng ở B.
- Trừ song song ở A và B không âm.
- Trần ngày và thời gian chờ dùng chung ở hai trung tâm khác múi giờ.
- Cùng `requestId` ở hai trung tâm không trả 500.
- Đơn tạo trước deploy, trả sau deploy, vào ví mới.


#### E. Phòng thi linh hoạt

**E1 api, V115** (`content` giữ cấu hình, `learning` chấm và mở cửa)

- `exam_rules` cho phép ở MỌI bài học EXAM, kể cả không có vai trò. Đề không có rules thì không giới hạn như hiện nay.
- Thêm vào `ExamConfigService.ExamRuleSet`, `PublishedCourses.ExamRules`, `ExamConfigController.RulesRequest`:
  - `passMode`: `PERCENT` hoặc `CORRECT_COUNT`.
  - `passCount`: số câu đúng tối thiểu.
  - `shuffleQuestions`, `shuffleOptions`: đảo thứ tự câu và đảo lựa chọn MCQ.
  - `showAnswers`: `AFTER_SUBMIT` (mặc định, như hiện nay), `AFTER_PASS`, `AFTER_LAST_ATTEMPT` hoặc `NEVER`.
  - `scoreCounts`: `BEST` (mặc định) hoặc `LAST`.
- Đã có và giữ nguyên: `maxAttempts`, `waitHours`, `minLessonsDone`, `requiresMock`, `time_limit_minutes`.
- `exam_draw` thêm `drawAll: {count}`: bốc N câu ngẫu nhiên từ cả đề, không cần gắn thẻ. Xuất bản kiểm đủ câu (`CoursePublishService`, 409 `EXAM_CONFIG_MISMATCH`). Thêm kiểm `passCount` ≤ số câu bốc.
- "Câu đúng" là bài tập chấm tự động đạt điểm tối đa. `PASSAGE` tính từng câu con. WRITING và SPEAKING không tính.
  - `ExamStore.finalizeAttempt` ghi `result.correctCount` và `gradableCount`.
  - Đạt/không đạt tính lúc đọc theo rules đã chụp trong bản xuất bản: một hàm thuần `ExamPass` dùng chung cho list, state, `CertificateEvidence` và Parent Pulse.
- Đảo câu: thứ tự lưu ở `exam_attempts.activity_ids`, nên mở lại vẫn đúng thứ tự cũ. Đảo lựa chọn MCQ: dùng lại cơ chế xáo trộn của `ActivityDelivery`, có hạt giống theo lần thi.
- `showAnswers`: `ExamService` bỏ phần feedback có đáp án khỏi `ExamState` khi chưa đủ điều kiện hiện.

**E2 web**

- Studio, `ExamRulesPanel` và `ExamComposerScreen`:
  - Bảng luật hiện ở mọi đề.
  - Chọn kiểu đạt: % hay số câu.
  - Ô "bốc N câu ngẫu nhiên".
  - Công tắc đảo câu và đảo lựa chọn; chọn lúc hiện đáp án.
  - Sửa hai thẻ đang ghi chữ cố định "Không giới hạn" và "Sau khi nộp" cho đúng theo luật.
- Phòng thi của em, `ExamScreen` và `hub/ExamsScreen`:
  - Màn vào: số câu là số câu bốc, kèm điều kiện đạt, số lần còn lại và giờ chờ.
  - Kết quả: Đạt hoặc Chưa đạt, số câu đúng trên tổng.
  - Ẩn nút "Thi lại" khi hết lượt; khi phải chờ thì hiện giờ chờ.

**Test:** `ExamRulesIT`, `ExamDrawIT`, `ExamIT`, `CertificateIT`; e2e `exam.spec.ts`, `exam-rules-studio.spec.ts`. Ca cần có:

- Đạt theo số câu.
- `drawAll`.
- Đảo câu giữ nguyên khi mở lại lần thi.
- `NEVER` không lộ đáp án.
- Đề không vai trò vẫn chạy được luật.


#### X. AI tạo trọn đề

**X1 api, V116** (module `ai`, dùng lại `ai_studio_jobs` và worker sẵn có)

- Job mới `kind = 'EXAM'`, endpoint `POST /api/admin/ai/exam` (TEACHER). Đầu vào gồm:
  - chủ đề hoặc file;
  - khoá và chương đích;
  - số câu mỗi lần thi;
  - hệ số ngân hàng câu (2 hoặc 3);
  - tỉ lệ dễ, vừa, khó;
  - các loại câu;
  - giờ thi, điều kiện đạt, số lần thi.
- Runner gọi `activities/generate` cho từng câu với `lesson_kind = EXAM`, kèm độ khó trong chỉ dẫn. Kết quả dựng bằng `StudioDrafts`:
  - MỘT bài học EXAM, nháp;
  - `exam_draw.tags` theo độ khó cùng các luật bốc;
  - `exam_rules`.
  - Tất cả trong một transaction, như `CourseBuilder`.
- Tạo cả khoá bằng AI (`StudioCourseService`): thêm tuỳ chọn "bài kiểm tra cuối mỗi chương". Mỗi chương có thêm một bài học EXAM, vai trò `CHECKPOINT`, câu hỏi lấy từ nội dung của chương.
- Hạn mức: tính vào `ai.studio_course_jobs_per_day`.
- Phụ thuộc ai-service: nhờ thêm trường `difficulty` cho `activities/generate`. Khi chưa có thì chỉ ghi độ khó vào chỉ dẫn. Ghi việc này vào plan mục 7.

**X2 web:** nút "AI tạo đề thi" ở `ExamComposerScreen` và ở danh sách bài học (form mới, dùng lại `CourseJobPanel` để xem tiến độ), cùng ô "bài kiểm tra cuối chương" ở `AiCourseScreen`.

**Test:** `StudioExamIT` (cổng `fake`) và e2e `ai-exam.spec.ts`.


#### F. Tài khoản gia đình

Mô hình (module `student` sở hữu): bảng `family_accounts` giữ email đăng nhập và PIN. Mỗi con vẫn là một dòng `students` (có `family_id`, `display_name_enc` mã hoá, `avatar` chọn từ bộ có sẵn), không email riêng. Phiên đăng nhập vẫn cấp cho `student_id` của con, nên mọi code đang dùng `student_id` (khoá học, XP, thi, dự án, Kim cương) không đổi.

| Lát | Việc |
|---|---|
| F0, V117 | `family_accounts` và `family_sessions`. Tạo gia đình cho mọi tài khoản có email; tài khoản cũ thành con đầu (bytes email chép sang, cùng ngữ cảnh mã hoá). OTP đi qua `family_accounts`. Gia đình một con thì tự chọn con đó: hành vi không đổi. |
| F1 | `/otp/verify` đặt cookie `moov_fs` và trả danh sách hồ sơ. `POST /api/student/auth/profiles/{id}/select` cấp `moov_at/rt` của con; con không thuộc gia đình thì 404. Web có màn chọn con sau OTP, kèm đổi con ở menu Em. |
| F2 | PIN theo gia đình; PIN cũ chép sang. Đổi con: không cần PIN trong `family.pick_without_pin_minutes` sau OTP, sau đó phải nhập PIN. `ParentMode.requireUnlocked` giữ chữ ký, kiểm cùng gia đình. |
| F3 | Thêm và xoá con trong chế độ phụ huynh. Trần `family.max_children`. Tên con qua `FreeTextPolicy`, không chứa liên hệ. |
| F4 | "Máy riêng của con": xoá `moov_fs` trên máy đó, nên con không tự đổi sang anh chị em. |
| F5 | Gắn tài khoản email riêng sẵn có của anh chị em vào gia đình. Cần OTP của cả hai email. Chỉ gắn, không gộp tiến độ. |
| F6 | Mọi email (báo cáo tuần, nhắc hết hạn, link trả Kim cương, OTP của PIN) gửi tới email gia đình. Một lần phát hành sau đó: V118 xoá `students.email_*` đã chuyển sang gia đình. |

**Quyền riêng tư:**

- Tên con mã hoá AES-GCM, chỉ trả cho chính gia đình đó.
- Không gửi tên con tới giáo viên, AI hay log. Bảng xếp hạng vẫn dùng biệt danh.
- Mỗi con vẫn có thiết bị riêng (tối đa 2, một máy học một lúc). Hai con dùng chung một máy tính bảng thì mỗi con tốn một chỗ thiết bị của mình.

**Test:** `StudentAuthIT`, `ParentModeIT`, `ActivationIT`, `StudentDeviceIT`, `WeeklyReportJobIT`, `ModularityTests`; e2e `family-profiles.spec.ts`. Ca cần có:

- Hai lần OTP cùng lúc chỉ tạo một gia đình.
- Con của gia đình khác trả 404.
- Thêm con song song không vượt trần.
- Tên con không xuất hiện ở API giáo viên.


#### Chủ dự án đã chốt (12/12, ghi ở mục 8 điểm 17)

1. Số lượt đọc to/dịch của Sân khấu Khối (`stage_ai.per_minute`, `per_day`): tính theo HỌC SINH, chung mọi trung tâm (cùng `ai.daily_cap_zone`), vì giữ theo trung tâm thì em nhân hạn mức bằng cách đổi trung tâm. Bộ đếm vẫn RIÊNG với trần gợi ý `ai.daily_cap`. Giữ như code hiện tại.
2. Em có khoá ở cả trung tâm VN và trung tâm nước ngoài: phụ huynh được CHỌN giá VND (VNPAY) hay USD (PayPal) khi nạp Kim cương.
3. Học thử miễn phí: một lần MỖI CON (trước là một lần mỗi email). Đã làm ở V118.
4. Giáo viên chỉ thấy biệt danh của con, không thấy tên thật.
5. `family.max_children` = 5 và `family.pick_without_pin_minutes` = 10 (đúng giá trị V117 đã seed).

#### Ý tưởng nâng cấp (đề xuất, ngoài yêu cầu)

- **Kim cương:**
  - Phụ huynh đặt trần Kim cương mỗi tuần cho từng con.
  - Chuyển Kim cương giữa các con trong cùng gia đình (cần PIN).
  - Thưởng Kim cương khi con thi đạt đề `CERT`.
- **Phòng thi:**
  - Khung giờ mở và đóng đề (thi theo lịch lớp).
  - "Sổ câu sai" để em ôn lại câu đã sai.
  - Thống kê từng câu cho giáo viên (tỉ lệ đúng, câu gây nhiễu).
  - Ghi số lần rời tab cho người chấm xem (plan Nhóm 11 đã nêu, chưa làm).
- **Gia đình:**
  - Một màn tổng quan cho tất cả các con.
  - Parent Pulse gộp các con vào một thư.
  - Giảm giá từ con thứ hai (Nhóm 11 mục 4 đã nêu).
  - Mua khoá ở `/buy` chọn luôn con nhận mã: mã tự kích hoạt cho con đó, giống luồng nâng cấp.

#### Kiểm tra cuối mỗi lát

```bash
cd api && bash ./gradlew test
cd web && npm run lint && npm run typecheck && npm run build
cd web && npm run e2e   # DB dev, api bootRun, APP_DOMAIN=app.localhost npm run dev
```

Kiểm tay trên dev:

- W: mua Kim cương ở trung tâm A, dùng gợi ý ở trung tâm B. Số dư trên `HubTopBar` khớp ở cả hai host.
- E: soạn đề "đúng 7/10 câu, 2 lần, chờ 1 giờ" và thi đủ ba lần.
- X: AI (`fake`) tạo đề 10 câu từ ngân hàng 30 câu.
- F: một email, hai con, đổi con bằng PIN. Tiến độ của hai con tách nhau.

Trước khi deploy W lên prod: hỏi người dùng, chạy câu SQL kiểm tổng Kim cương trước và sau migration.

## 5. Lát cuối — Đóng project

- Chạy toàn bộ: test api, e2e, lint, typecheck, build.
- k6 trên VM giống prod, có cả SSE (N em đấu cùng lúc).
- Chạy `/security-review` và rà mô hình đe doạ cho ba chỗ mới: SSE, bộ chạy mã trong iframe sandbox, web push.
- Cập nhật `AGENTS.md` và `infra/README.md`.
- Viết sổ tay vận hành: deploy tay, backup và khôi phục, xoay khoá, bật tắt AI.
- Đóng bảng Tiến độ của cả ba plan.
- Liệt kê mọi quyết định của sếp còn treo, kèm giá trị mặc định đang chạy.

## 6. Module mới và chỗ đặt

| Module | Sở hữu thêm | Phụ thuộc thêm |
|---|---|---|
| `arena` (mới) | `arena_seasons`, `arena_topics`, `arena_questions`, `arena_matches`, `arena_match_players`, `arena_ratings`, `arena_challenges` | `student`, `learning` (`EnergyGrants`, `StudyGate`, biệt danh), `center`, `platform`, `notification` |
| `learning` | `referrals`, `activity_records`; API công khai mới `EnergyGrants` | không |
| `workshop` (mới) | `app_projects`, mã chạy thử | `content`, `learning`, `student`, `platform` |
| `content` | loại bài `CODE_GRID`, `CODE_TEXT`, `APP_BUILDER`, `PASSAGE`; `GridRunner`; `lessons.section_minutes`, `lessons.score_scale`, `courses.audience` | không |
| `notification` | `push_subscriptions`, `push_outbox` | không |
| `ai` | Job `CODE_DEBUG` | không |
| `shared` | `realtime.SseHub`; tra tên miền riêng trong `tenant` (C5) | không |
| `content` (Nhóm 6b) | `course_templates`, `lessons.plan`, cột nguồn và chia sẻ của `media_assets` | không |
| `center` (Nhóm 6b) | `center_domains`, cột thương hiệu mới của `centers` | không |
| `learning` (Nhóm 6b) | `shop_items.required_level`, `student_collectibles` | không |

`ModularityTests` phải xanh sau mỗi lát. Không module cũ nào được phụ thuộc `arena` hay `workshop`.

## 7. Phụ thuộc ai-service (bên làm AI)

1. **Chấm phát âm.** Hợp đồng ở plan GĐ2 mục 6.1. Thiếu endpoint này thì luyện nói ở prod không chạy. Khi bên AI chốt đường dẫn thật thì sửa `HttpAiGateway`.
2. **Tìm lỗi mã:** `POST /api/moov-app/code/debug`.
   - Vào: `{language, code, error, task, failedTests}`; `failedTests` là tối đa 5 test không ẩn em đang trượt `{input, expected, actual}` (rỗng nếu chưa có; không bao giờ có test ẩn).
   - Ra: `{explanation, line}`.
3. **Gợi ý cho bài dự án (Nhóm 10, H1):** cùng `POST /api/moov-app/activities/hint`, thêm ba loại `APP_BUILDER`, `BLOCK_STAGE`, `BLOCK_JR`.
   - Vào: `activity.content` chỉ có `{prompt, rubric}` (không có dự án mẫu hay lời giải thích); `student_answer` là `{project: {blocks, sprites?, pages?, opcodes?, componentTypes?, events?, checks: [{kind, name, ok}]}}` (tóm tắt khối và tiêu chí đạt hay chưa; không có file dự án, tên nhân vật hay chữ em gõ).
   - Ra: `{hint}` như các loại khác: gợi ý từng bậc để đạt tiêu chí còn thiếu (ví dụ "thêm khối Khi bấm cờ xanh trước khối di chuyển"), không làm hộ.
   - Chưa có thì giữ `ai.project_hint_enabled` tắt (mặc định, V93): app ẩn khung gợi ý ở bài dự án; phần tất định vẫn chạy.
4. **Không bắt buộc:** chấm Writing IELTS; dịch fr, ja, ko; dịch tên chương và bài học.

Endpoint nào chưa có thì tắt đúng tính năng đó bằng cờ ở G0b. Các tính năng khác vẫn chạy.

## 8. Cần sếp xác nhận

Các điểm dưới đây không chặn việc code. Dev làm theo mặc định đã ghi, sếp đổi được sau.

1. **Luật trận Đấu trường:**
   - Hai em trả lời cùng lúc, hoạt hình vẽ thành lượt.
   - 10 câu, mỗi câu 10 giây.
   - Đối thủ cùng trung tâm, cùng dải hạng.
   - Không có đối thủ máy.
   - Nhóm 4 bắt đầu khi có từ 2 em sau giờ chờ.
2. **Chỗ Figma tự mâu thuẫn:**
   - "bạn cùng lớp" (V0-07) hay "cùng trung tâm" (V2-10): chọn cùng trung tâm.
   - Bậc trên Bạc II là "Vàng" (V2-10) hay "Bạc I" (V2-13): chọn mỗi bậc chia I đến III.
   - Hạng theo mùa hay bảng theo tuần: làm cả hai.
3. **Đấu trường và thách đấu:**
   - Năng lượng từ Đấu trường có trần mỗi ngày.
   - Mã thách đấu sống 10 phút.
4. **Mời bạn:**
   - Mỗi bên nhận +100 năng lượng khi bạn học xong bài học đầu tiên.
   - Có trần số lượt mời mỗi tháng.
5. **Lập trình Robot:**
   - Màn chơi cho điểm và XP như bài thường. KHÔNG cộng "+40 năng lượng" như V2-15.
   - Tên ô và khối theo V6-07. Số khối tối đa do giáo viên đặt (V6-07 ghi 8, V2-14 ghi 12).
   - Kỷ lục tính theo trung tâm, không theo lớp.
6. **Xưởng App:**
   - Em không tải ảnh hay âm thanh lên.
   - Chạy thử trên máy khác phải đăng nhập cùng tài khoản.
   - Dự án là riêng tư; chỉ giáo viên xem được.
7. **Python/JS:**
   - Chấm theo đầu ra; mã chạy trên máy của em.
   - AI Code Debugger trừ AI Credit.
8. **IELTS/TOEIC:**
   - Bảng quy đổi điểm do đội nội dung cung cấp.
   - Writing do giáo viên chấm.
   - Speaking chỉ có điểm phát âm, không quy ra band.
9. **Chế độ người lớn:** chọn theo khoá học. Em có cả khoá trẻ em và khoá người lớn thì hiện giao diện trẻ em.
10. **FR/JA/KO:** chỉ dịch giao diện. AI dịch nháp, người bản ngữ duyệt.
11. **Offline:** bài học nằm trên máy tới khi đăng xuất.
12. **Thông báo đẩy:** em tự chọn bật. Không có tên giáo viên trong thông báo.
13. **Thách đấu bằng mã là trận giao hữu:** không đổi điểm hạng, không thưởng năng lượng, không vào bảng tuần (hai tài khoản quen nhau sẽ cày thưởng qua lại). Trận ghép từ hàng chờ vẫn tính.
14. **Mời bạn:** thưởng cho cả hai chỉ khi bạn học xong bài học đầu tiên; chỉ mời được bạn chưa học gì ở trung tâm đó; mỗi bạn dùng một mã; trần 10 lượt mời mỗi tháng mỗi người (`referral.max_per_month`); hai người không mời lẫn nhau. Thưởng mời bạn không tính vào trần năng lượng mỗi ngày của Đấu trường.

15. **Nhóm 6b (30/11), mặc định đang chờ xác nhận:**
    - `min_topup.credits` đang là 0 (không bắt nạp tối thiểu) trong khi trang giá ghi "tối thiểu 50 USD/tháng".
    - Gói nạp giữ [50, 100, 200, 500, 1000] credit, ở Việt Nam là 1,25 tới 25 triệu đồng mỗi đơn.
    - Cấp mở từng món đồ ở cửa hàng (C6 ghi mức cụ thể).

16. **Nhóm 9 (7/12), mặc định đang chờ xác nhận:**
    - App em chia sẻ bằng link (`LINK`) vẫn chạy khi khoá hết hạn (là thành quả của em); app `SELF` theo quyền học.
    - Ảnh thế giới trung tâm tải lên nằm ở URL công khai không hết hạn (để cache, chạy offline); trình soạn nhắc "không dùng ảnh có học sinh".
    - Sân khấu Khối chỉ cho extension pen và music.
    - Tên "Sân khấu Khối" là tạm.

17. **Nhóm 12 (12/12), đã chốt:**
    - Kim cương dùng một ví chung mỗi em; số lượt đọc to/dịch của Sân khấu Khối tính theo học sinh, chung mọi trung tâm.
    - Em có khoá ở cả trung tâm VN và nước ngoài thì phụ huynh chọn giá VND hay USD khi nạp (đã làm 12/12 cho mua ngay trong chế độ phụ huynh; link trả tiền của con vẫn theo nước trung tâm).
    - Học thử miễn phí một lần mỗi con (đã làm 12/12, V118).
    - Giáo viên chỉ thấy biệt danh của con.
    - `family.max_children` = 5, `family.pick_without_pin_minutes` = 10.

Còn 27 điểm mặc định chưa ai xác nhận: GĐ1 mục 2 và GĐ2 mục 8. Lát cuối liệt kê lại.

## 9. Việc bên kinh doanh và bên ngoài

1. **Go-live:**
   - Merchant VNPAY thật.
   - DNS cho SPF, DKIM, DMARC.
   - Luật sư duyệt Điều khoản và Chính sách bản 2.
   - Cất khoá ngoài VM.
   - Chọn cỡ VM.
2. **Đội nội dung:**
   - 2 khoá kho Moov.
   - Khoá lập trình Robot 18 màn.
   - Các bộ câu Đấu trường.
   - Đề IELTS/TOEIC tự viết, kèm bảng quy đổi.
   - Khoá mẫu cho người lớn.
3. **Bên AI:** các endpoint ở mục 7, kèm chi phí mỗi lượt gọi.
4. **Dịch giả:** FR, JA, KO.
5. **Thiết kế:** frame cho các màn chưa có (danh sách ở mục 2).
6. **Pilot:** 5 trung tâm và UAT.
7. **Nhóm 6b:** khoá Pixabay API (`MOOVAPP_PIXABAY_KEY`, miễn phí); một tên miền thử cho C5; duyệt mockup mỗi lát và ảnh các phòng lâu đài.
8. **Nhóm 9:** công bố mã nguồn bản TurboWarp đã sửa (nghĩa vụ GPL-3); duyệt mockup trình soạn thế giới.

## 10. Kiểm tra

**Mỗi lát api:**
- `cd api && bash ./gradlew test` (toàn bộ, gồm `ModularityTests`).
- Test "trung tâm A không đọc, không sửa được dữ liệu của B".
- `QueryCounter` cho mọi danh sách mới.
- Test song song bằng thread thật cho mọi sổ năng lượng mới và cho trận đấu.
- `LearningIT` gài chuỗi "secret" vào:
  - Lời giải mẫu của `CODE_GRID`.
  - Đầu ra ẩn của `CODE_TEXT`.
  - Đáp án của `PASSAGE`.
  - Đáp án Đấu trường trước khi câu hết giờ.

**Mỗi lát UI:**
- `cd web && npm run lint && npm run typecheck && npm run build`.
- `npm run e2e`. Cần chạy sẵn DB dev, api bootRun và `APP_DOMAIN=app.localhost npm run dev`.
  - Mỗi màn có spec mới.
  - Đấu trường chạy hai browser context.
- Chụp màn 1440 và 390 để so với frame.

**Ca bắt buộc:**
- Hai bộ chạy lưới (Java và TS) cho cùng kết quả trên mọi ca mẫu.
- SSE đi qua Caddy không bị nén. Kết nối lại nhận ảnh chụp mới nhất.
- Trang `/runner` không đọc được cookie và không gọi được `/api`.
- Offline: tải lại trang không mất câu trả lời. Đăng xuất xoá IndexedDB.
- Push: endpoint trả 410 thì đăng ký bị xoá.
- IELTS: hết giờ một phần thì phần đó khoá.

**Sau mỗi nhóm, trên prod (hỏi trước khi deploy):** backup, deploy, chạy thử luồng của nhóm.

**Đóng project:** chạy tay trọn hai luồng.
- Học sinh: kích hoạt mã → học → Đấu trường → lập trình Robot → đề IELTS → mất mạng rồi có mạng lại.
- Phụ huynh: phụ huynh nạp Kim cương → em dùng gợi ý và AI tìm lỗi → phụ huynh xem nhật ký. Moov giữ 100% tiền nạp (Nhóm 6b, C1: bỏ chia 20% cho trung tâm).
