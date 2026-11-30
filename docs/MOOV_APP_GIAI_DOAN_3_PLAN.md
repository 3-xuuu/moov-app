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
**Cập nhật:** 2026-11-28 (chủ dự án duyệt plan).

Đọc text các frame từ `docs/design/v3/*.html`, không đọc qua Figma MCP (gói Starter khoảng 20 lượt đọc mỗi tháng). Chỉ dùng MCP cho frame cần so hình.

---

## Tiến độ

Chỉ ghi việc đã xong và đã kiểm tra. Cập nhật mục này mỗi khi xong một lát.

**Đang ở:** 29/11. Lát 0: G0b và phần dev của G0f xong (commit `af7bce2`). Nhóm 1 (Đấu trường): B22, B23, U13, U14 và A10 xong. Nhóm 2 (lập trình Robot): B24, U15, A11 xong. Nhóm 3 (đề IELTS/TOEIC): B25, U16, A12 xong. Nhóm 4: U17 (offline), B26 và U18 (web push) xong. Nhóm 5: B27, U19, A13 (lập trình bằng chữ, AI Code Debugger) xong. Nhóm 6: B28, U20, A14 (Xưởng App) xong. Tất cả đã review và commit. Chưa push, chưa deploy.
- Prod vẫn chạy `2a46ae4` (26/11). Prod chưa có B19b, B21, U7–A9 và các migration từ V55 tới V62.
- G0b xong 29/11 (V60): ba công tắc `ai.hint_enabled` (mặc định bật), `ai.pronunciation_enabled` và `ai.code_debug_enabled` (mặc định tắt). `AiPipeline` bước 1 xét công tắc của đúng tính năng; `GET /api/student/ai/status` có thêm `hintEnabled`, `pronunciationEnabled`; nhiệm vụ luyện nói ẩn khi chấm phát âm tắt; màn Cài đặt Moov admin có nhóm "Công tắc AI". Kiểm tra: `AiIT`, `SettingValidatorTest`, `SettingsAndAuditIT`, `EnergyQuestsIT`, `ModularityTests` xanh; lint, typecheck, e2e `ai`, `speaking`, `moov-admin` 28/28. `ai.code_debug_enabled` chưa có tính năng nào dùng, B27 sẽ dùng.
- G0f xong phần dev 29/11 (V61), trừ việc của chủ dự án (gỡ site tạm trên Vercel):
  - `StudyDaysPurger` (03:00 mỗi ngày, advisory lock), setting `learning.study_days_keep_days` = 730 (tối thiểu 730), kèm chỉ mục `ix_study_days_day`. Hệ quả: độ đúng theo bài học ở màn phụ huynh chỉ tính trong 730 ngày gần nhất.
  - `WeeklyXpPurger` giữ advisory lock.
  - Nhãn "Sắp ra mắt" cũ ở trang công khai đã bỏ: PayPal, AI sinh bài, AI Credit, rương chặng, và cả gửi mã qua email, báo cáo, bảng xếp hạng, nạp VNPAY, Kho Moov (đều đã có màn quản trị). VietQR và Stripe vẫn "sắp có".
  - Tài liệu: `AGENTS.md` (chuyển bài sang module khác, hai purger), `infra/README.md` (cỡ VM, DNS không còn CNAME Vercel), plan GĐ1 dòng 98.
  - Kiểm tra: `StudyDaysPurgerIT`, `WeeklyXpPurgerIT`, `SettingValidatorTest`, `SettingsAndAuditIT`, `ModularityTests` xanh; lint, typecheck, e2e `public-site` 36/36.
- Lưu ý khi deploy (G0a): trang công khai giờ nói AI Credit "chấm phát âm, AI gợi ý" và PayPal như đang dùng được. Trên prod `ai.enabled` và `moovapp.ai.mode` vẫn tắt, chấm phát âm tắt theo G0b, PayPal chưa có khoá live. Bật AI và PayPal (G0d) trước hoặc cùng lúc deploy, hoặc sửa chữ.
- Review sửa thêm: màn Cài đặt chỉ gửi công tắc AI vừa đổi (không ghi đè công tắc admin khác vừa đổi); `AiPipeline` bước 8 trả credit và hạn mức khi lỗi nghiệp vụ; `status()` đọc công tắc tổng một lần; sàn của `learning.study_days_keep_days` là 730; chữ trang giá bỏ "chấm phát âm" (đang tắt). Kiểm lại: api 1185 test trước khi sửa, sau đó 8 lớp test liên quan xanh; e2e `moov-admin`, `ai`, `speaking`, `public-site` 64/64.
- B22 xong 29/11 (V62), đã qua `/code-review` (high, 10 phát hiện: 8 sửa, 2 ghi nhận), đã commit, chưa push:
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
- Tiếp theo: Nhóm 6b (C1 đến C7, chủ dự án yêu cầu 30/11, mục 4.7), rồi B29 và U21 (giao diện FR, JA, KO), B30 và U22 (giao diện người lớn). G0a cần chủ dự án duyệt giờ deploy.

| Lát | Nội dung | Trạng thái |
|---|---|---|
| Lát 0 | Go-live GĐ2: deploy, bật tắt từng tính năng AI, backup và giám sát, thanh toán và email thật, máy thật, dọn | Đang làm: G0b xong (29/11) |
| B22 | Nền SSE, lõi Đấu trường | Xong 29/11, đã review và sửa, chưa push |
| B23 | Thách đấu bằng mã, mời bạn | Xong 29/11, đã review và sửa, đã commit, chưa push |
| U13 | Giao diện Đấu trường: sảnh, ghép trận, trong trận, kết quả (V2-10 đến V2-13) | Xong 29/11, đã review và sửa, đã commit, chưa push |
| U14 | Giao diện thách đấu bằng mã, mời bạn (V2-18), `/moi/<mã>`, huy hiệu, gỡ nhãn "Sắp ra mắt" | Xong 29/11, đã review và sửa, đã commit, chưa push |
| A10 | Moov admin: mùa, chủ đề, bộ câu Đấu trường | Xong 29/11, đã review và sửa, đã commit, chưa push (chưa có frame Figma) |
| B24 | Loại bài `CODE_GRID` (lập trình Robot) | Xong 29/11, đã review và sửa, đã commit, chưa push |
| U15 | Player khối lệnh (Blockly) | Xong 29/11, đã review và sửa, đã commit, chưa push |
| A11 | Studio soạn màn chơi (V6-07) | Xong 29/11, đã review và sửa, đã commit, chưa push |
| B25 | `PASSAGE`, giờ theo phần, thang điểm IELTS/TOEIC, chấm Writing | Xong 29/11, đã review và sửa, đã commit, chưa push |
| U16 | Sảnh thi, phòng thi theo phần, kết quả band | Xong 29/11, đã review và sửa, đã commit, chưa push |
| A12 | Soạn đề IELTS/TOEIC, chấm Writing | Xong 29/11, đã review và sửa, đã commit, chưa push |
| U17 | Offline: hàng đợi bền, bài giữ trên máy | Xong 29/11, đã review và sửa, đã commit, chưa push |
| B26, U18 | Web push: đăng ký, hàng đợi, VAPID bằng JDK, nút Bật thông báo | Xong 29/11, đã review và sửa, đã commit, chưa push |
| B27 | `CODE_TEXT` (Python/JS), AI Code Debugger | Xong 29/11, đã review và sửa, đã commit, chưa push |
| U19 | Bộ chạy mã trong iframe sandbox | Xong 29/11, đã review và sửa, đã commit, chưa push |
| A13 | Studio soạn bài Python/JS | Xong 29/11, đã review và sửa, đã commit, chưa push |
| B28 | `APP_BUILDER`, dự án, chạy thử trên máy khác | Xong 30/11, đã review và sửa, đã commit, chưa push |
| U20 | Xưởng App: thiết kế, khối, bộ chạy | Xong 30/11, đã review và sửa, đã commit, chưa push |
| A14 | Studio soạn dự án mẫu và rubric | Xong 30/11, đã review và sửa, đã commit, chưa push |
| C1 | Đăng ký theo quốc gia (ngôn ngữ, cách thanh toán), giá credit mới, thời hạn mã 1/3/6/9/12 tháng | Chưa làm |
| C2 | Mẫu khoá thay Kho Moov, AI điền theo mẫu, danh sách "Bắt đầu" | Chưa làm |
| C3 | Thư viện ảnh: kho ảnh chung Moov và Pixabay | Chưa làm |
| C4 | Thương hiệu mở rộng (màu thương hiệu có tác dụng ở app học sinh) | Chưa làm |
| C5 | Tên miền riêng của trung tâm | Chưa làm |
| C6 | App học sinh khớp Figma: HUD, màn game nền navy, Kim cương, XP và cấp, avatar, Luyện nói và Luyện viết | Chưa làm |
| C7 | Bản đồ lâu đài theo phòng trên điện thoại, nhân vật mặc đồ, đồ sưu tầm | Chưa làm |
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
4. **Vẫn hoãn:** Stripe và VietQR. **Không làm:** rương mua bằng năng lượng (tab "Rương" của V2-04).
5. **Mức offline:** câu trả lời chưa gửi nằm trong hàng đợi bền (IndexedDB), máy giữ bài đang mở và bài kế tiếp. Đăng xuất thì xoá hết. Ảnh và audio vẫn đi qua URL ký.

**Ngoài project:** các mục sau có trong spec nhưng không giai đoạn nào nhận, nên không làm:
- Spec §4: các nhóm Business, Skills, Gym & Sports.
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
- Thương hiệu: màu phụ, màu nền, kiểu bo góc, font, ảnh bìa, lời chào, linh vật, công tắc ẩn "Chạy trên Moov App".
- Tên miền riêng là địa chỉ chính (email, QR mới, link chia sẻ); `<slug>.app.moovpark.com` vẫn chạy cho thẻ đã in và app đã cài.
- XP: cấp mở khoá đồ, danh hiệu theo cấp, avatar có Lv và vòng tiến độ, chúc mừng khi lên cấp. "AI Credit" đổi tên thành "Kim cương" ở mọi chữ người dùng thấy.
- Khớp Figma trọn: màn game nền navy, thanh HUD ô icon 3D (V2-01), Luyện nói và Luyện viết có màn riêng; thanh trên chỉ có logo trung tâm (bỏ chevron chọn trung tâm của V1-01, chọn trung tâm chỉ còn ở menu Em).
- Bản đồ điện thoại: cảnh lâu đài theo phòng; làm bộ máy và trọn Lâu Đài Cổ Tích bằng ảnh AI trước, 7 thế giới còn lại giữ bản đồ cũ có thêm trang trí và nhân vật.
- Làm thêm: danh sách "Bắt đầu" cho trung tâm mới, bé xin kim cương qua QR hay Zalo, đồ sưu tầm giấu trong phòng, AI điền bài theo mẫu.

**Lỗi tìm thấy lúc lập plan, sửa trong nhóm này:** màu thương hiệu không có tác dụng ở app học sinh (`.kid-scope` đè `--accent*`); theme mua ở cửa hàng không đổi gì; form đăng ký không gửi quốc gia nên mọi trung tâm đăng ký qua web là VN; ngôn ngữ app học sinh theo trình duyệt chứ không theo trung tâm; giá seed là placeholder (1.000đ, 0,05 USD mỗi credit) lệch trang giá; khung avatar không hiện ở thanh trên; màn xong bài hiện "+XP" bằng icon năng lượng.

**C1. Đăng ký theo quốc gia, giá credit, thời hạn mã**
- Đăng ký: bỏ ô địa chỉ app và ô ngôn ngữ; chọn quốc gia (bắt buộc). Slug tự sinh từ tên trung tâm ở api (bỏ dấu, 3 đến 30 ký tự, tránh từ cấm, trùng thì thêm hậu tố). Ngôn ngữ theo nước (VN vi; FR, BE, CH, LU, MC fr; JP ja; KR ko; còn lại en), ngôn ngữ app chưa có thì en; đặt cho trung tâm và tài khoản chủ. Quốc gia quyết định VNPAY hay PayPal.
- App học sinh: ngôn ngữ theo cookie em tự chọn, rồi theo trung tâm, rồi tiếng Việt. Trung tâm đổi được ngôn ngữ app và nước thanh toán ở màn Thương hiệu.
- V74: `topup.vnd_per_credit` 25000, `topup.usd_cents_per_credit` 100; thời hạn mã thêm 1 và 9 tháng (CHECK, `code.credit_cost`, validator, DTO, form, màn Cài đặt Moov).

**C2. Mẫu khoá thay Kho Moov**
- `course_templates` (module `content`): khung theo cùng hình dàn bài AI (`CourseOutlines` chuyển sang API công khai của `content`). Moov admin soạn, xuất bản, ẩn mẫu; lấy khung từ khoá của trung tâm MOOV để chuyển khoá kho cũ sang mẫu.
- Trung tâm: màn "Mẫu khoá học" thay "Kho Moov"; "Dùng mẫu này" dựng khoá nháp (chương, bài học, gợi ý ở `lessons.plan`, chỉ Studio thấy, không vào snapshot); "Nhờ AI soạn theo mẫu" tạo job `COURSE` thẳng từ khung (chỉ khi AI bật).
- Thẻ "Bắt đầu" ở Tổng quan (có khoá, đã xuất bản, có logo, đã nạp, đã tạo mã, đã chia sẻ link).

**C3. Thư viện ảnh**
- Kho ảnh chung: ảnh của trung tâm MOOV được đánh dấu chia sẻ; trung tâm khác bấm dùng thì ảnh được CHÉP vào kho của mình (tính quota). `FileStorage.copyPrivate`.
- Pixabay: api giữ khoá, tìm có `safesearch`, cache 24 giờ; nhập ảnh thì server tải từ host Pixabay (danh sách cho phép) qua đường upload sẵn có. Không có khoá thì ẩn tab.
- Picker ba tab: Của trung tâm, Kho ảnh Moov, Pixabay.

**C4. Thương hiệu mở rộng**
- Cột mới ở `centers`: màu phụ, màu nền, kiểu bo góc, font (5 font có tiếng Việt), ảnh bìa, lời chào, linh vật, ẩn chữ Moov. App học sinh dùng thật các giá trị này (sửa lỗi màu), manifest theo màu thương hiệu, màn Thương hiệu có xem trước trên khung điện thoại.

**C5. Tên miền riêng**
- `center_domains` (module `center`): xác minh bằng DNS (TXT và bản ghi trỏ về IP của VM), không gọi HTTP tới host người dùng nhập. Caddy cấp chứng chỉ theo yêu cầu (`on_demand_tls`, `ask` chỉ nhận tên miền đã xác minh). Tenant, kiểm Origin, cookie (không `Domain` trên tên miền riêng), link gửi học sinh theo tên miền chính. `/admin` trên tên miền riêng chuyển về subdomain. Sửa luôn `PlatformOnlyFilter` (chỉ cho khu Moov admin trên host Moov). HSTS trên tên miền riêng không có `includeSubDomains`.

**C6. App học sinh khớp Figma**
- Đối chiếu trước (dựng frame, chụp app, lập bảng khác biệt). Màn học nền sáng theo V1-01; màn game (Nhiệm vụ, Xếp hạng, Hồ sơ, Cửa hàng, Sổ tay, Thông báo) nền navy theo V2, laptop có HUD ô icon 3D; điện thoại theo V3. Theme đã mua đổi nền màn game.
- Luyện nói, Luyện viết: `GET /api/student/practice?type=SPEAKING|WRITING` (Luyện viết là đề có phần Viết).
- Kim cương: đổi tên mọi chữ người dùng thấy (code, mã lỗi giữ nguyên); nút "+" mở "Xin bố mẹ" (chia sẻ, QR) hoặc gói Kim cương ở chế độ phụ huynh.
- XP: `shop_items.required_level`, danh hiệu theo cấp, avatar Lv và vòng tiến độ, hộp lên cấp, khung avatar ở mọi cỡ.

**C7. Bản đồ lâu đài theo phòng**
- Bộ máy cảnh theo phòng (mỗi chặng một phòng, phòng cuối là đích, cuộn dọc từ cổng lên tháp, phòng chưa mở có sương, nhân vật mặc đồ đi giữa các bài, đồ vật chuyển động và có tiếng khi chạm, chỉ CSS, tôn trọng giảm chuyển động). Lâu Đài Cổ Tích làm trọn bằng ảnh AI (chủ dự án duyệt từng phòng); danh sách phòng và prompt của 7 thế giới còn lại ở `docs/design/worlds/rooms.md`.
- Đồ sưu tầm: `student_collectibles` (module `learning`), mỗi phòng một món, album ở Hồ sơ, không thưởng năng lượng.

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
   - Vào: `{language, code, error, task}`.
   - Ra: `{explanation, line}`.
3. **Không bắt buộc:** chấm Writing IELTS; dịch fr, ja, ko; dịch tên chương và bài học.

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
- Phụ huynh và trung tâm: phụ huynh nạp AI Credit → em dùng gợi ý và AI tìm lỗi → phụ huynh xem nhật ký → trung tâm nhận 20% → trung tâm đổi sang credit.
