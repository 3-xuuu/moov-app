# Moov App — Kế hoạch triển khai Giai đoạn 1

**Phạm vi:** Template English và STEAM. Chỉ phần mềm. Phần AI do bạn AI làm riêng.
**Nguồn:** sếp chốt 26 câu trong "Moov App Technical & Business Specification Masterplan" (trang 3–4). Câu hỏi gốc ở `docs/MOOV_APP_GIAI_DOAN_1_CAU_HOI.md`. Spec gốc ở `docs/MoovApp_Technical_Business_Spec.docx`.
**Người làm:** 1 dev + AI agent.
**Mốc:** pilot 5 trung tâm Việt Nam cuối tháng 12/2026.
**Cập nhật:** 2026-11-19 (code giai đoạn 1 xong và đã đẩy lên origin: api B1–B10, trang công khai, app học sinh U1–U6, quản trị A0–A6; prod chạy từ 19/11; còn việc chặn pilot và tuần 7–8). Giai đoạn 2 có plan riêng: `docs/MOOV_APP_GIAI_DOAN_2_PLAN.md`. 19/11 học sinh chuyển sang chỉ đăng nhập bằng email (plan GĐ2, Lát 0).

Mốc của sếp là tháng 10 xong Code Engine. Tài liệu này bắt đầu ngày 27/10, nên Code Engine xong khoảng giữa tháng 11. Studio và app học sinh xong đầu tháng 12. Pilot vẫn giữ cuối tháng 12.

Mọi con số liên quan tiền (giá credit, gói nạp, mức nạp tối thiểu) là setting trong trang quản trị Moov. Dev không chờ quyết định giá.

---

## Tiến độ

Chỉ ghi việc đã làm xong và đã kiểm tra. Chi tiết từng tuần ở mục 6. Cập nhật mục này mỗi khi xong một phần.

**Đang ở:** 16/11 (theo lịch là tuần 3), nhanh hơn lịch khoảng 3–4 tuần. Code của giai đoạn 1 đã xong, đã qua review và đã đẩy lên origin (`dcfd86c`): api B1–B10 (7–11/11), trang công khai (12–13/11), UI app học sinh theo Figma v3 U1–U6 (13–14/11), UI quản trị theo Figma v3 A0–A6 (14–15/11). Lần chạy cuối (16/11), sau mọi sửa theo review và rà soát bảo mật: 816 test api xanh (0 lỗi; 16/11 thêm `WeeklyXpPurgerIT`), 34 migration (V1–V34); e2e 140/140 (136 ca xanh ở lần chạy đầy đủ, 4 ca danh bạ tìm theo slug đã sửa spec rồi chạy lại xanh). 16/11: nâng `next` 16.2.2 lên 16.4.6 (lỗi DoS, XSS khi dùng CSP nonce, cache poisoning của proxy; `npm audit --omit=dev` còn 0 lỗi); `agentRules: false` để `next dev` không tự ghi `web/AGENTS.md`; ba cổng của khu nhân sự (quản trị trung tâm, chọn nơi làm việc, Moov admin) dùng chung `useLoginRedirect` (hết phiên thì tải lại cả trang sang đăng nhập, kèm `next`, thay chỗ trong lịch sử). 16/11 (lát 2): `GcsFileStorage` cho prod và dọn file mồ côi theo dấu ghi trước (V31, không duyệt bucket). 16/11 (lát 3): gửi OTP qua Zalo ZNS (V32). 16/11 (lát 4): script backup DB lên GCS và cách khôi phục (`infra/backup-db.sh`, `infra/README.md`). 16/11 (lát 5): rà soát bảo mật bằng 4 agent đọc code (tách dữ liệu trung tâm, đăng nhập và phiên, tiền và mã, web và upload), sửa các điểm có căn cứ; thêm câu dịch cho 13 mã lỗi; viết `loadtest/` (seed và kịch bản k6). Hạ tầng (VM, DNS, deploy) vẫn hoãn, đang chạy localhost. Chưa thử OTP qua SĐT thật, quét QR từ thẻ in, kéo bằng ngón tay và audio trên điện thoại thật (xem Rủi ro).

**So Figma lại phòng thi và hội thoại (16/11, đã review và sửa; lint, typecheck, e2e 140/140):** chụp V1-11, V1-15 tới V1-17 ở 1366 và 390 (chưa chụp so mobile với frame mobile). Đã sửa: avatar hội thoại (nhân vật nữ bên trái, em bên phải), ô chọn chia đều chiều ngang, thẻ tài liệu của phòng thi cao tới thanh dưới, nút cờ đánh dấu câu xem lại (chỉ trên màn hình, chấm cam ở ô số), lời khen theo điểm ở kết quả. Cố ý chưa làm: nút "Bỏ qua" (chưa có nghĩa nghiệp vụ cho bài bỏ qua trong tiến độ), "Lượt n/N" (giữ "Câu n/N" của bài tập), chip Moov AI (GĐ2), sảnh nhiều đề (api không có danh sách đề), radar kỹ năng, nhận xét từng phần, hạng lớp, so sánh lần thi, thời gian làm (api không trả giờ nộp), "Xem lại đáp án" (danh sách từng câu đã hiện sẵn).

**Tổng quan quản trị theo Figma V5-01 (17/11):** `GET /api/admin/overview` (TEACHER trở lên, `CenterOverviewController` ở `report`) ghép từ `code.CenterCodeStats` (mã đã phát và kích hoạt theo tháng và theo 10 tuần giờ trung tâm, mã chưa gửi), `code.StudentEnrollments` (học sinh đang học, học sinh mới 7 ngày, khoá đông nhất), `content.CourseCatalog` (tên, thế giới, số khoá chưa xuất bản) và `learning.StudentReports.courseProgress` (tiến độ trung bình, mỗi khoá một câu SELECT, tối đa 4 khoá, tính trên tối đa 2.000 học sinh đầu). Trang `/admin` có lời chào, nút Xuất báo cáo và Tạo lô mã, thanh nhắc nạp mức tối thiểu (OWNER, từ ví), bốn thẻ số, biểu đồ cột theo tuần, việc nhanh, bảng khoá nhiều học sinh nhất; thẻ thiết lập app chỉ còn khi chưa xong. Chưa làm: ô tìm kiếm ⌘K (api chưa có tìm theo học sinh, mã, khoá). Lời chào không có "chị/anh" vì api không biết giới tính. `schema.d.ts` sửa tay (api dev đang chạy bản cũ): chạy lại `npm run gen:api` sau khi khởi động lại api. Test: `CenterOverviewIT` (5 ca, gồm tách trung tâm và vai trò). Chưa chụp so với frame ở 1440 và 390 (api dev phải chạy bản mới).

**Màn Khoá học & Studio theo Figma V6-01 (17/11):** `/admin/courses` là lưới thẻ khoá: ảnh thế giới, nhãn nguồn (khoá riêng, Kho Moov · chỉ xem), trạng thái (Nháp, Có thay đổi chưa xuất bản, Đã xuất bản, Bài gốc Moov), số chặng, bài, bài tập, số học sinh và ngày xuất bản; bốn tab có số đếm, ô tìm không phân biệt dấu, nút "Tạo khoá" mở form (tự mở khi chưa có khoá nào). Api: `GET /api/admin/courses?includeLibrary=true&details=true` trả thêm `world`, `publishedAt`, `hasUnpublishedChanges` và số chặng, bài, bài tập (cây nháp của khoá riêng, bản xuất bản của khoá kho; chỉ tính khi xin `details`); `GET /api/admin/reports/courses` (TEACHER) trả số học sinh còn hạn theo khoá. Chưa làm: "Tạo bằng AI" (GĐ2), dòng "ai sửa lúc nào" (api chưa ghi người sửa). Tên mục menu đổi thành "Khoá học & Studio".

**Studio chi tiết theo Figma V6-02 (17/11):** `/admin/courses/<khoá>` chia hai cột: trái là cấu trúc khoá (mỗi module có nhãn "Chặng N", số bài; mỗi bài có số thứ tự, số bài tập hoặc nhãn "Chưa có bài tập"; thông báo vàng nêu bài chưa có bài tập vì xuất bản đòi mỗi bài ít nhất một bài tập), phải là chọn thế giới bằng lưới 8 thẻ (bấm là lưu, thay ô chọn cũ) và form tên, mô tả. Dòng phụ ở đầu trang ghi số chặng, số bài và ngày xuất bản gần nhất. Sau góp ý cùng ngày: thanh trên hiện "Khoá học & Studio / <tên khoá>" (`useShellCrumb`), thẻ thế giới và form lớn hơn, thêm ngôn ngữ dạy (en, vi) và cấp độ hiển thị (tối đa 6 nhãn, tối đa 20 ký tự) ở `courses.teaching_language`, `courses.levels` (V35) qua `PATCH /api/admin/courses/{id}` (không gửi thì giữ nguyên), và khung "Học sinh thấy" vẽ bản đồ thế giới đã chọn với điểm bài mẫu. Hai trường mới chỉ là thông tin mô tả trong bản nháp: chưa vào bản xuất bản (snapshot) và chưa hiện ở app học sinh. Chưa làm: "Xem như học sinh", tên người xuất bản. Soạn bài kéo thả 3 cột (V6-03) chưa làm.

**Trình soạn bài học 3 cột theo Figma V6-03 (17/11):** `/admin/courses/<khoá>/lessons/<bài học>` thay màn soạn từng bài ở Studio cho bài học thường: cột trái là bảng Khối (bấm để thêm một trong 8 loại bài tập) và danh sách "Bài tập trong bài (N)" kéo thả, cột giữa là canvas xem trước đúng như học sinh thấy (đổi Laptop và Điện thoại; thanh tiến độ n/N, nút Bỏ qua và Kiểm tra đáp án chỉ để nhìn), cột phải là thuộc tính của bài đang chọn (tên, điểm, nội dung theo loại, xoá). Soạn tới đâu tự lưu nháp tới đó ("Đã lưu nháp HH:mm" ở thanh trên cùng đường dẫn khoá › chặng › bài và nút Xuất bản); chưa hợp lệ thì thanh trên báo "Chưa lưu: <lý do>". Api: `GET /api/admin/courses/{id}/activities/{id}/preview` (TEACHER, bài đã lưu qua `ActivityDelivery`, không đáp án). Studio chỉ còn dòng bài học có nút "Soạn bài" (đổi tên và xoá bài học ở trang chi tiết). Đề thi dùng chung trình soạn này (thêm ô Phần và loại Bài viết); màn soạn đề (V6-06) lo giờ làm bài, các phần, thứ tự; bốn thẻ đầu trang: thời gian, thang điểm, số lần làm (không giới hạn), hiện đáp án (sau khi nộp). Chưa làm ở V6-06: các Part trong phần, thời gian riêng từng phần, ngân hàng câu, "Xem như học sinh", Speaking AI (GĐ2). Điện thoại: ba cột thành ba tab (Bài tập, Xem trước, Thuộc tính). Chưa làm (api chưa có hay chưa thiết kế): kéo khối vào canvas, sửa chữ ngay trên canvas, "Thời gian gợi ý", "Xáo thứ tự đáp án" (api luôn xáo), Auto-Hint và Generate Lesson (GĐ2). Giờ "Đã lưu nháp" là giờ máy người dùng lúc lưu xong, không phải giờ server.

**Mã kích hoạt theo Figma V5-04 đến V5-07 (17/11):** lô có số thứ tự trong trung tâm (`code_batches.number`, V36 gán bằng trigger, V37 thêm advisory lock; hiện #0001). Danh sách lô (`/admin/codes`): tóm tắt số lô, mã, đang học, chưa dùng; tìm theo ghi chú, số lô hoặc đúng một mã (`?q=`, tối đa 100 ký tự); lọc khoá và trạng thái; cột người tạo (`createdByName`) và thanh tỉ lệ trạng thái. Tạo lô theo bốn bước (khoá, số lượng, thời hạn, xem lại chi phí), rồi màn "Đã tạo lô" với ba cách giao mã (PDF thẻ QR, Excel, email) và xem nhanh 6 mã. Chi tiết lô: bốn thẻ số, tab và ô tìm mã (`GET .../codes?status=&q=`, `total` là số mã khớp), cột học sinh dạng che, ngày kích hoạt và hạn học, huỷ mã qua hộp xác nhận nói rõ credit hoàn lại (`ConfirmDialog`). Chưa làm: màn Gửi email (V5-08) và xem trước PDF thẻ in (V5-09) theo Figma, trạng thái bị khoá tạo mã (V5-16, đã có khối giải thích từ trước). Danh sách lô không có ảnh khoá và "Tên lô" thay bằng "Ghi chú lô".

**Ảnh hero công khai (17/11):** dựng lại chi tiết ảnh thế giới học, giữ bố cục cũ. Bản mới `web/public/site/hero-worlds-hd.webp` có kích thước thật 1672×941, WebP chất lượng 90 (khoảng 319 KB), dùng ở trang chủ, `/educators` và `/start`. Giữ ảnh cũ để đối chiếu. Đã kiểm tra cả ba trang ở chiều rộng 1440 và 390: ảnh tải đủ kích thước, không tràn ngang, không có lỗi JavaScript; lint và typecheck xanh.

**Ảnh đăng nhập và đăng ký (17/11):** thay hai ảnh cắt 540×864 bằng ảnh dọc dựng lại 1024×1536 (`auth-login-hd.webp`, `auth-register-hd.webp`, khoảng 266 KB mỗi ảnh). Theo ảnh mẫu chủ dự án chốt, `AuthSplit` để ảnh phủ kín cột trái bằng `object-cover`, logo và phần chữ đè lên ảnh; lớp tối phía dưới giữ chữ dễ đọc. Khai báo cột `minmax(0,1fr)` để trang đăng ký không tràn ngang trên điện thoại. Kiểm tra hai trang ở 1440×900, 1024×768, 1920×1080 và 390×844: ảnh phủ hết cột trái ở desktop, không tràn ngang, không lỗi JavaScript.

**Sửa bố cục trang trung tâm công khai (17/11):** theo bố cục chủ dự án chốt, thẻ thông tin ở `/parents/<slug>` chồng lên 80 px phía dưới banner. Banner chừa riêng khoảng trống đó; hình minh hoạ nằm trong luồng phía trên nên không bị thẻ che. Avatar nằm trong thẻ; nút vào app tự xuống dòng khi cần, cột nội dung co được trên mobile. Kiểm tra trang Anh ngữ Sao Biển ở 1920, 1366, 768, 390 và 320 px: hình banner hiện trọn, tên và avatar hiện đủ, nút quay lại không bị che, không tràn ngang; nút vào app nhận focus bàn phím.

**Danh bạ `/parents` bày kiểu App Store (23/12, chủ dự án yêu cầu kèm ảnh mẫu):** thay lưới thẻ dải màu. Không lọc gì là trang khám phá: ô tìm gọn, hàng chip môn cuộn ngang, thẻ lớn vuốt ngang (ảnh là bản đồ thế giới gợi môn học), rồi từng mục "Tất cả trung tâm", theo môn (tối đa 6), theo quốc gia (tối đa 4, chỉ khi danh bạ có từ hai nước và nước đó có từ hai trung tâm), mỗi mục ba hàng một cột. Có từ khoá, quốc gia, môn, `view=all` hay số trang thì là danh sách kết quả phân trang. Trang khám phá chia mục từ tối đa 192 trung tâm đầu theo tên (4 lượt gọi, mỗi lượt 48 là trần `size` của api; từ lượt thứ hai nhớ chung 60 giây ở `getBrowsePage`, lượt lỗi thì bỏ qua, nên mỗi lần mở trang chỉ tốn một lượt hạn mức của IP và trung tâm vừa tắt danh bạ có thể còn hiện tới 60 giây); danh bạ lớn hơn thì cần api trả sẵn từng mục. Tiêu đề mục dẫn sang danh sách lọc ở server nên luôn đủ trung tâm. Chưa có bảng xếp hạng và "nổi bật": api chưa có dữ liệu để xếp, thẻ lớn theo thứ tự tên. Code: `features/public-site/ui/CenterStore.tsx`, `Rail.tsx`.

**Danh bạ lọc theo quốc gia, bỏ "khu vực" (23/12, chủ dự án chốt; V159):** khu vực là chữ trung tâm tự gõ nên một thành phố thành nhiều dòng lọc ("HCMC", "TP. HCM"). Nay danh bạ dùng quốc gia của trung tâm (`centers.billing_country`, chọn lúc đăng ký, đổi ở Thương hiệu): api nhận `country` (mã ISO), trả `country` ở mỗi trung tâm và `countries` làm bộ lọc; web dịch mã ra tên nước bằng `countryName`. Màn Danh bạ của chủ trung tâm chỉ hiện quốc gia, không còn ô nhập; bật danh bạ chỉ cần giới thiệu. Link cũ có `?region=` vẫn mở được nhưng không lọc. Cột `directory_region` giữ lại để lùi bản được (trống thì ghi mã nước, vì bản cũ lỗi khi gặp null), xoá ở lần phát hành sau.

**`/parents` thành trang tìm khoá học (23/12, chủ dự án chốt theo yêu cầu của sếp; V160):** thay trang liệt kê trung tâm (hai đoạn trên về bố cục, chip môn và bộ lọc danh bạ không còn trên web; api danh bạ vẫn dùng cho trang trung tâm và sitemap). Ba cấp như cửa hàng ứng dụng: phân hệ → khoá → trang khoá, trung tâm chỉ hiện ở trang khoá. Sáu phân hệ theo spec mục 4 (Ngoại ngữ, STEM, Lập trình, Kinh doanh, Kỹ năng, Gym & Thể thao), phân hệ trống ghi "Sắp có". Chỉ hiện khoá đang có gói bán của trung tâm đã bật danh bạ. Mỗi khoá chọn nước hiện và bán lúc tạo, ở Studio hay lần xuất bản đầu; khoá mới mặc định nước của trung tâm, khoá có trước giữ mọi nước; nước không bán thì không thấy và không mua được. Nước do trình duyệt đoán hoặc khách tự chọn: là phạm vi bán, không phải hàng rào chống khai sai. Ba phân hệ mới dùng các dạng bài đang có; dạng bài riêng trong spec chưa làm. Chi tiết: `AGENTS.md`, mục "Trang tìm khoá và nước bán".

**Ảnh banner trên thẻ danh bạ (17/11):** `/parents` từng cắt phần trên hình hành tinh vì ảnh đặt lệch ra ngoài thẻ có `overflow-hidden`. Đặt ảnh 120 px trong banner 160 px bằng flex, chừa khoảng trống cả khi rê chuột làm ảnh xoay và nhô lên; avatar vẫn nổi trên mép banner. Thẻ có thể co theo màn hình nhỏ.

**Làm tiếp (từ 16/11):** không còn lát tính năng nào của giai đoạn 1. Còn:
1. Tuần 7: rà soát tiếng Việt/Anh và bảo mật xong 16/11 (mục "Rà soát bảo mật giai đoạn 1" trong bảng dưới, kèm các câu hỏi cho chủ dự án); còn chạy load test k6 thật (`loadtest/`, chưa chạy với k6 và VM thật) và bật cron backup trên VM (script xong).
2. Chặn prod: dựng bucket GCS và chạy thử `GcsFileStorage` với bucket thật, VM/DNS/TLS/deploy, sinh và sao lưu `MOOV_PII_KEY`, thử SMTP thật, Điều khoản thật. Chi tiết ở "Còn thiếu của Giai đoạn 1" bên dưới. Zalo OA và ZNS không còn chặn prod (19/11: bỏ đăng nhập SĐT và Zalo ZNS, học sinh chỉ đăng nhập bằng email; plan GĐ2, Lát 0).
3. Thử trên iPhone và Android thật (mục 7.3).
4. Tuần 6: bên nội dung nhập 2 khoá kho. Tuần 8: 5 trung tâm pilot, UAT.
5. Chờ sếp: các câu hỏi mở ở đoạn "API giai đoạn 1" ngay dưới.

**API giai đoạn 1 (B1–B10, 7–11/11): backend trước, UI sau.** Chủ dự án chọn làm hết phần api của giai đoạn 1 trước, rồi mới code UI theo Figma v3 (mục "Quy trình UI: Figma trước"). Mỗi lát api có test (kể cả test "trung tâm A không đụng được B") và cập nhật bảng dưới khi xong. **Trạng thái: B1 đến B10 xong, đã qua review và ở `main` (đã đẩy lên origin)** (629 test api xanh, 21 migration lúc xong B10). Sau đó làm UI (U1–U6, A0–A6, bên dưới). Việc nhớ:
- Giao diện web cho B1–B10 đã làm ở U1–U6 và A0–A6 (xong 15/11).
- Câu hỏi mở cho sếp: giá nạp (setting `topup.vnd_per_credit` đang GIẢ ĐỊNH 1.000 VND/credit) và các gói nạp (`topup.packages` đang 50, 100, 200, 500, 1.000 credit), chỉ OWNER được nạp; TEACHER gửi được mã qua email cho phụ huynh (mặc định B7: giáo viên vốn đã xem được mã); DIALOGUE nộp cả bài và không phản hồi từng lượt; thi lại được nhưng XP và huy hiệu chỉ tính lần đầu; `section` là nhãn giáo viên đặt; bảng xếp hạng cần biệt danh; TEACHER xuất được Excel; học sinh không có tên thật (liên hệ che, biệt danh, nhãn lô).
- Nợ kỹ thuật: `weekly_xp` đã có job dọn từ 16/11 (`WeeklyXpPurger`, 02:30 mỗi ngày, giữ `leaderboard.keep_weeks` = 26 tuần, V34); `min_topup_reminders` KHÔNG dọn (khoảng 12 dòng mỗi trung tâm mỗi năm, dọn dòng cũ có nguy cơ nhắc lại kỳ cũ); `finalizeAttempt` có thể kẹt nếu dữ liệu bài thi hỏng.
- Quy trình mỗi lát: làm xong, test xanh, cập nhật bảng và AGENTS, commit; chủ dự án chạy `/code-review`, phân loại để sửa, rồi mới sang lát kế.

Thứ tự:
1. **B1. Kho Moov và "Thêm vào app"** (tuần 5): trung tâm MOOV đưa khoá đã xuất bản vào kho, trung tâm khác xem kho, thêm khoá vào app, phát mã và học sinh học khoá kho. Thiết kế ở mục 4.8, "Kho giáo trình Moov".
2. **B2. API app học sinh** (tuần 5): trang chủ trung tâm (khoá đang học, "Học tiếp"), danh sách trung tâm của học sinh cho menu chuyển trung tâm. Manifest PWA là việc của web (đã có `/api/public/centers/current` và icon).
3. **B3. DIALOGUE** (tuần 5): theo hướng dẫn "Thêm loại mới" ở `AGENTS.md`, kèm đáp án gài trong `LearningIT`.
4. **B4. EXAM và WRITING** (tuần 5): `lessons.kind = EXAM`, phần theo kỹ năng, giờ đếm ngược tính ở server, `exam_attempts`, điểm theo kỹ năng; WRITING lưu bài, không chấm.
5. **B5. Gamification** (tuần 6): XP (lần nộp đầu), streak theo múi giờ trung tâm, huy hiệu, `weekly_xp` và bảng xếp hạng tuần (biệt danh, trung tâm tắt được).
6. **B6. Báo cáo giáo viên** (tuần 6): danh sách học sinh, tiến độ và điểm từng bài, điểm đề thi theo kỹ năng; xuất Excel bằng job nền (`export_jobs`).
7. **B7. Gửi mã qua email cho phụ huynh** (tuần 6, xong 11/11): `POST /api/admin/codes/{id}/send` (một mã) và `POST /api/admin/code-batches/{id}/send` (dán danh sách `[{seq, email}]`, trả kết quả từng dòng); TEACHER gửi được. Chỉ gửi mã AVAILABLE của lô chưa quá hạn. Không lưu email phụ huynh ngoài `email_outbox` (mã hoá phần mã, xoá sau 1 giờ khi đã gửi, 1 ngày nếu chưa gửi được); `activation_codes` chỉ nhớ `sent_at`, `sent_count` (V18). Hạn mức ở `platform_settings`: `code.send_max_per_request` (100), `code.sends_per_hour` (300/trung tâm), `code.sends_per_recipient_per_day` (5/địa chỉ), `code.send_cooldown_seconds` (60/mã). Cùng lát: mã đã kích hoạt hiện EXPIRED khi `enrollments.access_end` đã qua.
8. **B8. Nạp VNPAY và đối soát** (tuần 7, xong 11/11 ở api: module `payment`, V19; xem mục "Nạp credit" ở 4.10). **B9. Job mức nạp tối thiểu** (xong 11/11 ở api: module `credit`, V20; xem mục "Mức nạp tối thiểu" ở 4.10). **B10. CLOSED phía học sinh, Moov admin gỡ nội dung, reset thiết bị, tổng quan Moov admin** (xong 11/11 ở api: V21, xem mục 4.6, 4.8, 4.10).
9. Chặn prod, làm khi bắt đầu hạ tầng: `GcsFileStorage`, job dọn file mồ côi, gửi OTP qua Zalo ZNS/SMS (cần bucket, tài khoản dịch vụ, Zalo OA nên không kiểm tra thật được ở máy dev).

Sau khi xong api: code UI app học sinh theo Figma v3 (chỉ phần giai đoạn 1), rồi giao diện quản trị cho các lát trên.

**UI app học sinh theo Figma v3 (từ 13/11).** Mỗi lát: code theo frame, chụp 1440 và 390 so với frame (dựng frame bằng `docs/design/tools/build.py` rồi `shot.mjs`), lint, typecheck, build, toàn bộ e2e; chủ dự án chạy `/code-review` rồi mới sang lát kế. Thứ tự:
1. **U1. Vỏ app, trang chủ, menu Em, manifest** (xong 13/11): V1-01, V3-07, V3-17. Chi tiết ở dòng "App học sinh (web)" của bảng dưới.
2. **U2. Bản đồ khoá học** (xong 13/11; V1-03, V1-04, V3-08): ảnh bản đồ của thế giới làm nền cố định, chặng là module (nhãn xanh lá khi xong, navy khi đang học), bài là điểm trên con đường zigzag (xong: cyan có dấu, đang học: nút cam lớn, còn lại: số; đề thi: lá cờ). Bấm điểm là chọn bài: máy tính hiện khung xem trước (bài tập, điểm, dấu đã làm, nút vào bài) và "Khoá học của em" (tiến độ theo bài, các chặng, bấm để cuộn tới), điện thoại hiện thẻ đáy. Không khoá bài (api cho học bài nào cũng được). Đề thi chưa vào được (phòng thi ở U5). "Bản đồ" ở thanh điều hướng là `/map`, trang này chuyển tới khoá đang học. Rương thưởng và cây lớn dần chưa có trong api: không làm.
3. **U3. Màn làm bài 7 loại và kết quả** (xong 13/11; V1-05 tới V1-13, V3-09 tới V3-12): thanh trên (nút Bản đồ, thế giới · khoá · bài, thanh tiến độ bài tập, XP của buổi), thẻ bài tập (loại bài, "Câu n/N"), nút "Kiểm tra đáp án" ghim đáy, dải phản hồi theo kết quả (đúng xanh, gần đúng cam, sai đỏ; robot Moov, điểm, XP, lời giải, "Làm lại"), màn "Hoàn thành bài học!" (XP, độ chính xác, thời gian, chuỗi ngày của buổi này; Về bản đồ, Bài tiếp theo). Player giữ nguyên logic; màu và bo góc đổi bằng `.kid-scope`, ô đáp án (`Choice`) theo kit (gờ dưới, chữ cái A/B/C, nhãn đúng/sai bằng chữ), thẻ từ lớn lật nền navy, chữ nội dung 20px. Chưa làm: dây nối của MATCH (V1-08, vẫn chạm hai bên), kéo thả ORDER bằng ngón tay, nút Nghe/Chậm cho audio đề (audio vẫn là `<audio>` có nút), Moov AI (GĐ2); banner mất mạng (V3-16) chuyển sang U4.
4. **U4. Đăng nhập, kích hoạt, trạng thái** (xong 13/11; V3-01 tới V3-06, V3-13 tới V3-16): màn cửa vào nền navy (`auth/NightShell`) cho đăng nhập (một ô SĐT hoặc email thay hai thẻ chọn của Figma, bớt một bước), OTP 6 ô (`SegmentedCode`: một ô nhập thật trong suốt dưới các ô hiển thị, dán và tự điền OTP được), kích hoạt (mã 4 nhóm, khung lỗi đỏ có tiêu đề theo mã lỗi, robot buồn), "Mở khoá thành công!" (hành tinh của khoá, hạn học, gợi ý cài app: Android nút cài qua `beforeinstallprompt`, iOS hai bước Chia sẻ rồi Thêm vào MH chính kèm lưu ý đăng nhập lại; app đã cài thì không hiện). Máy khác đang học, máy chưa đăng ký, khoá hết hạn (tiến độ còn nguyên, ô mã gia hạn) ở `StudentError`. Thiết bị: số máy đã dùng, hỏi lại trước khi xoá. Mất mạng: banner trên cùng, nút nộp thành "Đang chờ mạng…". Service worker `/sw.js` (dựng tĩnh lúc build, tên cache theo bản build): chỉ cache `/_next/static`, `/site`, icon; không cache trang và `/api`; bản mới thì banner "Có bản mới, tải lại". CSP thêm `worker-src 'self'` (thiếu thì `strict-dynamic` chặn đăng ký). Đã thử trên bản production: đăng ký, điều khiển trang, cache file tĩnh, không lỗi CSP. Chưa làm: tên và giờ của máy kia ở V3-13 (api không trả), số lượt thử mã còn lại ở V3-05 (api không trả), giữ đáp án sau khi tải lại trang khi mất mạng, thử trên iPhone và Android thật.
5. **U5. DIALOGUE và phòng thi** (xong 14/11, đã review và sửa; V1-11, V1-15 tới V1-17). Player DIALOGUE (`activities/dialogue/Player.tsx`): hội thoại một đường thẳng, lời nhân vật bên trái (nút Nghe khi có audio, chỉ phát khi bấm), lượt của em bên phải; lời nhân vật chỉ hiện tới lượt em đang chọn, chọn xong mới hiện tiếp; nộp cả hội thoại một lần; sau khi nộp lượt đúng xanh, lượt sai đỏ kèm câu đúng; có "Chọn lại từ đầu". Player WRITING (`activities/writing/Player.tsx`, chỉ trong đề): ô viết, đếm từ theo `maxWords` (không chặn, giáo viên chấm tay). Phòng thi ở `/courses/<id>/exams/<bài thi>` (`student/ui/exam/ExamScreen.tsx`), ba bước trên cùng đường dẫn: sảnh (thông tin đề, nút bắt đầu; mở trang KHÔNG tự bắt đầu vì bắt đầu là lúc giờ chạy; lần đang làm thì "Làm tiếp" mở lại đúng `deadlineAt` và câu đã lưu), làm đề (thanh trên navy: tên đề, các phần, đồng hồ căn theo `serverNow`; máy tính 2 cột: tài liệu của phần bên trái, câu hỏi bên phải; thanh dưới có ô số từng câu và nút nộp có hỏi lại; câu trả lời đủ định dạng tự lưu nháp sau 0,7 giây; tài liệu lưu `{}` khi đã hiện; hết giờ tự nộp), kết quả (điểm cả đề, điểm từng phần, bài viết "chờ giáo viên chấm", từng câu đúng sai và lời giải, "Thi lại"). Mỗi câu trong đề chỉ là player, không nút nộp, không phản hồi (`exam/ExamItem.tsx`). Bản đồ: đề thi thành bài đang học được và nút vào phòng thi ("Vào phòng thi", "Thi lại"). Sửa thêm ở phần U4: màn kích hoạt gặp lỗi khác "chưa đăng nhập" (mất mạng, api lỗi) thì hiện báo lỗi có Thử lại thay vì form đăng nhập; nút sau khi kích hoạt không kẹt ở "…" khi trang chủ lỗi; `KID_INPUT` chuyển sang `hub/styles.ts`; service worker chỉ tải lại trang khi chính tab đó bấm "Tải lại" (`controllerchange` bắn cả ở lần cài đầu và ở tab khác, làm mất OTP hay câu trả lời đang gõ); `cache.put` nằm trong `waitUntil`; ô mã kích hoạt bỏ `maxLength` (mã dán có gạch, khoảng trắng); `NightShell` tự lấy dòng "chạy trên Moov" và robot mặc định. **Review U4 và U5 (14/11):** đổi phần của đề làm mất câu vừa làm (player bị tháo; nay mọi phần mount, phần không chọn chỉ ẩn, tài liệu chỉ gửi "đã xem" một lần khi phần của nó hiện); nộp bài khi câu cuối lưu lỗi (nay chờ lượt lưu đang bay, gửi nốt câu chờ, lỗi thì không nộp mà báo); bỏ hết lựa chọn hay xoá trắng bài viết mà nháp cũ vẫn bị chấm (api thêm `DELETE /api/student/exams/{id}/answers/{activityId}`, ExamIT); MATCH và ORDER không hiện câu đã lưu khi mở lại đề (nay đọc `initial`); hẹn giờ lưu nháp bắn sau khi đã nộp (nay câu đổi lúc đang nộp nằm chờ, rời trang thì gửi ngay câu chờ); lỗi "Thi lại" không hiện (nay hiện `StudentError`, có hỏi chuyển máy); màn kích hoạt và phòng thi chỉ thay cả màn bằng báo lỗi khi chưa có phiên (`isError && !data`), lỗi tải lại nền không làm mất mã đang gõ; ô số ở thanh dưới mở đúng phần rồi mới cuộn (`flushSync`). Dọn: bỏ class rỗng, key `student.activate.runsOnMoov` thừa, link bài học dùng chung `lessonPath` (bản đồ và "Học tiếp"), `RetryNotice` tách file. Kiểm tra (14/11): 654 test api, lint, typecheck, build, e2e 80/80 (40 kịch bản × 2 kích thước, thêm `exam.spec.ts`: chọn từng lượt hội thoại, thi có giờ, lưu nháp, mở lại, đổi phần giữ câu, xoá trắng rồi viết lại, nhảy câu bằng bàn phím, nộp, điểm theo phần). Chưa chụp so với frame V1-11, V1-15 tới V1-17 ở 1440 và 390. Chưa làm: sảnh của Figma liệt kê đề của mọi khoá (api không có danh sách đề mà không qua cổng máy đang học, nên sảnh chỉ của một đề); giữ đáp án trên máy khi tải lại trang lúc mất mạng (câu chưa lưu nháp sẽ mất).
6. **U6. Bảng xếp hạng, hồ sơ, biệt danh** (xong 14/11, đã review và sửa; V2-02, V2-03). **Review U6 (14/11):** trang chủ lỗi thì bảng vẫn mở ở "Cả trung tâm" kèm báo lỗi có Thử lại (trước đó kẹt ở "…"); rút khỏi bảng phải hỏi lại (biệt danh là duy nhất, bạn khác lấy được); bỏ `maxLength` ở ô biệt danh (trình duyệt đếm UTF-16, api đếm ký tự sau NFC); mục "Xếp hạng" chỉ hiện khi đã biết trung tâm bật, thanh dưới chờ tiến độ tải xong mới vẽ (không nhảy 4 mục thành 3); bỏ ép kiểu `as` ở bục; icon mới không chen giữa comment của `Slashes`; danh sách khoá dùng chung `studentCourses` (`hub/queries.ts`). "Xếp hạng" ở thanh trên (máy tính) và thanh dưới (điện thoại, thành 4 mục); trung tâm tắt bảng xếp hạng thì ẩn mục này. `/leaderboard` (`hub/LeaderboardScreen`): chọn khoá hoặc "Cả trung tâm" (mặc định khoá đang học), bục top 3 trên nền navy (vàng, bạc, đồng), danh sách hạng 4 tới 20, dòng của em nổi màu cam, ngoài top 20 thì tách riêng dưới vạch, "Thêm N XP nữa để vào top 10", tuần tính đến hết Chủ nhật (`weekStart` + 6 ngày, không đếm giờ vì web không biết múi giờ trung tâm). Chưa có biệt danh thì có form đặt biệt danh ngay trên bảng. `/profile` (`hub/ProfileScreen`, mở từ thẻ hồ sơ ở menu Em): biệt danh (đặt, đổi, rút khỏi bảng xếp hạng), 4 số liệu (chuỗi ngày, chuỗi dài nhất, tổng XP, bài đã làm), 8 huy hiệu của api (đã mở hay chưa, chưa mở thì ghi cách mở; huy hiệu theo khoá mở nhiều lần ghi "×n"), thế giới đang học có tiến độ. Ô biệt danh nhắc không dùng tên thật hay SĐT; luật kiểm tra vẫn ở api. Khác Figma (không có trong api hoặc GĐ2): tab "Lớp", mũi tên lên/xuống hạng, ảnh avatar và khung (avatar là chữ đầu của biệt danh), cấp độ, trang phục, tên thật và lớp, "% trả lời đúng" (thay bằng chuỗi dài nhất), đồng hồ đếm ngược tới hết tuần. Đã chụp 1440 và 390 so với frame. Thêm `leaderboard.spec.ts` (biệt danh giống SĐT bị từ chối, lên bục, đổi phạm vi, hồ sơ, huy hiệu, đổi biệt danh, rút khỏi bảng). Cùng lát: `next.config.mjs` tắt `devIndicators` (nút của Next đè thanh ghim đáy khi e2e chạy cỡ điện thoại); `public-site.spec.ts` lọc khu vực qua link vì DB dev đã quá 40 khu (`MAX_FACETS`). Kiểm tra (14/11): lint, typecheck, build, e2e 82/82.
**Giao diện quản trị theo Figma v3 (từ 14/11).** Chủ dự án chọn đổi vỏ cả khu quản trị theo Figma trước (sidebar navy, thanh trên, Inter, bo 8; nguồn `docs/design/v3/20-quan-tri-trung-tam.html` và `21-studio-moov-admin.html`), màn cũ tự đổi màu theo token chứ không vẽ lại từng màn; rồi làm màn mới theo frame. Màu Moov cho cả khu quản trị như Figma, màu trung tâm chỉ ở logo (cùng câu hỏi chờ sếp với app học sinh). Mỗi lát như app học sinh: code theo frame, chụp 1440 và 390, lint, typecheck, build, toàn bộ e2e, chủ dự án chạy `/code-review` rồi mới sang lát kế. Thứ tự:
1. **A0. Vỏ quản trị** (xong 14/11, đã review và sửa; V5-01, V6-08 phần khung; đã chụp 1440 và 390, lint, typecheck, build, e2e 82/82). **Review A0:** chip ở menu điện thoại đóng menu khi bấm; layout quản trị bỏ `data-brand`/`--brand` (màu trung tâm không còn đi vào khu quản trị); luật màu `site-*` trong AGENTS thêm khung quản trị; số dư dùng chung `useIssueOptions` (`center-admin/ui/issueOptions.ts`); chữ đầu avatar dùng chung `shared/initials.ts`; khu quản trị chỉ tải Inter (`shared/fontInter.ts`); xoá `MoovMark` và prop `count` không dùng; token `admin-scope` trỏ `--site-night`, `--site-navy`; tên màn ở thanh trên có chữ dự phòng. Phần việc: sidebar navy 248px (dấu Moov App và "Quản trị trung tâm" hay "Moov admin", mục đang chọn nền navy sáng hơn và vạch cam bên trái, người dùng ở cuối), thanh trên 64px (tên màn; chip credit cho OWNER; trung tâm đang mở; vai trò), token `.admin-scope` và font Inter cho cả trung tâm lẫn Moov admin. Ô tìm kiếm của Figma chưa làm (api chưa có tìm chung).
2. **A1. Kho Moov** (xong 14/11, đã review và sửa; V5-13; api B1): `/admin/library` lưới thẻ (hành tinh của thế giới, tên thế giới, tên khoá, "n bài · m đề thi", "Thêm vào app" cho OWNER hoặc nhãn "Đã thêm vào app", "Xem trước"), khối báo khoá kho tự cập nhật và không tốn credit khi thêm; `/admin/library/<khoá>` (sườn khoá, thêm vào app, gỡ khỏi app có hỏi lại); `/admin/library/<khoá>/lessons/<bài>` (xem trước như học sinh thấy, đã bỏ đáp án, qua `features/activities/ActivityPlayer` dùng chung với phòng thi). Studio của trung tâm MOOV: khối "Kho giáo trình Moov" với "Đưa vào kho" / "Rút khỏi kho" (chỉ OWNER, khoá đã xuất bản); trung tâm MOOV không có mục Kho Moov. Api: `LibraryCourse` thêm `world`, `lessons`, `exams` (từ sườn bản xuất bản qua cache `PublishedCourses.outlines`, theo trung tâm chủ khoá), `GET /api/admin/me` thêm `centerKind`. Sửa hai lỗi có từ trước: form tạo lô mã không liệt kê khoá kho đã thêm (thiếu `includeLibrary=true`) và tính giá mọi khoá theo nguồn `OWN` (nay theo nguồn của khoá chọn); khu quản trị của trung tâm MOOV ra 404 vì layout gọi endpoint công khai (cố ý 404 cho MOOV), nay `/api/admin/me` quyết định. Khác Figma: không có cấp độ, độ tuổi, nhãn "Mới"/"Sắp có" (api không có). Sửa thêm lỗi của A0: chip credit tải số dư trước, màn Mã kích hoạt dùng lại số cũ tới 30 giây (`staleTime` mặc định), nay `useIssueOptions` luôn đọc lại (`staleTime: 0`). Thêm `library.spec.ts`; đã chụp 1440 và 390. **Review A1:** đề thi trong sườn khoá kho không có link xem trước (api 409 `EXAM_ONLY`); khoá Moov đã rút khỏi kho không mời thêm lại (api trả `listed`); `lessons` không gồm đề thi (trước đó đếm đề thi hai lần); trung tâm MOOV mở thẳng `/admin/library` chỉ xem, không có nút thêm; thế giới, số bài, số đề thi đọc bằng JSON path trong cùng câu SELECT với phiên bản (không parse snapshot ở Java, không đẩy cache snapshot của học sinh, không lệch phiên bản); số đếm tiếng Anh dùng ICU plural; kho quá 100 khoá thì ghi rõ đang hiện bao nhiêu. Giữ nguyên `staleTime: 0` của `useIssueOptions` (số dư đổi từ nơi màn không biết: Moov admin, nạp tiền). Kiểm tra (14/11, sau review): 655 test api, lint, typecheck, build, e2e 84/84.
3. **A2. Học sinh và báo cáo** (xong 14/11, đã review và sửa; V5-10, V5-11; api B6, B10): `/admin/students` mỗi dòng là một lượt học (học sinh trong một khoá): avatar chữ đầu, biệt danh hoặc liên hệ dạng che, nhãn lô, khoá, hết hạn (nhãn đỏ khi đã hết), học lần cuối, chuỗi ngày, XP, tiến độ; lọc theo khoá (cả khoá kho đã thêm) và Tất cả / Đang học / Đã hết hạn; phân trang 25; "Xuất Excel" tạo job nền rồi hỏi lại mỗi 2 giây, xong thì link tải (URL ký 10 phút), quá lớn thì gợi ý lọc theo khoá. `/admin/students/<học sinh>/<khoá>`: tiến độ theo chặng, mỗi bài mở ra xem từng bài tập (điểm lần đầu, số lần làm); đề thi: lần thi gần nhất, điểm theo phần, phần 0 điểm ghi "Không chấm tự động", xem bài viết; reset thiết bị có hỏi lại. Khác Figma (api chưa có): ô tìm, lọc "sắp hết hạn" và "không học 7 ngày", tab các khoá của học sinh, danh sách máy, nút chấm bài viết. Thêm `students.spec.ts`; đã chụp 1440 và 390. **Review A2:** bộ lọc và trang nằm trên URL, chi tiết quay lại đúng chỗ (`?back=`); nút xuất không kẹt ở "đang dựng" khi đọc job lỗi (báo lỗi, Thử lại); nút tải đọc lại job để có URL ký mới (URL sống 10 phút); đổi bộ lọc thì bỏ link của lần xuất trước; thẻ đề thi hiện lần thi ĐẦU (lần tính điểm) kèm số lần thi lại; chặng gom theo `moduleId` (api `LessonRow` thêm `moduleId`, ReportIT); avatar chưa có biệt danh là hình người (không lấy ký tự của liên hệ đã che); thanh tiến độ dùng `ProgressBar` (chuyển sang `shared/ui`); key theo id; reset thiết bị không tải lại báo cáo. Kiểm tra (14/11): 655 test api, lint, typecheck, build, e2e 86/86.
4. **A4. Ví và nạp credit** (xong 15/11, đã review và sửa; V5-02, V5-03, V5-16; api B8, B9). **Review A4 (15/11):** job có thể khoá lại trung tâm vừa nạp xong trong lúc job chạy (cờ đọc ở đầu job đã cũ): nay mọi trung tâm sắp bị khoá đều được khoá dòng rồi đọc lại cờ và tổng nạp; gỡ khoá sau khi nạp chạy trong savepoint JDBC (JpaTransactionManager không hỗ trợ NESTED), lỗi ở đó (kể cả lỗi SQL) chỉ ghi log, không làm mất khoản nạp (`TopupUnblockSavepointIT`), job gỡ sau; index `(center_id, id DESC)` cho trang sổ (V28); màn Ví đọc dòng `centers` một lần; "Kiểm tra lại" của đơn còn chờ trước đó không bao giờ hiện (React Query không vẽ lại khi dữ liệu y hệt): nay `notifyOnChangeProps: 'all'`; id đơn trên URL được mã hoá, lỗi 4xx không thử lại; Back từ VNPAY (bfcache) không còn kẹt nút thanh toán; "Quá hạn" khi job chưa khoá không nói "mở lại nút Tạo mã"; chỉ làm mới ví khi đơn chuyển PENDING sang PAID trên màn; ẩn công tắc bảng xếp hạng ở trung tâm MOOV; `SECONDARY_BUTTON` dùng chung. Chưa làm: test đếm số câu query cho `GET /api/admin/wallet/ledger` (repo chưa có công cụ đếm câu của `JdbcClient`, xem `AGENTS.md` mục Lưu ý đang mở). Chủ dự án chốt 15/11: (1) nạp đủ mức tối thiểu thì gỡ khoá tạo mã NGAY trong transaction cộng credit (Figma V5-16), không chờ job 02:15; (2) sổ của trung tâm hiện lý do Moov ghi khi cộng trừ tay, người thao tác ghi "Moov" (không lộ tên nhân sự Moov), nên form cộng tay ở A5 phải nói rõ trung tâm thấy lý do. Api mới: `GET /api/admin/wallet` (số dư, nạp và dùng tạo mã trong tháng theo múi giờ trung tâm, cờ khoá, tình trạng mức nạp tối thiểu: mức, đã nạp, còn thiếu, hạn, quá hạn chưa) và `GET /api/admin/wallet/ledger?type=` (sổ ghép chi tiết: nhãn lô, khoá, số mã; số thứ tự mã đã huỷ, không bao giờ trả chính mã; id đơn nạp và người tạo đơn; lý do của Moov), chỉ OWNER, ở module `payment` (`WalletController`, `WalletService`: tối đa 7 câu SELECT mỗi trang); `CreditQuery` thêm `issuing`, `wallet`, `ledger`; `CodeLedgerRefs` (module `code`); `StaffMembers.names`; `/code-batches/options` thêm `codeIssuingBlocked`, `blockedReason`; `MinTopupService.afterTopup` (gỡ khoá ngay) và job khoá dòng rồi đọc lại tổng nạp trước khi khoá (IPN vừa cộng thì không khoá, không gửi thư "đã khoá"); record của `/api/admin/leaderboard` đổi tên `LeaderboardSetting` (trùng tên `Setting` làm `schema.d.ts` sai kiểu). Web (`features/center-admin/ui/wallet/`): `/admin/wallet` thẻ số dư navy, thẻ mức nạp tối thiểu, sổ có chip lọc và phân trang trên URL (điện thoại: mỗi dòng sổ là một thẻ); `/admin/wallet/topup` chọn gói, cổng VNPAY, tóm tắt, chuyển sang VNPAY (requestId gắn với gói: bấm lại cùng gói là cùng đơn, đổi gói là đơn mới); trang Moov `/payments/topup/<đơn>` (VNPAY trả về) tìm trung tâm của đơn rồi chuyển sang `/admin/wallet?order=<đơn>`, nơi hỏi trạng thái đơn mỗi 3 giây tối đa 3 phút rồi cho "Kiểm tra lại"; đơn PAID thì làm mới ví, sổ, chip credit. Màn Mã kích hoạt khi bị khoá: nút Tạo lô khoá (biểu tượng ổ khoá), khối giải thích có nút "Nạp N credit" (gói nhỏ nhất đủ bù phần thiếu) và "Liên hệ Moov"; tạo lô gặp 409 `CODE_ISSUING_BLOCKED` thì đọc lại để khối hiện ra. Mục "Ví & Thanh toán" ở sidebar (OWNER, không ở trung tâm MOOV), chip credit mở Ví. Bật tắt bảng xếp hạng ở Thương hiệu app (không có frame Figma). Nút `credit` (cam có gờ) ở `shared/ui/Button.tsx` chỉ cho thao tác về credit. Dev: `application-dev.yml` có merchant VNPAY giả (khoá `dev-only`) và nhận IPN từ localhost, để thử form nạp và để e2e tự ký IPN (`web/e2e/vnpay.ts`). Khác Figma: không có ví AI, Stripe, PayPal (GĐ2), VietQR, QR trên trang (trang VNPAY đã có), ô "số khác" (api chỉ nhận gói trong setting), "Tải sao kê" (api chưa có), nhãn "Phổ biến"/"Dùng cả năm"; dải đỏ và thẻ giải thích của V5-16 gộp thành một khối. Đã chụp 1440 và 390 so với frame (nguồn `20-quan-tri-trung-tam.html`). Thêm `WalletIT`, ca mới ở `MinTopupIT`, `wallet.spec.ts` (nạp qua IPN ký giả, trang kết quả, sổ, lọc; khoá vì mức tối thiểu rồi mở lại ngay khi nạp; bật tắt bảng xếp hạng).
5. **A5. Moov admin** (xong 15/11; V6-08, V6-10; api B9, B10). Điều hướng: Tổng quan, Trung tâm, Đơn nạp, Cài đặt, Nhật ký. **Tổng quan** `/moov-admin` (V6-08): bốn thẻ số (trung tâm đang hoạt động kèm số miễn mức nạp và tạm ngưng; mã đã phát kèm số trong tháng; học sinh đang học kèm tài khoản mới 7 ngày; tiền nạp tháng này kèm % so với tháng trước), cột tiền nạp 6 tháng (VND, tháng này màu cam, nhãn số trên cột, bảng ẩn cho trình đọc màn hình), thẻ đơn đang chờ (link sang Đơn nạp), danh sách "Sắp quá hạn nạp tối thiểu" (quá hạn hoặc tới hạn trong 30 ngày, "Quá N ngày"/"Còn N ngày", số còn thiếu, link mở trung tâm). **Đơn nạp** `/moov-admin/topups` (không có frame, theo khung V6-09): mọi đơn, lọc trạng thái và trung tâm trên URL, nút "Đối soát" cho đơn chưa PAID, kết quả đối soát nói bằng lời; điện thoại là danh sách thẻ. **Chi tiết trung tâm** (V6-10): form cộng/trừ luôn hiện (chọn Cộng/Trừ, số dương, lý do, nút "Cộng 50 credit"), ghi rõ trung tâm thấy lý do; trạng thái dạng thẻ chọn có mô tả và công tắc miễn mức nạp, chung nút "Lưu trạng thái" với một lý do (gửi lần lượt hai lệnh api), kèm dòng tình trạng mức nạp như màn Ví; sổ credit có cột người thao tác (Moov admin thấy cả tên nhân sự Moov, nạp ghi "VNPAY"); khối Nội dung (khoá học kể cả đã gỡ, số trung tâm đang dạy khoá kho; ảnh và audio xem trước được) với gỡ hai bước có lý do; khối Danh bạ như cũ. Api thêm: overview mở rộng, `GET /api/moov-admin/topups`, `/centers/{id}/wallet`, `actorName` ở sổ, `/content/courses` và `/content/media` theo trung tâm, index V29 cho đơn nạp. Khác Figma: không có doanh thu AI và Kho giáo trình Moov ở menu (kho soạn ở Studio của trung tâm MOOV), không có "Xuất báo cáo", ô tìm toàn cục, "Sổ credit" toàn nền tảng; tiền tính bằng VND, không USD; dòng phụ của chi tiết trung tâm chưa có chủ, số học sinh, số giáo viên. Đã chụp 1440 và 390 so với frame (nguồn `21-studio-moov-admin.html`). Test: `MoovOverviewIT` (viết lại, 2 ca), `TopupSettlementIT` thêm danh sách đơn, `CreditAdminIT` thêm ví và tên người thao tác, `ContentModerationIT` thêm danh sách, `MoovAdminSecurityIT` thêm 4 đường; e2e `moov-admin.spec.ts` viết lại theo màn mới, thêm tổng quan và miễn mức nạp, đối soát tay, gỡ khoá học. **Review A5 (15/11), 15 điểm, sửa 14:** khi quá hạn nhiều kỳ, ngày "quá hạn từ" và số ngày quá hạn tính từ kỳ ĐẦU TIÊN còn thiếu (trước đây là kỳ vừa quá hạn: báo thiếu ngày và xếp sai; sửa cả màn Ví của trung tâm, có test `MinTopupIT`); job và danh sách sắp quá hạn cộng TOPUP bằng một câu không có danh sách `IN` (danh sách dài vượt giới hạn tham số của Postgres), tổng quan giữ dữ liệu 1 phút; cột của `CenterRow` khai một chỗ; e2e "sắp quá hạn" không còn phụ thuộc DB dev sạch (trung tâm của test cũ nhất, miễn khi xong); màn Đơn nạp có trang quá cuối thì báo và cho về trang đầu; dòng tình trạng nạp không hứa "job sẽ khoá" với trung tâm không hoạt động hay đang khoá vì lý do khác, không lặp câu "đang bị khoá"; lưu trạng thái ghi kết quả vào cache trước khi bỏ lựa chọn (không nháy về giá trị cũ); không tải được ví thì báo lỗi và cho thử lại (chỉ 404 của trung tâm MOOV là "không có ví"); form cộng trừ nhớ mã yêu cầu cho mọi nội dung đã gửi (sửa rồi sửa về như cũ sau lỗi mạng không ghi sổ hai lần); chữ tiếng Anh "Overdue today"; bộ lọc trên URL không dùng `URLSearchParams.size` (Safari < 17 xoá hết bộ lọc; sửa cả Ví và Học sinh); dung lượng file dưới 1 MB in KB; helper dùng chung (`shared/minTopup.ts`, `useReplaceQuery`, `topupRef`, `formatBytes`, `centerHost`); có công cụ đếm câu SQL cho `JdbcClient` (`testsupport/QueryCounter`) và test "số câu không tăng theo số dòng" cho sổ Ví (A4), đơn nạp, khoá học, media, sổ của Moov admin và tổng quan. Không sửa: helper `instant(OffsetDateTime)` hai dòng lặp ở mỗi module (gom về `shared` chỉ để tránh hai dòng thì không đáng); "Và N trung tâm khác" chưa có link (danh sách trung tâm chưa lọc được theo mức nạp).
6. **A6. Studio soạn DIALOGUE, đề thi, WRITING** (xong 15/11, đã review và sửa; V6-06; api B3, B4 đã có, lát này chỉ có web). **Soạn hội thoại** (`activities/dialogue/Editor.tsx`): tên nhân vật, các lượt nối nhau như kịch bản (lời nhân vật bên trái kèm audio tuỳ chọn, lượt học sinh lùi phải với 2 tới 4 câu chọn và nút chọn câu đúng), không cho thêm hai lượt học sinh liền nhau, nhắc "lời nhân vật công khai". Lỗi kiểm tra trước ở trình duyệt theo SỐ lượt (`dialogueProblem`), vì lỗi của api nói theo id lượt ngẫu nhiên. **Soạn bài viết** (`activities/writing/Editor.tsx`, chỉ trong đề thi): đề bài (khối nội dung), số từ tối đa (gợi ý, 1–2.000), không ô điểm. Bài học thường không có lựa chọn Bài viết (`typesFor`). Màn soạn bài của đề thi có ô Phần (gợi ý tên phần đã có), lưu xong về màn soạn đề đúng phần. **Soạn đề** `/admin/courses/<khoá>/exams/<bài học>` (`studio/ExamComposerScreen.tsx`, V6-06): bốn thẻ (thời gian làm bài sửa tại chỗ, thang điểm, số câu kèm số phần và tài liệu, hiện đáp án "Sau khi nộp", thi lại chỉ lần đầu tính điểm), cột các phần (số, tên, "n câu · m điểm"; thêm phần; nhắc bài viết không chấm), khối phần đang mở (câu kéo thả, loại, tên, điểm hoặc "Tài liệu"/"Không chấm", xoá hai bước, đổi chỗ phần, thêm câu theo loại). Phần là ô `section` của bài tập, gom như phòng thi; đổi chỗ gửi thứ tự cả bài học theo phần. Studio chỉ tóm tắt đề ("15 phút · 3 câu · 3 phần") và dẫn sang. Khác Figma (api chưa có): ngân hàng câu, giờ riêng từng phần, "Part" trong phần, thang điểm cố định, giới hạn số lần làm, "Xem như học sinh" (đề thi không có xem trước); đổi tên phần là sửa ô Phần ở từng câu. Thêm `exam-studio.spec.ts` (hội thoại; đề: giờ, phần không tên, phần, bài viết, đổi chỗ, xuất bản); đã chụp 1440 và 390; lint, typecheck, build, e2e 102/102. **Review A6 (15/11, 15 điểm, sửa cả 15):** màn soạn bài chỉ chặn ở lần tải cây đầu (lần tải lại nền lỗi từng tháo form đang soạn dở); "đưa xuống" một phần chưa có câu từng gửi lệnh đổi thứ tự không đổi gì và làm khoá thành "có thay đổi chưa xuất bản" (nay chỉ đổi chỗ giữa các phần đã lưu, thứ tự không đổi thì không gửi); khoá kéo thả khi đang lưu ở cả Studio (`SortableList disabled`), hai lệnh chồng nhau từng làm màn hình lệch server; lưu giờ làm bài đọc lại cây trước khi PATCH (api đòi cả tên, tên cũ trong cache từng ghi đè tên người khác vừa đổi); thẻ giờ chờ lưu xong mới đóng, lỗi thì giữ form; `?section=` rỗng là phần không tên (trước đó về phần đầu); phần không tên gọi "Phần N" như phòng thi; dnd-kit ghi lý do import thẳng ở AGENTS; `isMaterial` dùng chung ở `activities/types.ts`; type, `SECTION_MAX`, trạng thái xuất bản, hook ghi `useCourseEdit` và dòng bài tập `ActivityRow` dùng chung cho Studio và màn soạn đề; `courseTree.ts` bỏ `'use client'`; bỏ nhánh kiểm tra trùng.
7. **A3. Gửi mã cho phụ huynh** (xong 15/11, đã review và sửa; V5-08; api B7, thêm ở lát này). **Màn gửi** `/admin/codes/<lô>/send` (`center-admin/ui/codes/SendCodesScreen.tsx`, dẫn từ chi tiết lô khi còn mã chưa gửi): dán danh sách email (cột Excel, mỗi dòng một địa chỉ, cách bằng phẩy hay chấm phẩy, dạng "Tên <email>"), mỗi dòng hợp lệ hiện mã số sẽ nhận, dòng sai định dạng và dòng thừa (lô hết mã) báo riêng; xem trước đúng mẫu thư `activation-code` (tiêu đề không có tên trung tâm); kết quả từng dòng (cả dòng sai), "Gửi lại N dòng chưa gửi được" đưa các dòng đó về ô. Mỗi phụ huynh mới chỉ nhận mã CHƯA GỬI LẦN NÀO: api mới `GET /api/admin/code-batches/{id}/send-plan` (`limit` = setting `code.send_max_per_request`, `remaining`, các mã đầu, `exportedAt`), và `POST .../send` theo danh sách nay CHỈ gửi mã chưa gửi (mã đã gửi trả `ALREADY_SENT`): mất phản hồi rồi gửi lại đúng các cặp mã–email (màn giữ nguyên cặp khi lỗi, khoá ô danh sách) không phát mã thứ hai cho cùng nhà, hai người cùng gửi một lô không đưa một mã tới hai nhà. Lô đã tải Excel hay PDF thẻ in (`code_batches.exported_at`, V30) thì màn gửi cảnh báo và bắt xác nhận mã chưa phát tay. Khoá bị Moov admin gỡ hay lô quá hạn thì không còn mã để gửi. **Chi tiết lô:** nút "Gửi mã cho phụ huynh" (khi `counts.unsent` > 0), mỗi mã còn dùng được có "Gửi"/"Gửi lại" mở ô email ngay trong bảng (gửi lại nhắc chỉ gửi cho đúng nhà đã nhận), trạng thái kèm "Đã gửi ngày, n lần" (không có địa chỉ); bảng trên điện thoại đưa trạng thái xuống dưới mã. Khác Figma: không kênh Zalo (GĐ2), không "Sao chép thủ công", không tải Excel lên (dán cột là được), không "Gửi thư cho tôi" (tiêu một mã thật), thư không có QR và các bước (mẫu thư ở api). Thêm `send-codes.spec.ts` (dán danh sách, kết quả, gửi lại; gửi một mã; lô đã tải Excel; mất phản hồi rồi gửi lại); đã chụp 1440 và 390. **Review A3 (15/11, 15 điểm, sửa cả 15):** luật "một mã một nhà" chuyển từ trình duyệt vào api (gửi theo danh sách chỉ nhận mã chưa gửi); mã đã in thẻ hay xuất Excel từng bị coi là chưa gửi (nay `exported_at` và bắt xác nhận); mất phản hồi rồi bấm lại từng phát mã thứ hai cho mọi nhà (nay giữ cặp mã–email); trần mỗi lần gửi đọc từ setting qua `send-plan` (trước hardcode 100); dòng sai định dạng nay có trong kết quả và trong "gửi lại"; khoá bị gỡ không còn vòng gửi lại mãi; link sang màn gửi theo số mã chưa gửi; tên truy cập của nút "Gửi lại" chứa chữ đang hiện; tải lỗi kế hoạch có Thử lại; gửi một mã chỉ sửa đúng dòng đó trong cache; khoá React của dòng theo nội dung, không theo vị trí.

Còn lại của tuần 4 (không chặn tuần 5):
- Player web: kéo bằng ngón tay cho ORDER (hiện có nút lên/xuống), giữ đáp án khi mất mạng sau khi tải lại trang (hiện chỉ giữ trong lúc trang còn mở, gửi lại cùng `clientAttemptId`), âm thanh hiệu ứng, thử trên máy thật.
- Editor: xem trước bài như học sinh thấy, ô tìm trong bộ chọn media (hiện liệt kê 100 file gần nhất), cảnh báo khi rời trang có thay đổi chưa lưu, chuyển bài tập sang bài học khác.
- CSP: chạy thử trên VM thật (nguồn media là bucket GCS, biến `MEDIA_ORIGIN`); `npm run gen:api` mỗi khi đổi DTO.
- E2E: phía giáo viên đã có (`activity-editor.spec.ts`), phía học sinh có (`learning.spec.ts`). `studio.spec.ts` còn thêm bài tập qua API (`addActivityToEveryLesson`): có thể đổi sang giao diện.

**Môi trường làm việc (6/11):**
- Repo GitHub là `3-xuuu/moov-app` (có dấu gạch), giống các repo MoovPark khác. Email commit của repo này đặt là `trantandatt03@gmail.com`: email `tech.guidepass@gmail.com` không gắn với tài khoản GitHub nào nên team Guide Pass trên Vercel đánh dấu deployment "Blocked". Các commit cũ tới `ed3fcd9` vẫn mang email cũ, không viết lại lịch sử. Vercel không phải nơi deploy chính thức của repo này (deploy là Docker trên VM); bản Vercel chỉ build được phần web, không có api.
- Tài khoản demo trên DB dev (dựng bằng tay 6/11, không nằm trong repo, mất khi dựng lại DB): trung tâm `demo` tại `http://demo.app.localhost:3000`; chủ `demo-owner@example.com`, giáo viên `demo-teacher@example.com`, cùng mật khẩu `demo-password-123`; học sinh đăng nhập OTP bằng email bất kỳ (OTP in ở log của api khi `moovapp.email.sender=log`). Khoá "Tiếng Anh cho bé - Starters (demo)" có 1 bài học đủ 7 loại bài. Moov admin `admin@moov.localhost` có mật khẩu do e2e đặt (`e2e-password-123`). DB dev còn hàng trăm trung tâm `e2e…` do các lượt e2e để lại.

Chạy lại ở máy mới: `docker compose -f infra/docker-compose.dev.yml up -d`, `cd api && bash ./gradlew bootRun`, `cd web && APP_DOMAIN=app.localhost npm run dev`. Nếu DB dev lỗi "Migrations have failed validation": một migration chưa lên main từng bị sửa sau khi chạy, xoá bảng của nó và dòng tương ứng trong `flyway_schema_history` (chỉ DB dev). Nếu trang trung tâm 404 sau khi chạy `next build`: xoá `web/.next`.

| Hạng mục | Trạng thái | Ghi chú |
|---|---|---|
| Repo, khung api và web, CI | Xong | CI api và web xanh trên `main` |
| Hạ tầng: VM, DNS, deploy | Đã dựng (19/11) | VM prod chạy từ 19/11, deploy tay (CI hết quota). `infra/README.md` có các bước dựng lại. Việc còn lại của go-live ở plan GĐ3, Lát 0 |
| Nền api: tenant, lỗi `ProblemDetail`, kiểm tra `Origin`, ranh giới module | Xong | Spring Modulith kiểm tra bằng `ModularityTests` |
| Đăng nhập nhân sự | Xong | Cookie JWT, refresh token xoay vòng, đăng xuất, giới hạn số lần đăng nhập |
| Đăng ký trung tâm, đặt/quên mật khẩu | Xong | Link một lần qua email, giới hạn tần suất |
| Email: hàng đợi, SMTP, mẫu vi/en | Xong | Chưa thử gửi thật qua SMTP của MoovPark |
| Trung tâm MOOV và Moov admin đầu tiên | Xong | Tạo lúc khởi động từ `MOOV_BOOTSTRAP_ADMIN_EMAIL` |
| Moov admin (api): trung tâm, trạng thái, credit tay, sổ, settings, nhật ký | Xong | Quyền kiểm tra mỗi request |
| Mời giáo viên, phân quyền OWNER/TEACHER | Xong | `CenterAccess` xét quyền theo host mỗi request. Có test trung tâm A không đọc, không sửa được B. Chưa thử gửi email mời qua SMTP thật |
| Đổi logo/màu/tên app, sinh icon, `/api/public/centers/current` | Xong | Dev và test lưu file ở thư mục máy (`LocalFileStorage`). Prod dùng `GcsFileStorage` (16/11), bucket `moov-app-public`; thiếu `GCS_CREDENTIALS_JSON` thì api prod không khởi động. Chưa chạy với bucket thật |
| Web: đăng ký trung tâm, đăng nhập, quên/đặt mật khẩu, nhận lời mời, chọn trung tâm | Xong | E2E Playwright ở 1366×768 và 390×844, chạy trên stack dev thật (`npm run e2e`), chưa vào CI |
| Web: quản trị trung tâm (khung, tổng quan, giáo viên, thương hiệu) | Xong; làm lại theo Figma v3 (A0–A6, 14–15/11) | Khung `AppShell` theo Figma v3, màu Moov cho cả khu quản trị, màu trung tâm chỉ ở logo (A0). Tổng quan có các bước thiết lập app; thêm số liệu khi có mã và học sinh |
| Web: Moov admin (trung tâm, credit tay, sổ, trạng thái, cài đặt, nhật ký) | Xong; làm lại theo Figma v3 và thêm tổng quan, đơn nạp, miễn mức nạp, gỡ nội dung (A5, 15/11) | `GET /api/moov-admin/centers/{id}` thêm cho màn chi tiết |
| Web: trang công khai (giới thiệu và danh bạ) | Xong (12/11, ở `main`); dựng lại giống Figma 13/11 (ở `main`); tách khu gia đình và khu trung tâm 13/11 (`1c8ee5e`, đã đẩy); trang riêng trung tâm, trang tài khoản, trang pháp lý (13/11, đã đẩy); còn chờ pháp lý, chốt giá | `app.moovpark.com/` cho phụ huynh và học sinh (Pass Code toàn hệ thống V25, `/parents`, `/worlds`, `/worlds/<slug>`, `/start`), `/educators/*` cho trung tâm (tổng quan, tính năng, bảng giá); chủ trung tâm bật danh bạ ở `/admin/directory` (V22, mặc định tắt). Chi tiết ở mục "Web công khai" |
| Code Engine (api): khoá tối thiểu, tạo lô, danh sách lô và mã, huỷ mã hoàn credit | Xong | Migration V5. Quyền: TEACHER xem, OWNER tạo lô và huỷ. Trung tâm SUSPENDED/CLOSED hoặc bị khoá do mức nạp tối thiểu không tạo được lô. Có test song song (cùng `requestId`, nhiều lô tranh số dư, huỷ cùng lúc) và test trung tâm A không đụng được B |
| Code Engine: xuất Excel, PDF thẻ QR | Xong | Ghi thẳng ra response, không job nền (xem AGENTS.md). Test giải mã từng QR trong PDF và đối chiếu link. Cỡ thẻ A4, 10 thẻ mỗi trang, in bằng máy in thường |
| Code Engine: giao diện web (khoá học, lô mã, tạo lô, tải file, huỷ mã) | Xong | E2E ở 1366×768 và 390×844. Giáo viên xem và tải, chỉ chủ trung tâm tạo lô và huỷ |
| Học sinh: đăng nhập OTP (email), phiên, thiết bị, kích hoạt mã, gia hạn, tick Điều khoản | Xong | Email mã hoá AES-GCM + blind index. OTP email chạy thật qua SMTP. Đường SĐT (OTP qua Zalo ZNS, `ZnsOtpSender` 16/11) đã xoá 19/11: chỉ đăng nhập bằng email, SĐT trả `EMAIL_REQUIRED` (plan GĐ2, Lát 0) |
| Học sinh: web (link QR, đăng nhập, kích hoạt, danh sách khoá, thiết bị) | Xong | Là bản tối thiểu của tuần 2. Vỏ PWA, manifest theo trung tâm, gợi ý cài app: tuần 5 |
| Rà soát bảo mật tuần 1–2 (5/11) | Xong | Sửa 9 mục: Điều khoản không tự ghi khi lỗi tải, chặn khởi động prod với khoá dev hoặc sender `log`, OTP email mã hoá trong `email_outbox`, link đặt/quên mật khẩu cũ hết hiệu lực, access token chết khi đăng xuất/đổi mật khẩu (`sid`), đếm sai mã kích hoạt nguyên tử, Origin chỉ nhận trang Moov hoặc chính host (Moov admin chỉ ở trang Moov), đăng ký trùng email không lộ, giới hạn kích thước body. Còn mở: ngưỡng IP khi kích hoạt mã, các mục "để sau" trong báo cáo review |
| Rà soát bảo mật giai đoạn 1 (16/11) | Xong; có câu hỏi mở | 4 agent đọc code (tách dữ liệu trung tâm, đăng nhập và phiên, tiền và mã kích hoạt, web và upload); mỗi điểm được kiểm chứng trước khi sửa, hai điểm trung bình được tái hiện trên Tomcat thật. **Không có lỗi đọc/ghi chéo trung tâm và không có cách nhận credit không trả tiền.** **Đã sửa:** (1) `/api/moov%2Dadmin/...` lọt `PlatformOnlyFilter` (so chuỗi thô): xét cả đường dẫn đã giải mã, test Tomcat thật; (2) header `Forwarded` ghi đè host: Caddy xoá, api bỏ qua (`XForwardedOnlyFilter`); (3) link đặt mật khẩu, quên mật khẩu, mời giáo viên nằm RÕ trong `email_outbox` (token dùng được 24 giờ đến 7 ngày, ai đọc DB hay backup chiếm được tài khoản): mã hoá và xoá sau khi gửi; (4) giới hạn theo IP gộp IPv6 về /64; (5) `ProductionConfigGuard` không phân biệt hoa thường và canh hạn mức OTP đã nâng; (6) **đồ thị không vẽ được ở prod** (function-plot dùng `new Function`, CSP prod không có `unsafe-eval`; e2e chạy ở dev nên không bắt được): tự tính điểm, không `eval`; (7) header nền `X-Frame-Options`, `nosniff`, `Referrer-Policy` cho mọi phản hồi web; (8) 13 mã lỗi api rơi xuống câu chung "Có lỗi xảy ra": đã có câu vi/en. **Đã quyết và sửa tiếp (16/11, chủ dự án chọn):** token học sinh giảm còn 5 phút; reset thiết bị tối đa một lần mỗi 24 giờ mỗi học sinh; xem danh sách mã bản rõ có `audit_log` `code.list` và tính vào hạn mức 30 lượt/giờ chung với xuất file; huỷ mã bị chặn khi trung tâm không ACTIVE (kiểm trong câu UPDATE, không khoá dòng centers: khoá trước sẽ deadlock với kích hoạt); ảnh quá 16 triệu điểm ảnh bị từ chối (setting `media.max_image_pixels`, V33); tên trung tâm (2 đến 80 ký tự), tên người phụ trách và tên người được mời (2 đến 120) không chứa đường dẫn, email, số điện thoại, và email mã kích hoạt, lời mời thêm dòng "tên do người dùng tự đặt, Moov không xác minh". Sau `/code-review` thêm: làm mới phiên học sinh song song giữa hai tab không còn xoá cookie của bên thắng (token 5 phút làm lỗi đua này thường hơn ba lần); xem danh sách mã bền với yêu cầu song song; khung giờ reset thiết bị là setting `device.center_reset_hours` và chỉ tính khi thật sự xoá máy. Phiên nhân sự có cùng kiểu đua làm mới (chưa sửa). **Giữ nguyên theo quyết định của chủ dự án:** khoá đăng nhập, quên mật khẩu, OTP tính theo tài khoản (ai biết email/SĐT cũng khoá được người khác; xem lại sau pilot). **Còn mở, chưa ai quyết:** cookie đăng nhập đặt ở tên miền gốc nên script ở subdomain trung tâm gài được cookie trùng tên (cần có XSS); bộ đếm ghi nhật ký IPN chặn dùng một dòng toàn cục. |
| Studio: cây Course > Module > Lesson, kéo thả đổi thứ tự, xuất bản (api + web) | Xong | Migration V7 (`course_modules`, `lessons`, `course_versions`). Xuất bản chụp cả cây thành JSON bất biến. TEACHER làm được mọi việc, kể cả xuất bản (mặc định, sếp đổi được). Trung tâm SUSPENDED/CLOSED không sửa được (409 `CENTER_NOT_EDITABLE`). Trần module/bài là setting `content.max_modules_per_course` (50), `content.max_lessons_per_module` (100). Test song song (thêm, xuất bản), test trung tâm A không đụng được B, e2e bàn phím ở 2 kích thước. Chưa thử kéo bằng ngón tay trên máy thật |
| Studio: thư viện media (upload ảnh PNG/JPEG/WebP và audio MP3/M4A/WAV, quota, URL ký, xoá) | Xong; bản GCS 16/11 | Migration V8 (`media_assets`, `media_usage`, 2 setting trần file). Loại file nhận diện từ nội dung, không tin MIME hay đuôi. Quota giữ chỗ bằng một câu UPDATE có điều kiện (test 6 upload song song chỉ lọt 2). URL ký hạn 1 giờ, phát có `Range` cho iOS. Caddy mở 22MB riêng cho `POST /api/admin/media`. `LocalFileStorage` cho dev (đã qua một lượt review riêng). Bản GCS (`GcsFileStorage`, bucket `moov-app-media`, URL ký V4 ký trên máy bằng khoá service account) xong 16/11, chưa chạy với bucket thật. File media mồ côi: dấu ghi trước ở `media_file_intents` (V31), `MediaFileJanitor` dọn mỗi giờ. Web: màn `/admin/media`. Chưa thử trên điện thoại thật |
| Tuần 4, lát 1: bài tập trong Studio (api) | Xong | Migration V9 (`activities`, `activity_media`, `course_version_media`). 7 loại bài (CONTENT, FLASHCARD, MCQ, FILL_BLANK, MATCH, ORDER, NUMERIC), nội dung kiểm tra chặt (`ActivityCodec`: trường lạ bị từ chối, id không trùng, ô trống khớp đáp án). Khối nội dung gồm chữ, ảnh, audio, link YouTube/Vimeo (chuẩn hoá, host lạ bị từ chối), đồ thị. Media phải đúng loại và thuộc trung tâm; xoá media đang dùng trong bản nháp hoặc bản xuất bản mới nhất trả 409 `MEDIA_IN_USE`. Xuất bản đòi mỗi bài học có ít nhất một bài tập (409 `LESSON_EMPTY`), snapshot `schema: 2` có bài tập kèm đáp án. Chưa có giao diện soạn bài |
| Tuần 4, lát 2: phía học sinh (api) | Xong | Migration V10 (`activity_attempts`, `activity_progress`). Học sinh chỉ đọc bản đã xuất bản (`PublishedCourses`, cache theo id bản), nhận bài đã bỏ đáp án và lời giải, ORDER và vế phải của MATCH được xáo. `ActivityScorer` chấm 7 loại phía server (MCQ và NUMERIC đúng/sai, FILL_BLANK, MATCH, ORDER theo tỉ lệ), đáp án đúng và lời giải chỉ trả sau khi nộp. Nộp bài với `clientAttemptId`: gửi lại trả kết quả cũ, không tính hai lần; chỉ lần nộp đầu tính điểm (`counted`), tính bằng chính câu upsert của bảng tiến độ nên song song vẫn chỉ một lần. Quyền học theo `enrollments` còn hạn (hết hạn 403 `ENROLLMENT_EXPIRED`, chưa kích hoạt 404), qua cổng máy đang học. Hạn mức nộp bài là setting `learning.attempts_per_hour`. `lesson_progress` không làm: tiến độ bài học tính từ `activity_progress`. Đã qua một lượt review riêng, sửa 1 lỗi nặng (id của MATCH trùng đáp án) và các điểm có căn cứ (V11). Chưa có giao diện |
| Tuần 4, lát 3: player web của học sinh | Xong (6/11) | Trang chủ có link và thanh tiến độ, `/courses/<id>` (sườn kèm tiến độ), `/courses/<id>/lessons/<id>` (từng bài tập: nộp, kết quả đúng sai kèm đáp án và lời giải, làm lại). 7 player ở `web/src/features/activities/<loại>/`; MATCH nối bằng chạm, ORDER bằng nút lên/xuống. Lỗi 409 máy học (`OTHER_DEVICE_ACTIVE`) và `ENROLLMENT_EXPIRED` xử lý một chỗ (`StudentError`). E2E `learning.spec.ts` ở 2 kích thước xanh. Chưa thử trên máy thật |
| Tuần 4, lát 4: editor web của giáo viên | Xong (6/11) | Trang `/admin/courses/<khoá>/lessons/<bài>/activities/new?type=` và `/admin/courses/<khoá>/activities/<id>`; mỗi bài học trong Studio có danh sách bài tập (kéo thả, sửa, xoá hai bước, thêm theo loại). 7 editor ở `web/src/features/activities/<loại>/Editor.tsx`, mô hình dữ liệu ở `editor/model.ts` (`_k` là khoá cục bộ, không gửi lên). Lỗi `ACTIVITY_INVALID` hiện nguyên câu của api. E2E `activity-editor.spec.ts` ở 2 kích thước xanh. Chưa thử trên máy thật |
| CSP cho web | Xong (6/11) | Nonce theo request (`proxy.ts`), `script-src` không `unsafe-inline`, `frame-ancestors 'none'`, iframe chỉ YouTube-nocookie và Vimeo, ảnh/audio chỉ cùng origin và `MEDIA_ORIGIN`. Kiểm tra: toàn bộ e2e (40 lượt) xanh ở dev, `learning.spec.ts` bắt vi phạm CSP trong console; bản build production (không `unsafe-eval`) hydrate được, không vi phạm. Chưa thử với URL ký của GCS thật |
| Tuần 4, lát 5: Markdown, KaTeX, đồ thị | Xong (6/11) | `RichText` (react-markdown + remark-math + rehype-katex, `trust: false`, HTML thô và ảnh trong chữ bị bỏ, link chỉ http/https/mailto) và `GraphPlot` (function-plot), cả hai nạp bằng `next/dynamic`; chữ thường không có ký hiệu định dạng hiện ngay, không tải thư viện. Editor có khối đồ thị và gợi ý cú pháp. katex ghim `^0.19.1` bằng `overrides` (bản <0.18.2 có lỗi bypass `trust`, GHSA-238p-pmpm-9mq7). E2E `learning.spec.ts` kiểm tra nội dung thù địch (HTML thô, `javascript:`, `\href`) không chạy được |
| Review tuần 4 phần web (6/11) | Xong | 9 phát hiện của hai lượt `/code-review` (slice 3, rồi slice 4–5), đã kiểm chứng từng điểm trước khi sửa: trang chủ không được gọi API học bài (nó giành chỗ "máy đang học"), cache bài học cập nhật sau mỗi lần nộp, `clientAttemptId` bỏ khi đổi câu trả lời, đồ thị với `pi`/`e`/`ln`, tiền `$` không thành công thức, link chỉ http/https/mailto, nhập số dạng mũ, bản cache cũ không ghi đè được bài của người khác |
| Thiết kế UX/UI trên Figma (bộ v3) | Xong (7/11) | 7 khu: nền tảng, học sinh laptop (học, thi; game, AI, lập trình), học sinh điện thoại, phụ huynh, quản trị trung tâm, Studio và Moov admin. Nguồn HTML ở `docs/design/v3/`. Nhãn GĐ1/GĐ2/GĐ3 trên từng màn là đề xuất, sếp chưa chốt; code chỉ làm phần GĐ1 của plan này. Chi tiết ở mục "Quy trình UI: Figma trước" |
| Kho Moov, "Thêm vào app" (api) | Xong (7/11) | Migration V12 (`courses.is_library`, `center_courses`). Endpoint: `PUT /api/admin/courses/{id}/library`, `GET /api/admin/library`, `GET /api/admin/library/{id}`, `GET /api/admin/library/{id}/lessons/{id}`, `POST /api/admin/library/{id}/add`, `DELETE /api/admin/library/{id}`. `GET /api/admin/courses` chỉ liệt kê khoá của chính trung tâm (danh sách Studio); `?includeLibrary=true` thêm khoá kho đã thêm vào app (`source: LIBRARY`), cho form tạo lô mã; phát mã khoá kho theo giá `LIBRARY`; học sinh học được. `LibraryIT` 7 test: quyền, xem trước không lộ đáp án, phát mã đúng giá, tách trung tâm, gỡ và thêm lại, rút khỏi kho. 486 test api xanh. Chưa chạy `npm run gen:api` (Docker dev chưa bật); chưa có giao diện. Luật chi tiết ở mục 4.8 |
| App học sinh (api): trang chủ trung tâm, menu chuyển trung tâm | Xong (7/11) | `GET /api/student/home` (khoá của học sinh ở trung tâm của host, mỗi khoá có tiến độ và `lastActivityAt`, kèm `resume`: bài đầu tiên còn bài tập chưa làm trong khoá em học gần nhất còn hạn; khoá còn hạn trước, hết hạn xuống cuối và không được gợi ý) và `GET /api/student/centers` (mọi trung tâm học sinh có khoá, hạn xa nhất trước: slug, tên app, màu, logo, `current`, `activeCourses`). Cả hai chỉ cần đăng nhập, KHÔNG qua cổng "máy đang học" (mở trang chủ không giành chỗ học của máy khác). Không migration. `HomeIT` 5 test. 491 test api xanh. Chưa có giao diện, chưa chạy `gen:api` |
| App học sinh (web): trang chủ, bản đồ bài học, menu chuyển trung tâm, manifest PWA | Xong (U1 tới U6, 13–14/11, đã review, đã đẩy) | **Review U1 (13/11):** sửa link "Quản lý thiết bị" về `/me`, đăng xuất ở màn kích hoạt xoá cả cache học sinh (máy dùng chung), mỗi nhóm route có `loading.tsx`/`error.tsx` (màn lỗi có safe-area và lối về trang chủ), manifest có icon 512 mặc định (`public/icon-512.png`, dấu Moov cỡ gốc trên nền trắng), metadata `icons` của trung tâm khai đủ favicon lẫn apple-touch (Next thay cả khoá `icons`), hero ưu tiên "sắp mở" khi còn khoá chưa xuất bản còn hạn, `touch-manipulation` cho mọi nút, bóng đổ qua token, hàm link trung tâm dùng chung (`hub/centerLinks.ts`), "Bản đồ" là `/map` để menu Em không gọi `/api/student/home`. **U2:** xem mục "UI app học sinh" ở trên. **Review U2 (13/11):** bài đang học bỏ qua đề thi (chưa có phòng thi), `/map` báo riêng chưa đăng nhập, lỗi tải (có Thử lại) và khoá sắp mở, điện thoại có "Khoá học của em" (chặng, mô tả, hạn học) dưới con đường, icon trung tâm khai riêng favicon và apple-touch, `ProgressBar` dùng chung (thêm `trackClass`, `fillClass`), bỏ ép kiểu `as`. **U3:** xem mục trên. **Review U3 (13/11):** gửi lại (`replay`) vẫn tính ở màn hoàn thành, thanh đáy cao tối đa 60% màn hình và trang chừa đúng chiều cao của nó (`--action-bar`), độ chính xác chỉ tính lần làm đầu (`counted`), heading Markdown theo cỡ chữ nội dung, `CoursePanel` dùng `useId`, "Bài tiếp theo" bỏ bài rỗng và đề thi, ô MATCH gọn trên điện thoại (`compact`), vùng đọc kết quả luôn có sẵn cho trình đọc màn hình, nộp bài không tải lại sườn khoá ngay (`refetchType: 'none'`), `/map` chỉ đọc danh sách khoá khi cần. **U4:** xem mục trên.  **U1:** vỏ app theo bộ v3: font Lexend/Inter (`shared/fonts.ts`, dùng chung với trang công khai), màu logo Moov (`site-*`), màu trung tâm chỉ còn ở logo và tên (Figma v3 dùng màu Moov cho cả app; chờ sếp xác nhận). Hai nhóm route: `(hub)` (trang chủ `/`, menu Em `/me`) có thanh trên kiểu V1-01 (nút đổi trung tâm, Trang chủ, Bản đồ, chuỗi ngày, XP, Em) và thanh dưới trên điện thoại (Trang chủ, Bản đồ, Em); `(plain)` (kích hoạt, khoá học, bài học) có thanh gọn tới khi làm U2–U4. Trang chủ: thẻ "Học tiếp" navy (bài, chặng, tiến độ khoá, hành tinh của thế giới), "Thế giới của em" (lưới 3 cột, điện thoại cuộn ngang; khoá hết hạn xám; khoá đã kích hoạt mà chưa xuất bản là thẻ "Sắp mở", lấy từ `/api/student/enrollments` vì `/api/student/home` bỏ qua khoá chưa xuất bản), chuỗi ngày (chỉ tô các ngày nằm trong chuỗi hiện tại: api không trả lịch từng ngày), ô "Có mã khoá học mới?" chuyển sang `/activate?code=`. Menu Em: hồ sơ (biệt danh hoặc liên hệ dạng che, chuỗi ngày), trung tâm của em, ngôn ngữ, thiết bị, đăng xuất. Đổi trung tâm là mở trang của trung tâm đó (mỗi trung tâm một origin). Manifest theo trung tâm ở `app/manifest.webmanifest/route.ts` (đọc host; trang Moov 404), `apple-touch-icon` và `appleWebApp` ở layout học sinh. Thế giới của khoá: V27 `courses.world` (Studio chọn, học sinh thấy sau khi xuất bản lại, snapshot schema 4), chưa chọn thì web băm id khoá (`shared/worlds.ts`). Không làm (GĐ2 hoặc chưa có trong api): Nhiệm vụ, Sổ tay, Thông báo, Cửa hàng, Kiểm tra trình độ, cấp độ (Lv), ảnh avatar, âm thanh hiệu ứng, chế độ phụ huynh. Icon mặc định 512px cho manifest của trung tâm chưa có logo: bản gốc `moov-mark.png` chỉ 240px, cần bản lớn hơn. Kiểm tra: 653 test api, lint, typecheck, build, e2e 78/78 (39 kịch bản × 2 kích thước) |
| DIALOGUE (api) | Xong (7/11) | Migration V13 (`ck_activities_type`). Kịch bản một đường thẳng, không rẽ nhánh: lượt `PARTNER` có lời (tuỳ chọn audio), lượt `STUDENT` có 2 đến 4 câu, đúng một câu đúng; tối đa 20 lượt, cần ít nhất một lượt của học sinh. Nộp cả hội thoại một lần (`{"choices": {"<id lượt>": "<id câu>"}}`, đủ mọi lượt của học sinh), điểm theo tỉ lệ lượt đúng; đáp án đúng, kết quả từng lượt và lời giải chỉ trả sau khi nộp. Học sinh nhận lời nhân vật (công khai) và câu chọn không có cờ `correct`. Test: codec 2, scorer 2, `LearningIT` 1 (đáp án gài `EXPL-DLG-secret`). 496 test api xanh. Player web ở U5 (14/11), editor web ở A6 (15/11) |
| EXAM, WRITING: Studio (api, B4a) | Xong (7/11) | Migration V14. Bài học EXAM có `time_limit_minutes` (1–300; không gửi thì giữ giờ đang có, hoặc setting `exam.default_minutes` = 30; bài học thường không có giờ, gửi giờ là 400 `LESSON_INVALID`). Bài tập có `section` (phần, kỹ năng) tuỳ chọn, chỉ trong bài học EXAM. Loại WRITING (đề + gợi ý `maxWords`, không chấm, điểm 0) chỉ trong bài học EXAM. Bài học đã có bài tập thì không đổi loại được (409 `LESSON_NOT_EMPTY`). Snapshot `schema: 3` có `timeLimitMinutes` và `section`. Học sinh KHÔNG mở hay chấm từng bài của đề thi (409 `EXAM_ONLY`); sườn khoá có giờ làm bài. Test: `ExamStudioIT` 6, codec 1, scorer 1. 504 test api xanh. Giao diện soạn đề, bài viết ở A6 (15/11) |
| EXAM, WRITING: làm bài thi (api, B4b) | Xong (7/11) | Migration V15 (`exam_attempts`, setting `exam.starts_per_hour` 20, `exam.grace_seconds` 30, `exam.saves_per_hour` 3000). `POST /api/student/courses/{c}/lessons/{l}/exam/start` (bắt đầu hoặc mở lại lần đang làm: cùng `deadlineAt`, câu đã lưu còn nguyên; kèm `serverNow` để căn đồng hồ), `PUT /api/student/exams/{id}/answers/{activityId}` (lưu nháp, không chấm, không trả gì), `POST /api/student/exams/{id}/submit`, `GET /api/student/exams/{id}`. Đề phát đã bỏ đáp án, chia phần theo `section` (bài không đặt phần vào phần chung). Nộp chấm cả đề theo bản đề lúc bắt đầu thi (xuất bản lại giữa chừng không đổi đề đang thi), trả điểm theo phần, kết quả từng bài kèm đáp án đúng; bài viết lưu cho giáo viên xem, không vào điểm (`ungradedAnswers`). Hết giờ (quá `deadlineAt` cộng 30 giây dung sai): lưu bị từ chối 409 `EXAM_TIME_UP` và server tự nộp phần đã lưu, chấm lười khi học sinh quay lại (không job nền). Từng bài ĐÃ TRẢ LỜI của đề ghi vào `activity_attempts` và `activity_progress` như bài thường nên bài học thi tính vào tiến độ (bài bỏ trống không ghi gì, chỉ hiện 0 điểm trong kết quả); thi lại được, chỉ lần thi đầu tính điểm và huy hiệu. Test `ExamIT` 15 (gồm hết giờ, dung sai, bản đề khoá, tách học sinh và trung tâm, nộp song song). 515 test api xanh. Chưa có giao diện thi |
| Gamification (api, B5) | Xong (7/11) | Migration V16 (`student_stats`, `student_badges`, `weekly_xp`, `centers.leaderboard_enabled`). XP = điểm lần làm ĐẦU của mỗi bài tập (kể cả bài trong đề thi), cộng ngay trong transaction ghi lần nộp, không bao giờ cộng hai lần. Streak = số ngày liên tiếp có nộp bài, ngày theo múi giờ của trung tâm; chuỗi đứt thì đọc ra 0. Huy hiệu viết trong code: `FIRST_ACTIVITY`, `STREAK_3/7/30`, `COURSE_25/50/100` (theo khoá, mốc vừa vượt), `EXAM_PERFECT` (theo đề thi). Kết quả nộp bài có thêm `xpGained`, `streak`, `newBadges` (kết quả đề thi cũng vậy). `GET /api/student/progress` (XP, streak, XP tuần, huy hiệu, biệt danh), `GET /api/student/leaderboard?courseId=` (top 20 tuần này của trung tâm hoặc của khoá, kèm dòng của chính học sinh dù ngoài top), `PUT/DELETE /api/student/nickname` (chữ, số, khoảng trắng, `_`, `-`; 2–20 ký tự; không '@', không quá 4 chữ số; duy nhất trong trung tâm, không phân biệt hoa thường). Chỉ học sinh có biệt danh mới vào bảng xếp hạng, và bảng chỉ hiện biệt danh. `GET/PUT /api/admin/leaderboard` (OWNER) tắt bảng xếp hạng. Cả ba endpoint của học sinh chỉ cần đăng nhập, không qua cổng "máy đang học". Test: `GamificationIT` 11, `ExamIT` thêm 2. 532 test api xanh. Bảng xếp hạng chỉ mở cho học sinh có khoá ở trung tâm; `EXAM_PERFECT` chỉ cho lần thi đầu. Chưa có giao diện, chưa có "thanh năng lượng" phía api (tính từ tiến độ bài học ở client) |
| Báo cáo giáo viên: xem (api, B6a) | Xong (7/11) | Module mới `report`, chỉ ghép dữ liệu từ API công khai của `code`, `learning`, `student`, `content`. `GET /api/admin/reports/students?courseId=&status=ALL\|ACTIVE\|EXPIRED&page=&size=` (TEACHER): mỗi dòng là một học sinh ở một khoá: liên hệ DẠNG CHE (học sinh không có tên thật; giáo viên đối chiếu bằng đuôi số, biệt danh và nhãn lớp của lô mã), khoá, hạn, lần học cuối, bài đã làm trên tổng, XP, streak. `GET /api/admin/reports/students/{studentId}/courses/{courseId}`: từng bài học và bài tập với điểm lần đầu, lần tốt nhất, số lần làm, kèm các lần thi và điểm theo phần. `GET /api/admin/reports/exam-attempts/{id}`: kết quả từng bài và bài viết của học sinh (để giáo viên chấm tay phần Viết). Mọi truy vấn lọc theo trung tâm của host. Test `ReportIT` 5. 537 test api xanh |
| Báo cáo giáo viên: xuất Excel bằng job nền (api, B6b) | Xong (7/11) | Migration V17 (`export_jobs`, settings `report.exports_per_hour` 10, `report.max_export_rows` 50000, `report.export_ttl_hours` 24). `POST /api/admin/reports/exports` {courseId?, filter ALL\|ACTIVE\|EXPIRED} trả 202 ngay, `GET /api/admin/reports/exports` (20 job gần nhất) và `/{id}`: khi DONE có `downloadUrl` (URL ký 10 phút, gọi lại để lấy URL mới). Worker dựng file nền theo trang 500 dòng vào thư mục tạm rồi đẩy lên storage riêng tư (`reports/<trung tâm>/<job>.xlsx`); nhận việc bằng `FOR UPDATE SKIP LOCKED`, một job một lần mỗi instance, mỗi trung tâm một job đang chờ hoặc chạy (409 `EXPORT_IN_PROGRESS`), lỗi thử lại tối đa 3 lần, quá `max_export_rows` thì FAILED ngay (`TOO_LARGE`). File hết hạn thì purger xoá và đặt `EXPIRED`. Hai sheet: "Học sinh" và "Đề thi theo phần"; mọi ô là chuỗi hoặc số (không công thức), liên hệ dạng che, giờ theo múi giờ trung tâm. TEACHER và OWNER đều dùng được. Sau review B6: quét keyset hai lượt với một mốc `asOf`, gia hạn khoá từng trang, job chết quá 3 lần thì FAILED, 409 không tốn hạn mức, dòng đề thi khoá theo (học sinh, khoá), scheduler pool 4. Test `ExportIT` 12. 549 test api xanh. Chưa có giao diện |
| Nạp VNPAY | Xong api (B8, 11/11), chưa thử với sandbox VNPAY thật | Tạo đơn, IPN, đối soát querydr (job + Moov admin bấm tay), cộng credit đúng một lần. Giao diện xong 15/11 (A4: Ví, nạp, trang kết quả; thử đầu cuối ở dev bằng IPN ký giả; A5: Moov admin xem mọi đơn và đối soát tay ở màn Đơn nạp). Cần merchant sandbox (TmnCode, HashSecret, IP máy chủ VNPAY) để thử đầu cuối, nhất là chữ ký phản hồi querydr |
| Mức nạp tối thiểu (api, B9) | Xong (11/11) | Migration V20 (`centers.code_issuing_blocked_reason`, `min_topup_reminders`). Job `MinTopupService` chạy hằng ngày 02:15 giờ Việt Nam (`pg_try_advisory_xact_lock`): kỳ tính từ ngày tạo trung tâm, credit `TOPUP` cộng dồn, mỗi kỳ quá `grace_days` mà chưa đủ `min_topup.credits` thì bật `code_issuing_blocked` lý do `MIN_TOPUP`; nạp đủ (hoặc được miễn, hoặc setting `credits=0`) thì tự gỡ. Nhắc một email mỗi kỳ cho chủ trung tâm (`min-topup-reminder`, vi/en); email đi qua `email_outbox`. Moov admin miễn/bỏ miễn: `PATCH /api/moov-admin/centers/{id}/min-topup-exempt` (bắt buộc lý do, ghi nhật ký). Cờ do lý do khác không bị job gỡ. Test `MinTopupIT` 7 + template. 629 test api xanh. Giao diện: màn Ví và khối khoá tạo mã (A4), công tắc miễn và danh sách sắp quá hạn của Moov admin (A5) |
| B10: CLOSED phía học sinh, gỡ nội dung, reset thiết bị, tổng quan Moov admin (api) | Xong (11/11) | Migration V21 (`courses.removed_at`). **CLOSED:** có test học sinh vẫn xem trang chủ, khoá, bài và nộp bài khi trung tâm CLOSED. **Gỡ nội dung:** `POST /api/moov-admin/content/courses/{id}/remove` xoá mềm khoá (giữ bản xuất bản/mã/báo cáo), bỏ khỏi kho, chặn phát mã mới, chặn học sinh tải; mã chưa dùng của khoá bị gỡ trả 409 `COURSE_NOT_AVAILABLE` và vẫn AVAILABLE; gửi email mã đó bị chặn (`CODE_NOT_SENDABLE`). `POST /api/moov-admin/content/media/{id}/remove` xoá media khỏi mọi bài, xoá file, trả quota, ghi nhật ký; media chỉ còn trong khoá bị gỡ vẫn xoá được bởi trung tâm. **Reset thiết bị:** `POST /api/admin/students/{id}/devices/reset` (TEACHER, chỉ học sinh đã có hồ sơ ở trung tâm), xoá mềm `removed_by='CENTER'`, không tính lượt tự xoá. **Tổng quan:** `GET /api/moov-admin/overview` (trung tâm, lô, mã tạo/kích hoạt, học sinh). Test: `ContentModerationIT` 4, `StudentAdminDeviceIT` 2, `MoovOverviewIT` 1, `ActivationIT` thêm 1, `LearningIT` thêm 1. Giao diện: reset thiết bị (A2), tổng quan và gỡ nội dung (A5, 15/11) |

**Số liệu:** api có 32 migration (V1–V32), 735 test xanh (16/11, lần chạy đầy đủ sau mọi sửa theo review). Lúc xong B10: 21 migration, 629 test (11/11). Đã chạy thật trên api dev: tải logo qua Tomcat, giới hạn 2MB trả 413, icon phát đúng. Web lint, typecheck và build xanh; e2e 110/110 (55 kịch bản × 2 kích thước, 16/11).

**Rủi ro đang mở:**
- ~~`ZnsOtpSender` chưa chạy với Zalo thật~~: hết rủi ro, code đã xoá (19/11: bỏ đăng nhập SĐT và Zalo ZNS, học sinh chỉ đăng nhập bằng email; plan GĐ2, Lát 0).
- `MOOV_PII_KEY` (mã hoá SĐT và email học sinh) phải sinh ở prod và sao lưu riêng, ngoài backup DB: mất khoá là mất khả năng đọc dữ liệu đã lưu và học sinh không đăng nhập lại được bằng SĐT/email cũ.
- Chưa thử trên máy thật: quét QR từ thẻ in, cookie của app cài ra màn hình chính trên iOS (mục 7.3).
- Điều khoản chỉ là bản nháp `draft-1`, chờ luật sư (mục 3).
- `GcsFileStorage` (16/11) mới thử trên GCS giả trong RAM (`google-cloud-nio`) và kiểm chữ ký URL bằng khoá công khai; tầng HTTP thật của thư viện chưa chạy lần nào. Dựng bucket (`infra/README.md` bước 4) rồi thử tải logo, tải ảnh/audio, phát bằng URL ký, xoá, xuất Excel trước khi mở cho trung tâm. File riêng tư phát từ `storage.googleapis.com` không có `nosniff` và CSP sandbox (GCS không gắn được; chủ dự án chấp nhận 16/11, lý do ở `GcsFileStorage`).
- Hạ tầng và việc bên kinh doanh ở mục 3 (VNPAY, VM; Zalo ZNS đã bỏ 19/11) chưa bắt đầu; VNPAY cần thời gian duyệt từ bên ngoài, chậm sẽ ảnh hưởng tuần 2 và 7.
- Trạng thái trung tâm `SUSPENDED`/`CLOSED` đã chặn tạo lô mã và sửa bài trong Studio (`CENTER_NOT_EDITABLE`), chặn kích hoạt mã mới; học sinh vẫn học tới hết hạn mã (đã có test B10). Chưa chặn đăng nhập quản trị.

**Còn thiếu của Giai đoạn 1** (ghi 2026-11-05, cập nhật 2026-11-16; việc xong thì xoá dòng ở đây và ghi vào bảng trên):

Tuần 3 (Studio) còn lại:
- [x] `GcsFileStorage` (16/11): `putPublic`, `putPrivate` (resumable từng khúc 2 MiB), `deletePrivate`, `signedUrl` (V4 ký trên máy, hạn 1 giờ). Không gắn được `nosniff` và CSP sandbox (chủ dự án chấp nhận: khác origin). Còn: dựng bucket và chạy thử với bucket thật (`infra/README.md` bước 4).
- [x] Dọn file mồ côi trong storage riêng tư (16/11): media ghi dấu TRƯỚC khi tải lên và trong transaction xoá dòng (V31 `media_file_intents`), `MediaFileJanitor` mỗi giờ chỉ xử lý dấu quá hạn, không bao giờ duyệt cả bucket (review: DB không khớp bucket sẽ xoá hàng loạt). Báo cáo: `failPoisonJobs` xoá file theo key suy ra từ id job.
- [x] CSP cho web (6/11): `web/src/shared/csp.ts`, gắn nonce theo từng request ở `proxy.ts`. Chưa thử với bucket GCS thật.
- [x] Chuyển bài sang module khác (18/11): `PUT /api/admin/courses/{id}/lessons/{lessonId}/move` nhận `targetModuleId` và thứ tự mới của module đích (đã gồm bài này, lệch danh sách thì 409 `ORDER_STALE`, đầy thì 409 `LESSON_LIMIT`), module nguồn đánh số lại; Studio có ô chọn chặng ở mỗi bài (không kéo thả giữa hai danh sách, để dùng được bằng bàn phím và trên điện thoại). Test: `StudioTreeIT`, e2e `studio.spec.ts`.
- [ ] Thử kéo bằng ngón tay và nghe audio trên điện thoại thật.
- [ ] Sếp xác nhận: TEACHER được xuất bản và xoá media (mặc định hiện tại).

Các tuần sau (chưa bắt đầu, chi tiết ở mục 6):
- [x] Tuần 4: editor và player web cho 7 loại bài; KaTeX, đồ thị; CSP; e2e cả luồng giáo viên soạn, học sinh làm bài (6/11). Phần còn lại ở mục "Làm tiếp ngày mai".
- [x] Thiết kế UX/UI trên Figma, bộ v3 (7/11).
- [x] Tuần 5: api (B1–B4) và giao diện xong: app học sinh (trang chủ, danh sách khoá, bản đồ bài học, menu chuyển trung tâm, manifest PWA, giao diện trẻ em, DIALOGUE, phòng thi; U1–U5, 13–14/11), Kho Moov (A1, 14/11), Studio soạn DIALOGUE, đề thi, WRITING (A6, 15/11).
- [ ] Tuần 6: api (B5–B7) và giao diện xong: bảng xếp hạng, hồ sơ, huy hiệu (U6, 14/11), báo cáo và xuất Excel (A2, 14/11), gửi mã cho phụ huynh (A3, 15/11). Còn bên nội dung nhập 2 khoá kho.
- [ ] Tuần 7: api nạp VNPAY, job mức nạp tối thiểu, CLOSED phía học sinh, gỡ nội dung, reset thiết bị và tổng quan Moov admin đã xong (B8–B10); giao diện Ví và nạp credit (A4) và Moov admin (A5) xong 15/11; rà tiếng Việt và Anh, rà bảo mật xong (18/11), load test k6 đã chạy ở máy dev (còn lần chạy trên VM thật). Backup DB: `infra/backup-db.sh` (dump, đọc lại cả bản dump bằng `pg_restore -f /dev/null`, tải lên bucket VM không xoá hay ghi đè được, tải bù bản lỗi, giữ 30 ngày), đã thử dump và khôi phục với DB dev (16/11); còn bật cron trên VM.
- [ ] Tuần 8: 5 trung tâm pilot, UAT.

Chặn prod, không thuộc tuần nào:
- [x] ~~Gửi OTP qua Zalo ZNS (16/11, `ZnsOtpSender`, token OA xoay vòng ở `zalo_oa_tokens` V32)~~. Bỏ 19/11: code đã xoá, bảng xoá ở V39 (19/11: bỏ đăng nhập SĐT và Zalo ZNS, học sinh chỉ đăng nhập bằng email; plan GĐ2, Lát 0).
- [ ] SMS dự phòng (plan cho lùi sang 1/2027).
- [x] VM GCP, DNS Cloudflare, TLS wildcard, deploy (19/11): VM `moov-app` e2-small (2GB, thêm swap 2GB; chưa có người dùng, nâng khi cần), IP tĩnh 136.110.63.42, `app` và `*.app` là A record DNS only, cert wildcard Let's Encrypt qua Caddy DNS-01, workflow Deploy xanh. Chạy với `MOOVAPP_OTP_SENDER=off` (chưa có Zalo, học sinh đăng nhập bằng email) và VNPAY sandbox (chỉ để tự thử; tắt trước khi có trung tâm thật). Còn: gỡ bản tạm trên Vercel, cron backup DB, k6 trên VM này.
- [x] Trang giới thiệu và danh bạ trung tâm cho phụ huynh (12/11, bản đầu; nội dung chữ chờ bên kinh doanh).
- [ ] Điều khoản thật (luật sư duyệt) thay `draft-1`.
- [ ] Thử gửi email thật qua SMTP của MoovPark (OTP, đặt mật khẩu, mời giáo viên). 19/11: email đặt mật khẩu Moov admin đầu tiên đã gửi (`SENT`).
- [ ] Thử trên iPhone (Safari và app đã cài) và Android tầm trung: quét QR từ thẻ in, cookie tách riêng của iOS, audio khi im lặng.
- [ ] Sinh `MOOV_PII_KEY` ở prod và sao lưu riêng. 19/11: đã sinh trên VM; CHƯA sao lưu ra ngoài VM (chủ dự án hoãn), phải làm trước pilot.
- [ ] Việc bên kinh doanh ở mục 3 (VNPAY merchant, PayPal, SPF/DKIM, danh sách 5 trung tâm pilot): VNPAY cần thời gian duyệt, chậm sẽ ảnh hưởng tuần 7.
- [ ] Nhỏ, để sau: ngưỡng IP khi kích hoạt mã (sếp quyết); CI kiểm tra `schema.d.ts` lệch api; đưa e2e vào CI.

## Web công khai (12/11)

Chủ dự án chọn làm trang công khai trước app học sinh. Trang phục vụ hai nhóm: trung tâm, nhà giáo dục (khách thuê app) và phụ huynh, học sinh (tìm trung tâm đang dùng Moov App).

**Phân biệt hai nhóm:** trang không đoán và không theo dõi người xem. Người xem tự chọn: thanh trên của mọi trang công khai có công tắc "Dành cho trung tâm / Dành cho phụ huynh"; trang chủ mở bằng màn đầu cho học sinh và phụ huynh, kế đó là khối navy cho trung tâm (`#trung-tam`). Chưa có link riêng cho quảng cáo phụ huynh (`/?for=parent` trong thiết kế đầu chưa làm); quảng cáo phụ huynh dùng thẳng `/parents`. Phụ huynh không có tài khoản ở `app.moovpark.com`: thẻ trung tâm dẫn sang `<slug>.app.moovpark.com`, nơi kích hoạt mã và đăng nhập. Đăng ký, đăng nhập nhân sự chỉ nằm ở khu trung tâm.

**Đã làm:**
- Api (module `center`, V22): cột `centers.directory_listed` (mặc định tắt), `directory_description`, `directory_region`, `directory_subjects` (jsonb). `GET /api/public/directory` (không theo host; `q`, `region`, `subject`, `page`, `size` tối đa 48; 120 lượt/phút mỗi IP) chỉ trả trung tâm `kind = CENTER`, `status = ACTIVE`, đã bật. `GET`/`PUT /api/admin/directory` chỉ OWNER; bật cần giới thiệu và khu vực (400 `DIRECTORY_INCOMPLETE`); trung tâm MOOV không bật được (400 `DIRECTORY_NOT_AVAILABLE`); không nhận `<`, `>`. Test `DirectoryIT`.
- Web: `web/src/app/platform/(site)/` (trang chủ, `/parents`), `web/src/features/public-site/ui/`, màn `/admin/directory` (`DirectoryScreen`), `robots.ts`, `sitemap.ts`, đổi ngôn ngữ vi/en bằng cookie `NEXT_LOCALE`. Danh bạ render ở server, bộ lọc nằm trên URL. E2E `public-site.spec.ts`.
- Caddy gửi `X-Client-IP` cho cả web: server của web gửi lại header này khi gọi danh bạ, để hạn mức tính theo người dùng.
- Mockup: `docs/design/v5/30-web-cong-khai.html` (4 màn). Chưa đẩy lên Figma (phiên đó không có `html_to_figma`).

**Trang chủ theo Figma (12/11, chiều):** trang chủ dựng lại theo frame "V0-07 Landing" và "V0-08 Landing mobile" của bộ v3 (nguồn `docs/design/v3/00-nen-tang.html`; không đọc được qua Figma MCP vì hết hạn mức gói Starter). Thứ tự: màn đầu cho học sinh và phụ huynh, dải 4 điểm chính, khối navy cho trung tâm (`#trung-tam`), thế giới học, học như chơi game, ba bước, bảng giá, câu hỏi thường gặp. Bỏ so với frame: ô Pass Code toàn hệ thống (GĐ2, thay bằng nút "Xem các trung tâm"), Đấu trường (GĐ3), AI Credit, PayPal, Stripe, 3 ngôn ngữ FR/JA/KO, và mọi con số giá (1 USD/mã, 20–50 USD, 50 USD/tháng: chưa chốt). Công tắc "Dành cho trung tâm" ở thanh trên dẫn tới `/#trung-tam`.

**Sau `/code-review` (12/11):** tìm và xếp theo tên phụ huynh thấy trên thẻ (tên app); chữ người dùng gõ được bỏ ký tự điều khiển và đưa về NFC trước khi lưu và so khớp; hạ chữ thường làm ở Postgres cho cả hai vế; bộ lọc khu vực, môn giới hạn 40 giá trị dùng nhiều nhất; web giới hạn `page` và chuyển về trang cuối khi vượt; `useOrigin` tách sang `shared/useOrigin.ts`.

**Đợt 2 sau review (12/11, V23):**
- Moov admin gỡ một trung tâm khỏi danh bạ: cột `centers.directory_blocked`, `GET`/`PUT /api/moov-admin/centers/{id}/directory` (`{blocked, reason}`, ghi `audit_log` `center.directory_block`). Tách khỏi `directory_listed`: lựa chọn và nội dung của trung tâm giữ nguyên, bỏ gỡ là hiện lại. Chủ trung tâm thấy thông báo ở `/admin/directory`. Web: khối "Danh bạ công khai" ở trang chi tiết trung tâm của Moov admin.
- Hai con số chuyển sang `platform_settings`: `directory.searches_per_minute` (120), `directory.max_subjects` (6). Vượt số môn: 400 `DIRECTORY_TOO_MANY_SUBJECTS`. Api trả `maxSubjects` kèm cấu hình cho form.
- Bộ lọc khu vực, môn cache trong bộ nhớ 60 giây, xoá khi chủ trung tâm lưu danh bạ hoặc Moov admin gỡ. Đổi trạng thái trung tâm thì bộ lọc trễ tối đa 60 giây (danh sách thì đúng ngay). Cache nằm trong một tiến trình api: chạy nhiều bản api thì mỗi bản một cache.
- Hạn mức theo IP: server của web gửi `X-Client-IP`, không có thì `X-Real-IP`, rồi địa chỉ cuối của `X-Forwarded-For`. Sau Caddy của dự án header đầu luôn có. Web chạy sau proxy khác vẫn tính theo người dùng nếu proxy đó ghi một trong hai header sau; không có header nào thì mọi lượt xem chung hạn mức của IP web.

**Khác với thiết kế:** dùng font Be Vietnam Pro của web (thiết kế vẽ bằng Lexend/Inter); chữ trên nút cam là navy đậm (chữ trắng không đủ tương phản); thẻ trung tâm là một link, mở cùng thẻ trình duyệt; không nhớ lựa chọn vai trò bằng `localStorage`. Đường dẫn danh bạ là `/parents`.

**Làm giống Figma (13/11, ở `main`):** chủ dự án thấy trang chưa giống bộ v3 trên Figma và chọn: làm giống Figma, chỗ nào không làm được thì theo đề xuất. Đã so từng khối bằng ảnh chụp frame V0-07 (1440) và V0-08 (390) dựng từ `docs/design/v3/00-nen-tang.html` cạnh ảnh trang thật.
- Giống Figma: thanh trên (logo, menu Học sinh / Nhà giáo dục / Thế giới học / Bảng giá / Câu hỏi, VI/EN, nút Studio Builder, Đăng ký trung tâm; điện thoại có nút ngôn ngữ và menu), màn đầu có ô Pass Code, dải 4 điểm, khối navy 3 thẻ (1-1-1 Credit, Bảo mật bài giảng PWA, Tạo đề thi No-Code), 8 thế giới cuộn ngang có mũi tên và chấm, 4 thẻ game (có Đấu trường), ba bước có số và đường nối, 3 thẻ giá (1 USD/mã, 20–50 USD/mã, AI Credit 80/20) và dòng phương thức thanh toán, 5 câu hỏi, chân trang sáng "© Moov Park Holdings". Bản điện thoại theo V0-08 (tiêu đề và mô tả ngắn, ba dòng gọn, bảng giá dạng bảng). Font Lexend + Inter chỉ ở trang công khai.
- Ô Pass Code chạy thật: `POST /api/public/codes/lookup` (V25, 10 lượt/phút mỗi IP) trả trung tâm của mã, web chuyển sang `<slug>.app.moovpark.com/activate?code=...` điền sẵn mã. Nút "Quét QR" chỉ hướng dẫn mở camera điện thoại (QR trên thẻ đã là link tới app trung tâm). Dưới ô có link "Xem các trung tâm dùng Moov App".
- Tìm danh bạ không cần dấu: hàm SQL `vn_fold` (V25), "ha noi" ra "Hà Nội".
- Khác Figma theo đề xuất: nhãn GĐ2/GĐ3 thành "Sắp ra mắt"/"sắp có", bỏ nhãn GĐ1; VietQR, PayPal, Stripe ghi "sắp có" (B8 mới có VNPAY); chỉ VI/EN (thiết kế có FR/JA/KO); chữ trên nút cam màu navy đậm và nhãn nhỏ cam đậm hơn (tương phản 4,5:1); không có ghi chú dev; chân trang chưa có Điều khoản, Chính sách bảo mật, Liên hệ (chưa có nội dung); điện thoại vẫn có khối game (vuốt ngang) và câu hỏi thường gặp, nhưng ẩn dải 4 điểm như V0-08. `/parents` không có frame trên Figma: đổi sang cùng font, màu, nút, thẻ của bộ v3.
- **Giá trên trang (chủ dự án chọn 13/11: lấy nguyên Figma, hardcode trong `messages/*.json`; trái quy tắc 8 của AGENTS nên phải khớp lại khi sếp chốt giá thật):** giá lệch setting: `topup.vnd_per_credit` đang 1.000 VND/credit (trang ghi 1 credit = 1 USD), `min_topup` đang `credits: 0` (trang ghi nạp tối thiểu 50 USD/tháng, quá 30 ngày khoá tạo mã). "Xong chặng mở rương" và "AI sinh bài" là tính năng chưa có trong api.

**Trang riêng và header (13/11, chiều):** chủ dự án muốn các mục menu là trang thật như `/parents`, không phải anchor. Header còn 4 mục: Học sinh (`/parents`), Nhà giáo dục (`/educators`), Thế giới học (`/worlds`), Bảng giá (`/pricing`). Câu hỏi thường gặp bỏ khỏi menu, nằm ở trang chủ (tiêu đề "Câu hỏi thường gặp", có JSON-LD FAQPage). Trang chủ giữ bố cục Figma, mỗi khối có link "Xem chi tiết" sang trang riêng. Header trang chủ trong suốt đè lên hero lúc ở đầu trang, cuộn xuống có nền trắng và dính theo; các trang khác nền trắng và dính. Bỏ mọi nhãn nhỏ đầu section. Hero theo tỉ lệ 16:9 của ảnh từ màn 1280 để không cắt ảnh.

**Tách hai khu (13/11, tối):** chủ dự án muốn phụ huynh và học sinh không thấy phần của trung tâm. Chọn: hai khu cùng tên miền, mỗi khu header/footer riêng; tính năng chưa có thì giữ và ghi "Sắp ra mắt".
- Khu gia đình: `/` (màn đầu Pass Code, 8 thế giới, học như chơi game, ba bước bắt đầu, "Con học an toàn", 8 câu hỏi của phụ huynh), `/parents` (bỏ khối "Bạn là chủ trung tâm?"), `/worlds` (một chặng học diễn ra thế nào, 8 thế giới, 8 dạng bài chọn được để xem hình minh hoạ, game), `/worlds/<slug>` (8 trang: bản đồ của thế giới, khoá mẫu ba chặng ghi rõ là ví dụ, thế giới trước/sau), `/start` (ba bước, cài app ra màn hình chính trên iPhone và Android, luật thiết bị và gia hạn). Header: Tìm trung tâm, Thế giới học, Bắt đầu học, nút "Nhập mã thẻ" (`/#pass-code`). Không có Studio, đăng ký trung tâm, credit hay giá; lối sang khu trung tâm chỉ là link "Dành cho trung tâm" ở chân trang.
- Khu trung tâm: `/educators` (ba thẻ, ba bước credit tới học sinh, giá tóm tắt, cách lên danh bạ, 6 câu hỏi của trung tâm), `/educators/features` (tính năng theo ba nhóm việc), `/educators/pricing` (chuyển từ `/pricing`, đường cũ trả 308). Header: Tổng quan, Tính năng, Bảng giá, Studio Builder, Đăng ký trung tâm.
- Ghi "Sắp ra mắt": rương thưởng xong chặng, trung tâm chọn thế giới cho khoá, Đấu trường, AI; ở `/educators/features` các phần có api nhưng chưa có màn quản trị (Kho Moov B1, báo cáo B6, gửi mã qua email B7, nạp VNPAY B8). Bỏ câu "giáo viên chọn thế giới cho khoá", "xong chặng mở rương", "có sẵn kho giáo trình" khỏi chỗ viết như đã có.
- "Trong mỗi bài có gì" ở `/worlds`: mỗi dạng bài là một màn làm bài thu nhỏ theo frame V1-05 tới V1-16 của Figma v3 (thanh tiến độ, thẻ câu hỏi, dải phản hồi có robot); trắc nghiệm chọn được, thẻ từ lật được. Ảnh đảo, avatar, robot gợi ý/buồn chuyển từ `docs/design/assets` sang `web/public/site/*.webp`.
- Ô Pass Code gõ được bằng bộ gõ có soạn chữ (Telex/VNI, bàn phím điện thoại): trước đây ô viết hoa và chèn gạch giữa lúc bộ gõ đang soạn nên nuốt hoặc lặp ký tự; giờ chỉ chuẩn hoá khi bộ gõ chốt chữ (e2e có ca bộ gõ giả qua CDP).
- **Deploy tạm web lên Vercel (13/11, chủ dự án chọn):** api chưa lên prod được (thiếu `GcsFileStorage`, gửi OTP thật) nên chỉ deploy trang công khai, chạy ở chế độ chưa có backend (`SITE_WITHOUT_API=true`, `features/public-site/apiMode.ts`): không trang nào gọi api; Pass Code thành hướng dẫn quét QR, danh bạ báo sắp mở, đăng ký trung tâm thành nhắn Zalo, ẩn Studio, `/register`, `/login`, `/moov-admin`... chuyển sang `/contact`. App của trung tâm (`<slug>.app.moovpark.com`) không chạy trên Vercel (wildcard hai cấp, mục 4.3). Không mở api local ra internet (khoá JWT dev nằm trong repo). Khi api lên VM: bỏ biến này và chuyển `app`, `*.app` về VM như mục 4.3; đây vẫn là cách deploy chính thức.
- `/educators/features` làm lại: mỗi nhóm tính năng một mảnh giao diện sản phẩm dựng bằng HTML với dữ liệu mẫu (`ui/EduFeatures.tsx`: điện thoại app mang thương hiệu trung tâm, cửa sổ Studio, lô mã và thẻ QR minh hoạ, bảng báo cáo, biểu tượng app trên màn hình chính), thêm nhóm bảo vệ dữ liệu và vận hành. Báo cáo, gửi mã email, bảng xếp hạng bật/tắt, nạp VNPAY, Kho Moov ghi "Sắp ra mắt" vì chưa có màn quản trị.
- Thanh trên trong suốt đè lên hero ở `/`, `/start`, `/educators`; logo thành bản trắng (lọc màu) khi nền tối, không còn ô trắng. Ảnh `web/public/site` xuất lại từ `docs/design/assets` ở gấp đôi kích thước hiển thị; ảnh hero và bản đồ gốc chỉ 1536x864 nên trên màn lớn vẫn hơi mềm: cần bản gốc lớn hơn (≥ 2880px) để nét hẳn.
**Trang riêng từng trung tâm, Lighthouse, hero (13/11, đêm; đã đẩy):**
- `/parents/<slug>` (api `GET /api/public/directory/{slug}`, cùng điều kiện `VISIBLE` và hạn mức với danh sách; slug sai dạng, chưa bật, bị gỡ, MOOV, SUSPENDED, CLOSED đều 404 `CENTER_NOT_FOUND`). Thẻ ở `/parents` giờ dẫn tới trang riêng; nút "Vào app của trung tâm" và "Nhập mã thẻ" nằm ở trang riêng. Có JSON-LD `EducationalOrganization`, canonical riêng, vào `sitemap.ts` (tối đa 20 trang danh bạ, api lỗi thì bỏ phần này). Chưa có backend thì trang này là 404. Trang không có trả 200 kèm noindex (như `/worlds/abc`, do `loading.tsx`). Test `DirectoryIT` (2 ca mới) và e2e `public-site.spec.ts`.
- Lighthouse mobile, bản production, throttling devtools: trang chủ 87, `/parents` 93, `/educators` 90, `/start` 90, `/worlds` 78, `/worlds/sky` 89; accessibility và SEO 100 ở mọi trang. Nguyên nhân LCP trang chủ trước đó 5,6 giây: 8 file Be Vietnam Pro preload ở mọi trang (không dùng ở trang công khai) giành băng thông của ảnh hero. Đã đặt `preload: false` cho Be Vietnam Pro ở `app/layout.tsx` (trang quản trị và app học sinh tải font lúc cần), Lexend và Inter chuyển sang bản biến thiên, nén lại ảnh `public/site` (4,8MB xuống 2,9MB), hero 184KB xuống 110KB, bản đồ thế giới có bản `-sm` 960px (`worldMapImg`). Còn LCP 3 giây ở trang chủ: ảnh hero vẫn là ảnh lớn nhất.
- Trang tài khoản (13/11, đêm): `/login`, `/register`, `/forgot-password`, `/set-password`, `/accept-invite`, `/centers` chuyển vào nhóm route `(site)/(auth)` (dùng font Lexend/Inter) và dựng lại theo ảnh chụp các frame Figma v3 (Đăng nhập Studio, Đăng ký trung tâm, Kiểm tra email, Nhận lời mời, Chọn nơi làm việc): CHỈ có thanh logo, không có thanh trên đầy đủ hay chân trang của trang công khai. `AuthSplit` (đăng nhập, đăng ký: cột ảnh trái `web/public/site/auth-login.webp`, `auth-register.webp` cắt bằng `docs/design/tools/auth_images.py`, form phải), `AuthCentered` (các màn còn lại). Ô mật khẩu có nút hiện/ẩn và thanh độ mạnh (`PasswordField`). Ô nhập, nút đổi dáng bằng vùng `.site-auth` ở `globals.css` (navy; cam ở đăng ký). **Figma có mà api chưa có nên chưa làm:** số điện thoại ở đăng ký, báo "địa chỉ còn trống" ngay khi gõ (cần endpoint kiểm tra slug), nút gửi lại link sau 48 giây, khối tên trung tâm và người mời ở màn nhận lời mời (cần endpoint đọc lời mời), số credit và số học sinh trên thẻ chọn nơi làm việc (`/api/me/centers` chưa trả), luật mật khẩu 10 ký tự có chữ và số (api chỉ đòi 8 đến 64). Thêm ô chọn ngôn ngữ app học sinh (api đã có `locale`). Còn thiếu so với sơ đồ V0-01: FR/JA/KO (GĐ2, chờ sếp).
- Hero: ảnh hero tràn cả chiều ngang ở điện thoại và tablet nhỏ (trước đây chỉ phủ tới 390px rồi để hở bên phải). Các ngôi sao lấp lánh trong ảnh hero thay bằng bộ icon hành tinh chủ dự án gửi (`docs/design/tools/swap_sparkles.py`, giữ ngôi sao cam trên đầu robot vì là phần của nhân vật). Ảnh hero gốc chỉ 1536x864: bản ≥ 2880px phải vẽ lại (Figma trang "Tài sản · Ảnh AI" có thể có bản gốc, MCP đang hết hạn mức); chưa làm.
- Chân trang có Điều khoản, Chính sách bảo mật, Liên hệ (13/11, `/terms`, `/privacy`, `/contact`, dùng chung hai khu). **Điều khoản và Chính sách bảo mật là bản nháp tự viết từ cách hệ thống đang chạy, có nhãn "chờ rà soát pháp lý" trên trang: luật sư phải duyệt trước pilot (mục 3)**; chưa có thời hạn lưu giữ dữ liệu, địa chỉ văn phòng, số điện thoại để ghi. Favicon Moov đã có ở mọi trang.
- `/start` và `/educators` dùng màn đầu tràn màn hình như trang chủ (`FullHero`). Thanh trên ở mọi trang luôn nền trắng, logo gốc không ô trắng: chủ dự án bỏ chế độ trong suốt đè lên hero (13/11). Thẻ trung tâm ở `/parents`: dải màu chính của trung tâm kèm hành tinh gợi môn học (`worldForCenter`, chỉ trang trí), logo nổi trên dải, khu vực, chip môn theo tông màu trung tâm, địa chỉ app; chip lọc môn có hành tinh nhỏ.
- Ảnh bản đồ 8 thế giới `web/public/site/world-map-<slug>.webp` chuyển từ `docs/design/assets/map-*.jpg`. Khoá mẫu từng thế giới (tên chặng, tên bài) là nội dung giới thiệu tự viết: sếp hoặc bên nội dung xem lại.
- Giao diện theo skill design-taste-frontend, giữ style Figma v3 đã duyệt (nút cam có gờ, khối navy, thẻ "lift"); máy đo `inspect.mjs` còn báo các mẫu đó và việc thiếu ảnh thật ở vài trang, chấp nhận vì là thiết kế đã duyệt và chưa có ảnh chụp app thật. Chuyển động cuộn bằng CSS (`.site-reveal`, chỉ dịch chuyển).

**Còn lại:**
- Chốt giá và cho setting khớp với trang (xem đoạn "Cần sếp chốt" ở trên); hình thật từ bên kinh doanh nếu có.
- Sếp xác nhận: chỉ trung tâm tự bật mới lên danh bạ; TEACHER không sửa được.
- SEO (12/11, tối): `metadataBase` ở layout `(site)` (từ `APP_DOMAIN`), canonical và Open Graph/Twitter qua `features/public-site/seo.tsx` (`pageMetadata`; canonical của `/parents` bỏ bộ lọc), ảnh `web/public/site/og.jpg` (1200x630, cắt từ `hero-worlds.webp`, chưa có chữ), JSON-LD: trang chủ `Organization` + `WebSite`, `/parents` `CollectionPage` + `ItemList`. Kiểm tay trang chủ ở dev: đủ thẻ. `/parents` và e2e mới (`public-site.spec.ts`, "canonical, Open Graph và JSON-LD") chưa chạy vì api và DB dev không chạy.
- ~~Api chưa có thế giới của khoá học~~ đã có (13/11, V27 `courses.world`, Studio chọn); đã bỏ nhãn "Sắp ra mắt" của câu "Trung tâm chọn thế giới cho từng khoá" ở `/worlds`.
- Rương thưởng xong chặng (Figma V1-14) chưa có trong api.
- ~~Địa chỉ liên hệ~~ đã có (13/11): email contact@moovpark.com, Zalo OA, Facebook, Instagram, YouTube ở `web/src/features/public-site/contact.ts`; hiện ở chân trang cả hai khu, khối "Con học an toàn" (trang chủ), khối hỗ trợ ở `/start`, nút "Nhắn Zalo tư vấn" ở `/educators/features` và `/educators/pricing`, JSON-LD `Organization` (`sameAs`, `contactPoint`).
- Xác nhận kho Moov có giáo trình Cambridge Starters tới PET (dải 4 điểm ở trang chủ đang ghi vậy).
- Khi app học sinh có giao diện thật: thay hình minh hoạ dạng bài và ảnh hero của các trang riêng bằng ảnh chụp app.
- Chưa có: văn bản Điều khoản và Chính sách bảo mật thật (bản nháp đã có, chờ luật sư, plan mục 3).
- Sau `/code-review` lần 2 (12/11, V24): bỏ cache bộ lọc SAU commit và không cất lại kết quả đọc dở (`facetsEpoch`); ô chọn khu vực giữ giá trị đang lọc dù không nằm trong gợi ý; chỉ mục `ix_centers_directory` đánh lại đúng truy vấn (V24); tên viết tắt không cắt đôi ký tự emoji; lỗi trang công khai dùng chữ chung (`site.errorTitle`); bỏ câu `/?for=parent` không có trong code. Chưa sửa, ghi lại: (1) ~~tìm kiếm chưa bỏ dấu~~ đã sửa 13/11 (`vn_fold`, V25); (2) cache bộ lọc nằm trong RAM mỗi bản api, trễ tối đa 60 giây khi chạy nhiều bản; (3) web tin `X-Client-IP` vì Caddy ghi đè: không mở cổng web ra ngoài mà không qua Caddy, và `API_INTERNAL_URL` phải là địa chỉ nội bộ; (4) ~~dải "8 thế giới học" nhưng chỉ 6 thẻ~~ đã đủ 8 thẻ theo thư viện thế giới V0-05 (13/11).
- Khu vực và môn học là chữ tự do: hai trung tâm gõ khác nhau ("Q7", "Quận 7") thành hai mục lọc. Nếu danh bạ lớn thì đổi sang danh mục cố định.


## Quy trình UI: Figma trước

Ghi 2026-11-06, đã duyệt. **Đã vẽ xong bộ v3 trên Figma (7/11)**; code UI làm sau khi xong phần api (mục "Làm tiếp"). Lý do: plan này mô tả nghiệp vụ và logic nhưng không có bước thiết kế. UI hiện có được dựng thẳng trong code theo token "accent ladder" (`web/src/app/globals.css`) mà chưa ai duyệt. Từ tuần 5, màn hình mới của app học sinh được dựng và duyệt trong Figma trước, rồi mới code.

**File Figma:** "Moov App — UI", https://www.figma.com/design/47v7ZQFYYuFbmNDXzrleRZ (team `đatsad's team`, gói Starter miễn phí, tài khoản `trantandatt03@gmail.com`).

**Ai làm gì:** Claude dựng thiết kế, chủ dự án duyệt. Phạm vi trước tiên là app học sinh tuần 5. Phần quản trị Kho Moov / "Thêm vào app" dùng kiểu quản trị hiện có, không qua Figma đợt này.

**Ràng buộc gói Figma miễn phí:**
- Figma MCP giới hạn lượt ĐỌC (`get_screenshot`, `get_design_context`, `get_metadata`...) khoảng 6–20 lượt/tháng ở gói Starter (các nguồn không khớp nhau; trang chính thức ghi 20).
- Lượt GHI không bị giới hạn: `create_new_file`, `html_to_figma`/`generate_figma_design`, `whoami`.
- `use_figma` chưa xác nhận có được miễn hay không, nên không dùng để dựng biến hay component.
- Nguồn: https://developers.figma.com/docs/figma-mcp-server/rate-limits-access/

**Cách làm (gần như không tốn lượt đọc):**
1. Claude soạn mockup bằng HTML tự chứa ở `docs/design/student-app/*.html`, cùng một file token CSS chép từ `globals.css`. Phải nhúng font Be Vietnam Pro (base64) và tính sẵn màu ra mã hex, vì `html_to_figma` không tải tài nguyên ngoài.
2. Đẩy lên Figma bằng `html_to_figma`, mỗi frame một node (`cssSelector`), tối đa 20 frame/lần, mỗi đợt một page. Kết quả là layer thường, không có component hay variable của Figma: file Figma là bản vẽ để duyệt, không phải thư viện design system.
3. Chủ dự án góp ý trong chat (kèm ảnh chụp màn hình, không tốn lượt). Chỉ khi chủ dự án sửa trực tiếp trên Figma thì Claude mới đọc lại frame đó bằng `get_screenshot` (1 lượt/frame). Ngân sách tối đa khoảng 10 lượt/tháng; ghi số lượt đã dùng vào đây.
4. Bản sửa đẩy thành frame mới, giữ bản cũ để so.
5. Duyệt xong thì code: token riêng của app học sinh chỉ áp dưới layout học sinh (`web/src/app/t/[slug]/(student)/layout.tsx`), giữ nguyên logic, hook và e2e (chỉ sửa selector nếu chữ đổi).

**Các đợt và điểm duyệt:**

| Đợt | Nội dung | Kích thước frame |
|---|---|---|
| 0 | Foundations: màu (thử 2 màu trung tâm mẫu `#074694` và `#F5A524`), chữ, nút, thẻ, ô chọn ở 5 trạng thái (thường, đang chọn, đúng, sai, đáp án đúng bị bỏ sót), thanh tiến độ, điểm bài học trên bản đồ, thẻ khoá học, thanh trên cùng, thông báo kết quả, chip phần thưởng. Kèm một màn mẫu (trang chủ 390) | 390 |
| 1 | Trang chủ trung tâm (chừa chỗ XP/streak/năng lượng tuần 6), bản đồ bài học (module là chặng, bài học là điểm trên lộ trình, trạng thái đã xong/đang học/chưa học), màn làm bài 7 loại (MCQ ở 3 trạng thái, FILL_BLANK, MATCH, ORDER, NUMERIC, FLASHCARD, CONTENT có công thức và đồ thị), kết quả từng bài, màn "xong bài học" | 390, 1366; bản đồ và làm bài thêm 820 |
| 2 | Đăng nhập OTP (2 bước), kích hoạt mã, kích hoạt thành công, gợi ý cài app (Android, iOS), menu chuyển trung tâm, thiết bị; trạng thái đang tải, máy khác đang học, khoá hết hạn, mất mạng, có bản mới | 390, 1366 |
| 3 | DIALOGUE; EXAM (2 cột trên màn rộng, giờ đếm ngược, điểm theo kỹ năng); gamification tuần 6 (XP, streak, huy hiệu, bảng xếp hạng); màn nạp credit VNPAY tuần 7 | theo màn |

Chủ dự án duyệt sau đợt 0 (hướng thiết kế) và sau mỗi đợt màn hình.

**Hướng thiết kế đã chọn cho đợt 0** (từ skill `ui-ux-pro-max`: phong cách "clay" nhẹ cho app trẻ em; skill `design-taste-frontend`: mỗi màn trả lời một câu hỏi chính, màu đặt trên dữ liệu):
- **Câu hỏi chính của từng màn.** Trang chủ: "Hôm nay học tiếp gì?" (thẻ "Học tiếp" lớn nhất). Bản đồ: "Mình đang ở đâu trong khoá?" (điểm đang học nổi bật). Làm bài: "Câu này trả lời thế nào?" (đề và đáp án to). Kết quả: "Mình làm đúng không?".
- **Font:** giữ Be Vietnam Pro (bộ chữ Việt đầy đủ, theo `AGENTS.md`). Không thêm font trẻ em (skill gợi ý Baloo 2); cảm giác trẻ em đến từ cỡ chữ, hình khối và màu.
- **Cỡ chữ:** tiêu đề lớn 32/36 (800), tiêu đề 24/30 (700), đề bài 22/30 (600), nội dung 18/28, nhãn 16/24 (600), chữ phụ 14/20. Không chữ nào dưới 14px.
- **Hình khối:** thẻ bo 20px, nút bo 16px, chip bo tròn. Viền 2px cho thẻ. Ô chọn đáp án viền 3px, có viền dưới 4px đậm hơn để trông "ấn được"; khi ấn lún 2px. Không đổ bóng, không gradient.
- **Nút chính dùng màu trung tâm.** Chữ trên nút là trắng hoặc đen tuỳ độ tương phản. Layout học sinh tính sẵn ở server (đã có `safeColor`): trắng nếu tương phản với màu nền nút ≥ 4.5, ngược lại `#111827`. Viền dưới là màu trung tâm trộn 75% với đen. Ví dụ: `#074694` chữ trắng (9.08:1), viền dưới `#032d63`; `#F5A524` chữ đen (8.69:1), viền dưới `#a76f15`. Khác với giao diện quản trị (nút chính gần đen), vì app trẻ em cần màu.
- **Nền app học sinh:** màu trung tâm 4% trộn trắng (ví dụ `#f5f7fb`, `#fffcf8`), để mỗi trung tâm có "khuôn mặt" riêng. Thang `accent-soft`/`track`/`ink` giữ như `globals.css`.
- **Màu cố định theo nghĩa** (không theo trung tâm):
  - Đúng: viền `#1F9D55`, nền `#DCFCE7`, chữ `#14532D`.
  - Sai: viền `#D93A3F`, nền `#FFEDEA`, chữ `#831C1E`.
  - Phần thưởng (XP, streak, tuần 6): `#F59E0B`, nền `#FEF3C7`, chữ `#92400E`.
  - Đúng/sai luôn có icon và chữ, không chỉ màu.
- **Bố cục:**
  - Điện thoại trước. Nút nộp bài ghim ở đáy, chừa safe-area.
  - Tablet 820: một cột rộng tối đa 640, bản đồ zigzag.
  - Laptop 1366: trang chủ 2 cột (cột chính "Học tiếp" và các khoá; cột phải là ô nhập mã và chỗ cho XP/streak tuần 6). Màn làm bài là một cột giữa rộng tối đa 720.
- **Không dùng:** emoji làm icon, ảnh minh hoạ hay linh vật (chưa có tài sản), số liệu bịa. Số mẫu trong mockup ghi rõ là mẫu.
- **Chuyển động:** ấn nút 120ms, đáp án đúng nảy nhẹ; tắt khi người dùng bật `prefers-reduced-motion`.

**Kiểm tra mỗi đợt:**
- Figma: đủ frame, chữ tiếng Việt đủ dấu, đúng font (không bị thay), hai màu mẫu đều đọc được.
- Sau khi code: `lint`, `typecheck`, `build`, toàn bộ e2e ở 2 kích thước, chụp 390/820/1366 so với frame Figma, `design-taste-frontend` `inspect.mjs --app`, vùng bấm ≥ 48px.

**Đã làm (6/11):** tạo file Figma trống (link ở trên). Lượt đọc Figma đã dùng tháng 11: 0 (chỉ gọi `whoami`, `create_new_file` và đọc tài liệu skill). **15/11 (A4):** dùng 1 lượt (`get_metadata` node `136:2`): node này chỉ là section của V5-01, mỗi frame quản trị là một section riêng, chưa có node id của V5-02 trở đi. Muốn đọc frame nào trên Figma thì xin link "Copy link to selection" của frame đó, đừng dò node id. Frame chưa ai sửa trên Figma thì chụp từ nguồn HTML (`docs/design/tools/build.py` rồi `shot.mjs`), không tốn lượt.

**Thư viện media theo Figma V5-15 (18/11):** `GET /api/admin/media` nhận thêm `q` (tìm theo tên file, không phân biệt hoa thường và dấu qua `vn_fold`, dùng `position` nên `%` và `_` không thành ký tự đại diện, tối đa 100 ký tự) và mỗi file trả `usedInLessons` (số bài học đang dùng file ở BẢN NHÁP) và `inUse` (nháp HOẶC bản xuất bản mới nhất: đúng điều kiện chặn xoá, dùng chung hằng `MediaStore.IN_USE` với lệnh xoá nên nhãn "Chưa dùng" không bao giờ nói xoá được khi lệnh xoá sẽ từ chối); đếm bằng câu con cho cả trang. Màn `/admin/media`: nhóm lọc dạng nút liền, ô tìm (chờ 300 ms ngừng gõ), dung lượng `đã dùng / tổng` kèm %, thẻ có ảnh `object-contain`, nhãn "Đang dùng ở n bài" hoặc "Chưa dùng", ghi chú khoá file đang dùng ở cuối. Giữ nút Xoá hai bước trên thẻ (Figma không vẽ, nhưng thiếu thì không xoá được file). Test: `MediaIT`, `ActivityIT`, e2e `media.spec.ts`. Chưa so mobile với frame mobile (Figma không có).

**Thương hiệu app theo Figma V5-14 (18/11):** `/admin/branding` hai cột: trái là thẻ Tên app và Màu chính (7 màu gợi ý, ô mã màu, ô chọn màu của trình duyệt; mã dán không có `#` tự thêm `#`), thẻ Logo (tải lên có hiệu lực ngay, như api) và thẻ Địa chỉ app chỉ đọc; phải là Xem trước có hai tab (Điện thoại: khung màn học sinh với dữ liệu MẪU có ghi chú; Icon: icon Android và iPhone api đã cắt). Một nút "Lưu thay đổi" ở đầu trang lưu tên và màu. Mục menu đổi tên "Thương hiệu app". Bảng xếp hạng giữ nguyên bên dưới. **Lệch Figma có chủ ý:** Figma ghi "chữ trên nút tự chọn đen hoặc trắng" nhưng app chưa có logic đó (chữ trên màu chính luôn trắng), nên màn chỉ cảnh báo thật chứ không hứa; muốn đúng Figma phải thêm `--on-brand` tính từ màu chính vào token toàn app (chờ sếp quyết). Test: e2e `center-admin.spec.ts`.

**Giáo viên theo Figma V5-12 (18/11):** `/admin/teachers` là một thẻ bảng 4 cột (Thành viên có avatar chữ đầu, Vai trò, Trạng thái, Thao tác) thay cho form cột phải; "Mời giáo viên" mở hộp thoại (`shared/ui/FormDialog`, `<dialog>` gốc như `ConfirmDialog`) có họ tên, email, ghi chú "Tối đa 20 lời mời mỗi giờ" (số này đang viết cứng trong chữ, đổi hạn mức thì sửa cả `teachers.inviteLimit`). `GET /api/admin/members` trả thêm `inviteExpiresAt` (hạn của link mời MỚI NHẤT, kể cả đã hết hạn; chủ trung tâm và người đã nhận lời thì null): trạng thái hiện "Chờ nhận · hạn dd/mm" hoặc "Hết hạn dd/mm". Chủ trung tâm ghi "Không gỡ được". Bỏ cột Từ ngày và dòng đếm người (Figma không có). Test: `CenterTeamIT`, e2e `center-admin.spec.ts`.

**Thẻ in theo Figma V5-09 (18/11):** màn mới `/admin/codes/<lô>/print` (nút "Thẻ in PDF" ở màn lô dẫn tới đây; "Tải PDF thẻ in" ngay sau khi tạo lô vẫn tải thẳng bản mặc định): trái là tờ A4 thu nhỏ (10 thẻ, đơn vị `cqw` nên đúng tỉ lệ PDF) dùng MÃ MẪU và QR giả (mã thật là bí mật, xem là phải ghi nhật ký), phải là tuỳ chọn: ảnh thế giới (khoá chưa chọn thế giới thì công tắc khoá kèm lý do), đường cắt, ngôn ngữ thẻ VI/EN, dòng hướng dẫn (tối đa 80 ký tự), rồi nút tải. `GET /api/admin/code-batches/{id}/cards.pdf` nhận `world`, `cutLines`, `lang` (`vi`|`en`), `instruction` (không gửi gì là bản cũ: có đường cắt, không ảnh, tiếng Việt; lang lạ hay dòng quá dài là 400). PDF thêm chân trang "Trang n/N · Lô #0001 · in dd/mm/yyyy · moovpark.com", dòng hướng dẫn trên dòng link, ảnh hành tinh (8 PNG nhỏ ở `api/src/main/resources/pdf/worlds`, đặt theo slug thế giới, đổi từ `web/public/site/planet-*.webp` vì PDFBox không nhúng WebP; thêm thế giới thì thêm PNG, thiếu file thì thẻ vẫn in không ảnh); QR thu từ 92 về 86pt để chừa chỗ cho dòng hướng dẫn. Chữ cố định trên thẻ có hai bản (Java `Labels`, web `printPage.card`): sửa một bên thì sửa bên kia. Trần 2.000 thẻ (`MAX_CARDS`) viết lại ở web theo `PDF_MAX_CARDS`. Test: `CodeExportIT`, e2e `code-engine.spec.ts` (đã sửa theo nhãn mã mới "Chưa dùng" của V5-07). **e2e đang hỏng sẵn, không do lát này:** `send-codes.spec.ts` (link giờ là "Gửi email") và `wallet.spec.ts` (hai link "Nạp 50 credit").

**Rà tiếng Việt và Anh (18/11):** (1) `web/scripts/check-i18n.mjs` (`npm run i18n`, chạy trong `web.yml`) so hai file ngôn ngữ: cùng bộ khoá, mỗi chuỗi là ICU hợp lệ, cùng bộ tham số và thẻ giữa vi và en (dùng parser ICU của next-intl); hiện 2.423 chuỗi khớp. (2) Quét chữ cứng: không còn chuỗi giao diện nằm ngoài `messages` (thuộc tính `aria-label`, `placeholder`, `title`, `alt` và chữ trong JSX); còn lại là tên thương hiệu, tên ngôn ngữ (\"Tiếng Việt\") và nội dung mẫu cố ý (câu tiếng Anh trong demo bài tập, tên trung tâm mẫu ở trang giới thiệu). (3) Mở các màn quản trị và trang công khai bằng trình duyệt tiếng Anh: không còn chữ Việt ngoài dữ liệu người dùng nhập (tên người, tên trung tâm, danh bạ) và nội dung thẻ in mặc định tiếng Việt (chọn EN ở màn Thẻ in). (4) Thống nhất tiếng Anh kiểu Mỹ (`colour`, `cancelled`, `behaviour` thành `color`, `canceled`, `behavior`; 35 chuỗi) và dùng \"stage\" cho \"chặng\" như phần còn lại. (5) Thêm câu cho hai mã lỗi api chưa có (`INVALID_QUERY`, `NOT_FOUND`; `REFRESH_TOKEN_INVALID` do client tự xử lý, không hiện) và xoá 18 khoá không còn dùng. (6) Sửa chân trang thẻ in hiện \"Lô ##0001\". **Không đổi:** Excel xuất mã (tiêu đề cột) và PDF mặc định vẫn tiếng Việt (PDF chọn được EN); email đã có đủ vi và en cho cả 8 mẫu. Vietnamese dùng kiểu bỏ dấu cũ nhất quán (xoá, khoá, huỷ, hoà: 0 chuỗi dùng kiểu mới).

**Rà bảo mật (18/11):** 4 lượt đọc độc lập (đăng nhập và cô lập trung tâm; tiền, mã, email; nội dung, media, XSS; hạ tầng, header, phụ thuộc, CI), chỉ đọc và chỉ báo lỗi đã lần theo mã. Không có lỗi nghiêm trọng hay cao: không có đường nào đọc dữ liệu hay đáp án của trung tâm khác, vượt vai trò, cộng credit hai lần hay lộ mã kích hoạt. **Đã sửa:** (1) `proxy.ts` bỏ qua đường dẫn có dấu chấm nên `/t/<slug>/...a.b` ra thẳng không CSP có nonce và không bị chặn theo host: nay proxy chạy cho mọi đường dẫn, trả 404 cho `/t` và `/platform` gõ trực tiếp, file tĩnh đi thẳng; (2) `device.center_reset_hours` tối đa 24 (bộ đếm xoá sau 1 ngày nên đặt dài hơn thì hạn mức tự hết, trung tâm lại reset được máy học sinh); (3) Caddy thêm HSTS, xoá `X-Forwarded-Prefix` và ghi đè `X-Forwarded-Port` của client (chưa chạy thử Caddy thật: cấu hình cần plugin Cloudflare); (4) workflow CI mặc định `contents: read`, thêm `dependabot.yml` (actions, gradle, npm, docker), bỏ `a.out` và `.pyc` bị commit và thêm `.gitignore` cho khoá, thông tin đăng nhập; (5) ô địa chỉ app trang đăng ký có `pattern` hỏng với cờ `v` của trình duyệt nên bị bỏ qua. **Chưa làm, cần sếp quyết:** (a) OTP học sinh: ai biết SĐT hay email của em đều làm em hết lượt OTP trong ngày (5 lượt gửi mỗi ngày mỗi người nhận, 5 lần sai khoá mã đang chờ) bằng khoảng 10 request, gửi kèm tin nhắn ZNS hay email không mong muốn; gỡ bằng cách tính hạn mức theo (người nhận, IP) cộng trần chung lớn hơn, hoặc CAPTCHA, đánh đổi với chi phí ZNS; (b) đăng nhập nhân sự: 10 lượt mỗi 15 phút theo email đếm cả lượt đúng, nên ai biết email chủ trung tâm hay Moov admin cũng khoá họ đăng nhập (phiên đang mở vẫn dùng được); gỡ bằng đếm theo (email, IP) và trần chung theo email lớn hơn; (c) Spring Boot 3.4.3 đã hết hỗ trợ miễn phí (bản 3.5.x mới hơn), nên nâng kèm Modulith và springdoc, chưa kiểm CVE nào chạm tới được; (d) ghim action CI theo SHA (cần tra mã SHA từng action); (e) kỳ thi: học sinh hết hạn quyền học giữa lúc đang thi vẫn lưu và nộp được trong thời gian thi (đã giới hạn bởi deadline), chưa kiểm tra quyền học ở các lệnh đó. **Nhận xét thấp, giữ nguyên:** tên trung tâm tự do hiện trong thân email mã kích hoạt (đã escape, đã có chú thích, tối đa 300 thư mỗi giờ, mỗi thư tốn credit); `npm audit` prod: 2 mức cao `picomatch` ReDoS qua `@parcel/watcher` (công cụ build, không nhận dữ liệu người dùng).

**Load test k6 (18/11, máy dev, chưa phải VM e2-medium):** chạy k6 thật lần đầu (Docker `grafana/k6`), api từ jar ghim 1 CPU và 768 MB heap, Postgres riêng 1 CPU. 300 học sinh ảo: p95 từ 44 đến 219 ms (ngưỡng 500 ms), RAM api khoảng 520 MB và đứng yên, không OOM, không lỗi 5xx, xuất PDF 1.000 thẻ p95 1,5 s dưới tải. Ngưỡng lỗi dưới 1% đạt ở lần 6 phút nhưng trượt ở lần 8 và 10 phút (1,4 đến 2,9%) vì 1 đến 2 học sinh bị 401 ở lần làm mới phiên đầu tiên (refresh token bị dùng hai lần cách nhau hơn 10 giây lúc 300 em cùng khởi động), gốc chưa rõ api hay kịch bản. Chi tiết và lệnh chạy ở `loadtest/README.md`. Plan mục 7.4 vẫn cần một lần chạy trên VM thật.

**Bản đồ node Figma quản trị (18/11, tài khoản Figma mới):** file `47v7ZQFYYuFbmNDXzrleRZ`, page `0:1` "Moov App v3", section `170:9` "v3 · 5 Quản trị trung tâm" gồm 16 frame 1440 px liền nhau, V5-NN có node id `(135+NN):2` (V5-01 = `136:2` … V5-16 = `151:2`). Ví dụ: V5-09 Thẻ in = `144:2`, V5-12 Giáo viên + modal mời = `147:2`, V5-14 Thương hiệu app = `149:2`, V5-15 Thư viện media = `150:2`. Đừng gọi `get_metadata` trên page `0:1` (2 MB): chỉ cần `get_screenshot` theo node id ở trên. Lượt đọc của tài khoản mới đã dùng 18/11: 5 (1 `get_metadata` page, 4 `get_screenshot`).

**Đã làm (6/11, tối):** 2 bộ mockup chờ duyệt, mỗi bộ 2 bản (v1, v2), mỗi bản một page Figma:
- Bộ A theo file "Đặc tả Giao diện & Cấu hình Moov App" của sếp: `docs/design/a-theo-spec/`.
- Bộ B đề xuất, chỉ tính năng giai đoạn 1: `docs/design/b-de-xuat/`.
- v2 theo góp ý của chủ dự án (học Flyer, ELSA, Duolingo; chủ đề "Vườn trên mây").
- Ảnh 3D ở `docs/design/assets/`, sinh bằng `generate_image` của Figma (14 ảnh, tốn credit Figma AI): Robot Moov, đảo, rương, huy hiệu, cây lớn dần.
- Lượt đọc Figma vẫn là 0.
- Chưa chốt bộ nào. File đặc tả của sếp lệch plan ở nhiều điểm: ví AI 20%, Live Arena, AI Speech Coach, cửa hàng ảo, 5 ngôn ngữ, đá phiên máy cũ, 1 Credit = 1 USD. Cần sếp chọn trước khi code.

**Đã làm (6/11 tối – 7/11):** bộ v3 (toàn bộ giai đoạn, GĐ1/GĐ2/GĐ3 trên từng màn là đề xuất chờ sếp chốt), nguồn ở `docs/design/v3/`, 7 page Figma:
- 0 Nền tảng UX & trang công khai (13 màn), 1 Học sinh laptop — Học & Thi (19), 2 Học sinh laptop — Game, AI, Lập trình (19), 3 Học sinh điện thoại (17), 4 Phụ huynh (6).
- 5 Quản trị trung tâm (16 màn, `20-quan-tri-trung-tam.html`, node `136:2`) và 6 Studio & Moov admin (12 màn, `21-studio-moov-admin.html`, node `153:2`): đẩy ngày 7/11 vì nhánh này hết lượt giữa chừng hôm 6/11.
- Lượt đọc Figma vẫn là 0.
- 7/11: đã xoá 48 frame của Bộ A/B v1, v2 trên Figma (nguồn HTML vẫn ở `docs/design/a-theo-spec/`, `b-de-xuat/`). Gói Starter chỉ cho 3 page, nên bộ v3 nằm chung page "Moov App v3", mỗi khu một Section; 41 ảnh AI ở page "Tài sản · Ảnh AI". `html_to_figma` đẩy bản mới vào page đầu tiên, sau đó phải tự kéo vào Section.
- 7/11: **`use_figma` có tính vào hạn mức MCP của gói Starter.** Sau 5 lượt (liệt kê page, liệt kê node, kiểm tra, dọn page) lượt thứ 6 bị chặn ("reached the Figma MCP tool call limit"). Từ giờ chỉ dùng `html_to_figma` (không bị chặn), còn sắp xếp trên Figma thì chủ dự án làm tay.
- 7/11: **refactor theo thương hiệu** (chủ dự án góp ý: app học sinh giống Flyer, mất màu thương hiệu):
  - `kit.css`: màu app học sinh lấy từ logo. Navy `#074694` là nền tối phẳng, không tím, không trời sao. Cyan `#50cddf` cho tiến độ và trạng thái đang chọn. Cam `#f58440` cho nút chính, chữ trên nút là navy đậm (chữ trắng trên cam chỉ đạt 2,5:1).
  - Bỏ các chi tiết kiểu game của app khác:
    - HUD ô icon to thành thanh trên trắng (icon nhỏ cạnh chữ).
    - Dock thành thanh trắng phẳng.
    - Ribbon có đuôi thành bảng navy có hai vạch xiên của chữ M trong logo (họa tiết duy nhất).
    - Nhãn VIẾT HOA thành chữ thường câu.
    - Bỏ nền ảnh trời sao `hub-bg.jpg`.
  - Trang chủ laptop và mobile làm lại bố cục, không còn carousel hành tinh: thẻ "Học tiếp" navy lớn nhất, lưới "Thế giới của em", chuỗi ngày, nhập mã mới.
  - Màn làm bài: nền sáng, thanh trên và dưới màu trắng.
  - Page 0 cập nhật bảng màu.
  - Đã đẩy 4 page mới (node `172:2`, `185:2`, `205:2`, `224:2`). Đã thay bản cũ trong Section v3 · 0–3 bằng bản mới (dùng acc Figma thứ hai `dattran.moovpark@gmail.com`, quyền sửa file, 1 lượt `use_figma`).
  - 7/11: thử hướng v4 (ít ảnh 3D, phân cấp rõ, cắt tính năng ngoài GĐ1, thanh tiến độ bằng vạch xiên của logo) ở `docs/design/v4/mau-tinh-chinh.html` (4 màn). Chủ dự án chọn **giữ bản v3 đang có trên Figma**; v4 chỉ là tham khảo, chưa đẩy lên Figma.
  - Công cụ dựng mockup giờ nằm trong repo: `docs/design/tools/` (`build.py` gộp icon, font, kit, ảnh; `shot.mjs`; `brandmap.py`; `sentcase.py`). Font cache ở `docs/design/.cache/` (không commit).

**Sau khi xong đợt 1:** ghi quy tắc "màn mới của app học sinh phải có frame đã duyệt trong Figma; mockup ở `docs/design/`" vào `AGENTS.md`, mục "Giao diện".


---

## 1. Chốt của sếp và yêu cầu cho dev

| Câu | Sếp chốt | Dev làm |
|---|---|---|
| 1 | Dạng bài English | Lật thẻ, trắc nghiệm nghe/đọc, điền từ, nối từ với hình, xếp câu, hội thoại theo kịch bản, đề thi mô phỏng Cambridge/IELTS |
| 2 | STEM, không làm Nghệ thuật | Trắc nghiệm, điền đáp số, công thức KaTeX, đồ thị, kéo thả sắp xếp |
| 3 | 4 cấp | Course > Module > Lesson > Activity |
| 4 | Có kho giáo trình Moov | Moov soạn bằng Studio. Trung tâm bấm "Thêm vào app". Moov sửa thì app tự cập nhật. Trung tâm không sửa, không tải về. Pilot có 1 khoá English (Cambridge prep) và 1 khoá STEAM |
| 5 | Giao diện trẻ em trước | Huy hiệu, thanh năng lượng, streak, bảng xếp hạng tuần. Giao diện người lớn làm sau |
| 6 | 1 mã mở 1 khoá | Mã gắn `course_id` khi tạo lô |
| 7, 8 | 3, 6 hoặc 12 tháng, mặc định 12 | Khi tạo lô, trung tâm chọn mốc tính hạn: từ lúc kích hoạt (mặc định) hoặc từ ngày cấp mã |
| 9 | Mã chưa dùng không hết hạn | Mã giữ trạng thái AVAILABLE (với mốc "từ lúc kích hoạt") |
| 10 | Huỷ mã chưa kích hoạt | Hoàn đủ credit. Mã đã kích hoạt không huỷ được |
| 11 | Gia hạn | Học sinh nhập mã mới cùng khoá. Tiến độ cũ giữ nguyên. Khoá còn hơn 7 ngày thì từ chối, mã giữ nguyên (chủ dự án chốt 25/12); trong 7 ngày cuối thì hỏi xác nhận trước (mã chưa bị dùng cho tới khi em bấm gia hạn; chủ dự án chốt 3/12), khoá đã hết hạn thì kích hoạt lại luôn |
| 12 | Mức nạp tối thiểu | Setting. Quá 30 ngày chưa nạp thì khoá nút "Tạo mã". Học sinh vẫn học |
| 13 | Nạp credit | VNPAY (Việt Nam), PayPal (quốc tế), cộng credit tự động. Moov admin cộng tay được |
| 14 | Giao mã cho phụ huynh | Email tự động hoặc thủ công, file Excel, PDF thẻ in có QR tự điền mã |
| 15 | Trung tâm ngừng dùng | Học sinh học tới hết hạn mã. Trung tâm không tạo mã, không sửa bài |
| 16, 17 | Đăng nhập | SĐT + OTP qua Zalo ZNS, hoặc email + OTP email. SMS chỉ là dự phòng cuối. **Chủ dự án đổi 19/11: chỉ email + OTP email; bỏ SĐT, Zalo ZNS và SMS (plan GĐ2, Lát 0)** |
| 18 | Thiết bị | Tối đa 2 thiết bị. Chỉ 1 máy học tại một thời điểm. Tự xoá máy tối đa 3 lần/năm. Quá số này thì trung tâm reset |
| 19 | Học ở 2 trung tâm | 1 tài khoản dùng chung. App có menu chuyển trung tâm. Báo cáo tách riêng từng trung tâm |
| 20, 21 | App và quyền | 1 subdomain cho mỗi trung tâm. 2 vai trò: Chủ trung tâm, Giáo viên |
| 22, 23 | Báo cáo và upload | Tiến độ, điểm, streak. Ảnh và audio tối đa 500MB/trung tâm (setting; từ V136, trước đó 2GB). Video chỉ dán link YouTube/Vimeo |
| 24–26 | Điều khoản và ngôn ngữ | Tick đồng ý Điều khoản và Chính sách bảo mật (Moov cung cấp) khi trung tâm đăng ký và khi học sinh kích hoạt. Tiếng Việt và tiếng Anh |

## 2. Cần sếp xác nhận

Các điểm dưới đây không chặn việc code. Dev làm theo mặc định đã ghi, sếp đổi được sau.

1. Câu 7 ghi hạn tính "từ ngày cấp mã". Câu 8 ghi "từ lúc kích hoạt". Mặc định: từ lúc kích hoạt. Trung tâm đổi được khi tạo lô.
2. Lô tính hạn "từ ngày cấp mã" mà hết hạn trước khi có người dùng: mã chuyển EXPIRED. Trung tâm huỷ mã đó để lấy lại credit.
3. Thanh năng lượng là thanh tiến độ trong bài học, đầy khi học xong bài. Làm sai không bị trừ năng lượng.
4. Đề thi mô phỏng: phần Nghe, Đọc và câu khách quan được chấm tự động. Phần Viết được lưu để giáo viên xem. Phần Nói cần AI, làm sau.
5. Bảng xếp hạng chỉ hiện biệt danh của học sinh. Trung tâm tắt được bảng xếp hạng.
6. 5 trung tâm pilot được miễn mức nạp tối thiểu.
7. PayPal làm ngay sau khi pilot chạy, vì pilot chỉ có trung tâm Việt Nam.
8. Backup DB 1 lần/ngày. Hỏng VM thì mất tối đa 24 giờ dữ liệu, kể cả credit và đơn nạp. Đơn nạp đối chiếu lại được với lịch sử giao dịch VNPAY. Muốn mất ít hơn thì chuyển DB sang Cloud SQL (mục 4.12), tốn thêm chi phí.
9. Mỗi lần deploy, api ngừng vài chục giây. Dev chỉ deploy ngoài 17h–22h và không deploy khi trung tâm có lịch thi.
10. Học sinh học được cả trên trình duyệt laptop (mục 4.10). Mỗi trình duyệt tính là 1 thiết bị (Câu 18): dùng điện thoại và laptop là hết 2 chỗ, cùng laptop mở Chrome và Safari tính 2 máy. Mặc định giữ tối đa 2. Số này là setting `device.max_active`, sếp đổi được không cần sửa code.
11. Mức nạp tối thiểu (B9) tính cộng dồn từ ngày tạo trung tâm: kỳ tháng/năm nối tiếp, credit nạp trước được tính cho kỳ sau, chỉ khoá sau khi kỳ kết thúc thêm `grace_days`. Nếu sếp muốn tính theo tháng/dương lịch hoặc không cộng dồn thì báo, đổi trong job `MinTopupService`.
12. Menu chuyển trung tâm (Câu 19) trong app đã cài ra màn hình chính: mỗi trung tâm là một subdomain (Câu 20), nên chuyển trung tâm sẽ mở trang của trung tâm kia ra ngoài app (Safari hoặc tab trình duyệt). Trên iOS còn phải đăng nhập OTP lại. Mặc định chấp nhận, vì học ở 2 trung tâm là trường hợp ít. Muốn chuyển ngay trong app thì phải bỏ subdomain riêng của app học sinh.
13. Trên iOS, app đã cài và Safari có cookie riêng. Học sinh học trên Safari rồi mới cài app có thể bị tính 2 thiết bị. Mặc định: gợi ý cài app ngay sau khi kích hoạt mã, và xoá máy chưa học bài nào thì không tính vào lượt tự xoá (mục 4.6).
14. Trung tâm SUSPENDED hoặc CLOSED không kích hoạt thêm mã (học sinh có mã chưa dùng nhận lỗi, trung tâm huỷ mã để lấy lại credit). Plan chỉ ghi "CLOSED: học sinh vẫn học tới hết hạn", chưa nói mã chưa kích hoạt. Mặc định: chặn kích hoạt.
15. Phiên đăng nhập của học sinh sống 90 ngày (nhân sự 30 ngày), vì OTP qua Zalo tốn tiền và trẻ em không nên bị bắt nhập lại mỗi tháng. Là cấu hình `moovapp.student-auth.refresh-ttl`.

## 3. Việc bên kinh doanh cần bắt đầu ngay

Các việc này cần thời gian duyệt từ bên ngoài. Nên làm từ tuần 0.

- ~~Zalo OA và đăng ký mẫu ZNS: mẫu gửi OTP, mẫu gửi mã kích hoạt.~~ Không cần nữa (19/11: bỏ đăng nhập SĐT và Zalo ZNS, học sinh chỉ đăng nhập bằng email; plan GĐ2, Lát 0).
- SMS brandname (dự phòng gửi OTP).
- VNPAY: cấu hình merchant cho `app.moovpark.com` (IPN URL, return URL).
- PayPal Business: tạo app (client id, secret, webhook).
- Địa chỉ email gửi đi (ví dụ `no-reply@moovpark.com`) có SPF và DKIM.
- Văn bản Điều khoản sử dụng và Chính sách bảo mật. Luật sư duyệt trước pilot.
- Người nhập 2 khoá giáo trình Moov vào Studio, bắt đầu từ tuần 6.
- Danh sách 5 trung tâm pilot.
- Duyệt tạo 1 VM GCP riêng cho Moov App. VM hiện tại (e2-medium, 4GB) đã dùng khoảng 3,6GB.
- Cloudflare API token có quyền sửa DNS zone `moovpark.com`, để lấy chứng chỉ TLS wildcard.

## 4. Kiến trúc

### 4.1. Repo

Repo mới `3-xuuu/moov-app`, clone tại `/home/dat-tran/projects/source/moovpark/moov-app`. Moov App chạy độc lập, không gọi sang moovpark-backend.

```
moov-app/
  api/     Spring Boot 3.4, Java 21, Gradle, Flyway, JPA, Postgres 16, Spring Modulith (ranh giới module), springdoc-openapi
  web/     Next.js 16 App Router, React 19, Tailwind 4, TanStack Query 5, zustand, next-intl (vi, en), openapi-typescript (sinh type từ API)
  infra/   docker-compose.yml, Caddyfile, Dockerfile.caddy, backup-db.sh
  .github/workflows/  api.yml, web.yml (lọc theo path), deploy có bước duyệt
```

### 4.2. Hạ tầng

- 1 VM GCP mới chạy Docker Compose gồm 4 container: `caddy`, `web` (Next standalone), `api`, `db` (postgres:16-alpine).
- File lưu ở 2 bucket GCS riêng: `moov-app-media` (riêng tư, ảnh và audio bài học) và `moov-app-public` (công khai, logo và icon app). Backup DB ở bucket thứ ba `moov-app-backups` (VM chỉ tạo và đọc được, không xoá hay ghi đè; giữ 30 ngày).
- Email gửi qua SMTP hiện có của MoovPark.
- Backup DB hằng ngày bằng `pg_dump` lên GCS.

### 4.3. Domain và TLS

- DNS ở Cloudflare. Hiện `app` và `*.app` đang CNAME về Vercel. `app.moovpark.com` trả 404, `*.app.moovpark.com` chưa có chứng chỉ TLS.
- Đổi `app` và `*.app` thành A record trỏ IP VM mới, tắt proxy Cloudflare (DNS only).
- Caddy build kèm plugin `caddy-dns/cloudflare`, lấy chứng chỉ wildcard `*.app.moovpark.com` bằng DNS-01.
- Lý do không dùng Vercel: wildcard của project moovpark-web chỉ phủ `*.moovpark.com`, không phủ subdomain 2 cấp.

### 4.4. Định tuyến

| Địa chỉ | Nội dung |
|---|---|
| `app.moovpark.com` | Trang giới thiệu, đăng ký trung tâm, đăng nhập, `/moov-admin` |
| `<slug>.app.moovpark.com/` | App học sinh (PWA) |
| `<slug>.app.moovpark.com/admin` | Trang quản trị trung tâm và Studio |
| `/api/*` trên mọi host | Container `api`. Cùng origin nên không cần CORS. API xác định trung tâm từ `X-Forwarded-Host` |

Slug không cho đăng ký: `www, api, app, admin, cdn, static, mail, moov, help, support, status, docs, blog`.

**Web gọi API:**
- Trình duyệt gọi `/api/...` cùng origin. Dữ liệu cần đăng nhập chỉ lấy ở trình duyệt.
- Server của web (layout, `manifest.webmanifest`) chỉ gọi endpoint công khai `/api/public/...`, ví dụ tên, logo, màu của trung tâm. Server gọi thẳng `API_INTERNAL_URL` (`http://api:8080`) và gửi kèm `X-Forwarded-Host`.
- Dev không có Caddy: `web/next.config.mjs` chuyển `/api/*` sang `localhost:8080`. Next gửi kèm `X-Forwarded-Host` (đã kiểm tra), nên API vẫn biết trung tâm.

### 4.5. Xác thực

**Nhân sự trung tâm và nhân viên Moov:**
- Đăng nhập bằng email và mật khẩu (BCrypt). Xác minh email khi đăng ký. Quên mật khẩu: gửi link dùng một lần.
- Access JWT sống 15 phút, lưu trong cookie HttpOnly.
- Refresh token xoay vòng, lưu hash trong bảng `refresh_tokens`, thu hồi được khi đăng xuất. Token đã dùng bị đưa lại sau 10 giây ân hạn (hai tab refresh cùng lúc) thì thu hồi cả family. Access token là JWT HS256 ký bằng `MOOV_JWT_SECRET`, chỉ chứa id nhân sự.
- Cookie đặt trên `.app.moovpark.com`: đăng nhập ở `app.moovpark.com`, dùng được ở `<slug>.app.moovpark.com/admin`. Quyền xét theo `center_members` của trung tâm ứng với host đang mở.
- Chống CSRF: cookie `SameSite=Lax`. Request POST, PUT, PATCH, DELETE phải có header `Origin` là `app.moovpark.com` hoặc chính host đang nhận request (không tin mọi `*.app.moovpark.com`, vì ai cũng đăng ký được subdomain), sai thì trả 403. `/api/moov-admin/**` chỉ phục vụ ở `app.moovpark.com`.
- Token dùng một lần lưu ở bảng `staff_tokens`: hash của token, `purpose`, `expires_at`, `used_at`. Ba loại: `SET_PASSWORD` (email chào mừng: đặt mật khẩu lần đầu và xác minh email cùng lúc, nên không cần loại `VERIFY_EMAIL` riêng) và `RESET_PASSWORD`, đều hết hạn sau 24 giờ; `INVITE` (mời giáo viên) hết hạn sau 7 ngày và có `center_id` (V4), chỉ kích hoạt tư cách thành viên của đúng trung tâm đó qua `POST /api/auth/accept-invite`. Mỗi loại chỉ dùng được ở đúng endpoint của nó. Đặt mật khẩu xong thì thu hồi mọi phiên đăng nhập cũ.
- Đăng ký trung tâm không nhập mật khẩu: chủ trung tâm nhận email có link đặt mật khẩu. Làm vậy không có tài khoản nào có mật khẩu mà chưa xác minh email.
- Giới hạn tần suất (bảng `rate_limits`, đếm trong DB): đăng nhập 10 lượt/15 phút/email và 60/15 phút/IP; đăng ký trung tâm 5/giờ/IP; quên mật khẩu 3/giờ/email và 20/giờ/IP; đặt mật khẩu 30/giờ/IP. Quên mật khẩu luôn trả 202, dù email có tài khoản hay không.
- Email gửi qua SMTP có sẵn của MoovPark (biến `SPRING_MAIL_*`, `APP_MAIL_FROM`) qua hàng đợi `email_outbox`.
- `staff_users.password_hash` cho phép NULL, nghĩa là chưa đặt mật khẩu (giáo viên mới được mời, Moov admin đầu tiên). NULL thì không đăng nhập bằng mật khẩu được. V1 đang để NOT NULL, V2 đổi lại.

**Moov admin đầu tiên:** api khởi động, giữ `pg_try_advisory_lock`, rồi:
1. Chưa có trung tâm loại MOOV thì tạo, slug `moov`.
2. Chưa có tài khoản `MOOV_ADMIN` mà có biến `MOOV_BOOTSTRAP_ADMIN_EMAIL` thì tạo tài khoản đó (OWNER của trung tâm MOOV, để soạn kho giáo trình trong Studio), rồi gửi email link đặt mật khẩu.

Email đó đã thuộc một tài khoản có sẵn thì không nâng quyền, chỉ ghi log lỗi. Có Moov admin rồi thì biến này bị bỏ qua và gỡ đi được. Admin mất link thì dùng "Quên mật khẩu". Việc này đã xong.

**Học sinh:**
- Đăng nhập bằng SĐT (chuẩn hoá E.164) hoặc email.
- OTP 6 số, lưu dạng hash, hết hạn sau 5 phút, sai tối đa 5 lần, gửi lại sau 60 giây. Giới hạn số lần gửi theo SĐT mỗi ngày và theo IP.
- OTP gửi qua email. ~~Với SĐT: gửi qua ZNS trước, lỗi thì gửi SMS.~~ (19/11: bỏ đăng nhập SĐT và Zalo ZNS, học sinh chỉ đăng nhập bằng email; plan GĐ2, Lát 0).
- Code dùng interface `OtpSender`. Môi trường dev dùng `LogOtpSender` (in OTP ra log).
- Cookie của học sinh đặt trên `.app.moovpark.com`. Nhờ vậy trên trình duyệt, menu chuyển trung tâm không bắt đăng nhập lại. Ngoại lệ: app đã cài ra màn hình chính trên iOS có cookie riêng, tách khỏi Safari, nên mở trung tâm khác từ app đó phải đăng nhập lại (mục 2, điểm 11).

### 4.6. Thiết bị (Câu 18)

- API sinh `device_uid` (UUID) lần đầu trình duyệt gọi tới, đặt trong cookie HttpOnly trên `.app.moovpark.com`, hạn 1 năm. Khi đăng nhập, thiết bị được ghi vào bảng `devices`.
- Không lưu `device_uid` bằng JS (localStorage, `document.cookie`). Safari xoá dữ liệu do JS ghi sau 7 ngày không mở trang, máy cũ sẽ bị tính là máy mới và học sinh mất lượt tự xoá máy.
- Tài khoản đã có 2 thiết bị: app hiện danh sách để học sinh xoá 1 máy.
- Học sinh tự xoá tối đa 3 lần trong 12 tháng gần nhất (setting). Quá số này, app báo liên hệ trung tâm. Trung tâm có nút "Reset thiết bị".
- Xoá máy chưa học bài nào thì không tính lượt (mục 2, điểm 12). Ví dụ: tab Safari dùng để kích hoạt mã trước khi cài app.
- Chỉ 1 máy học tại một thời điểm: lưu `students.active_device_id`. Máy khác gọi API học bài sẽ nhận 409 `OTHER_DEVICE_ACTIVE`. App hỏi "Học trên máy này?" rồi chuyển phiên sang máy đó.
- Đã làm (B10): `POST /api/admin/students/{id}/devices/reset` (TEACHER). Chỉ reset được học sinh đã có hồ sơ ở trung tâm của host. Xoá mềm mọi máy đang hoạt động với `removed_by='CENTER'` (không tính lượt tự xoá), xoá `active_device_id`, ghi nhật ký `device.center_reset`. Thiết bị gắn với tài khoản nên reset ở trung tâm A cũng trả chỗ khi học ở B; quyền chỉ xét hồ sơ ở A.

### 4.7. Code Engine

**Định dạng mã:**
- 16 ký tự từ bảng `23456789ABCDEFGHJKLMNPQRSTUVWXYZ` (bỏ 0, 1, I, O để tránh nhầm). Sinh bằng SecureRandom, 80 bit.
- Hiển thị dạng `XXXX-XXXX-XXXX-XXXX`. Khi học sinh nhập: chuyển chữ hoa, bỏ dấu gạch và khoảng trắng.
- Link trong QR: `https://<slug>.app.moovpark.com/activate?code=XXXX-XXXX-XXXX-XXXX`.

**Tạo lô (1 transaction):**
1. Khoá dòng `centers` (PESSIMISTIC_WRITE).
2. Kiểm tra trung tâm đang ACTIVE và không bị khoá do mức nạp tối thiểu.
3. Kiểm tra số dư đủ cho cả lô.
4. Ghi 1 dòng ledger `CODE_ISSUE`.
5. Insert các mã.

Số mã tối đa mỗi lô là setting, mặc định 1000. Số credit mỗi mã là setting theo thời hạn (3/6/12 tháng) và theo nguồn khoá (khoá của trung tâm hoặc khoá kho Moov), mặc định 1.

**Huỷ mã:** chạy `UPDATE ... WHERE status='AVAILABLE'`, thành công mới ghi ledger `CODE_CANCEL_REFUND`. Bấm huỷ 2 lần chỉ hoàn credit 1 lần.

**Kích hoạt:**
- Sai tối đa 5 lần trong 15 phút, tính theo học sinh và theo IP.
- Mã phải thuộc trung tâm của subdomain đang mở.
- Chạy `UPDATE ... WHERE status='AVAILABLE'`, để 2 người nhập cùng lúc thì chỉ 1 người thành công.
- Ghi hoặc cập nhật `enrollments`: `access_end = max(now, access_end hiện tại) + thời hạn`. Gia hạn trước khi hết hạn (chỉ trong 7 ngày cuối, xem mục Gia hạn) không mất ngày.
- Lần đầu học sinh vào một trung tâm: lưu tick đồng ý và phiên bản Chính sách bảo mật.

**Trạng thái EXPIRED** tính lúc đọc, không cần job: mã ACTIVATED có `access_end < now`, hoặc mã thuộc lô "tính từ ngày cấp" đã quá hạn.

### 4.8. Nội dung và Studio

**Mô hình:**
- Studio sửa trên các bảng nháp: `courses`, `course_modules`, `lessons`, `activities`.
- Bấm "Xuất bản" thì cả cây khoá học được chụp thành JSON, lưu vào `course_versions`. Học sinh chỉ đọc bản đã xuất bản, không thấy bản đang sửa dở.
- `activities.content` là JSONB. Mỗi `type` có một schema riêng.
  - Java: record + Jackson `@JsonTypeInfo` + Bean Validation.
  - Web: type TypeScript sinh từ OpenAPI (`npm run gen:api`), không viết tay. Editor và player đặt trong `web/src/features/activities/<type>/`.

**Loại activity:**

| Type | Dùng cho |
|---|---|
| `CONTENT` | Trang lý thuyết, không chấm điểm |
| `FLASHCARD` | Lật thẻ từ vựng |
| `MCQ` | Trắc nghiệm nghe/đọc, trắc nghiệm STEM |
| `FILL_BLANK` | Điền từ |
| `MATCH` | Nối từ với hình |
| `ORDER` | Xếp câu, kéo thả sắp xếp STEM |
| `DIALOGUE` | Hội thoại theo kịch bản, học sinh chọn câu trả lời ở từng lượt của mình (xong ở api, V13) |
| `NUMERIC` | Điền đáp số, có sai số cho phép |
| `WRITING` | Chỉ dùng trong đề thi. Lưu bài, không chấm |

**Khối nội dung dùng chung trong đề bài:** text (markdown + `$latex$`), ảnh, audio, link YouTube/Vimeo, đồ thị (`function-plot`).

**Đề thi:** Lesson có `kind = STANDARD | EXAM`. EXAM có giờ đếm ngược, chia phần theo kỹ năng, tính điểm theo kỹ năng.

**Chấm điểm:** dữ liệu gửi cho học sinh đã bỏ đáp án. Server chấm điểm qua `ActivityScorer` theo từng loại.

**Media:**
- Upload qua server. Ảnh tối đa 5MB, audio tối đa 20MB. Kiểm tra MIME.
- Dung lượng cộng dồn vào quota của trung tâm (mặc định 500MB từ V136, trước đó 2GB; setting).
- Học sinh nhận URL ký của GCS, hạn 1 giờ.
- Logo và icon app (192, 512, maskable, apple-touch 180) để ở bucket công khai `moov-app-public`, URL không hết hạn. Lý do: điện thoại lưu icon lúc cài app, URL ký hết hạn thì icon hỏng. Tên file có hash, đổi logo là ra URL mới, nên không bị cache cũ.
- Code dùng interface `FileStorage`. Dev dùng `LocalFileStorage` (thư mục trên máy), chỉ bật ở profile dev.

**Kho giáo trình Moov:**
- Moov là một bản ghi trong `centers`, loại `MOOV`, dùng chung Studio với trung tâm.
- Khoá xuất bản vào kho có `is_library = true`.
- Trung tâm bấm "Thêm vào app" thì tạo dòng trong `center_courses`.
- Studio của trung tâm mở khoá kho ở chế độ chỉ xem.
- Moov admin có nút gỡ khoá học hoặc media khi có khiếu nại.

Chi tiết đã làm (B1, migration V12):
- Chỉ chủ trung tâm MOOV bật `is_library`, và chỉ cho khoá đã xuất bản (409 `COURSE_NOT_PUBLISHED`). Trung tâm khác gọi thì 409 `LIBRARY_MOOV_ONLY`. Giáo viên của MOOV soạn được nhưng không đưa vào kho.
- Trung tâm khác: TEACHER xem kho và xem trước bài. Bài xem trước đã bỏ đáp án như học sinh thấy; bản nháp có đáp án của kho không mở được. Chỉ OWNER thêm vào app hay gỡ, vì khoá trong app là thứ trung tâm bán (như tạo lô mã). Thêm vào app không tốn credit; credit trừ lúc phát mã, giá theo nguồn `LIBRARY` của `code.credit_cost`.
- Học sinh học bản xuất bản mới nhất của MOOV. Media ký theo trung tâm MOOV. Tiến độ và điểm ghi theo trung tâm của học sinh. MOOV xuất bản lại thì mọi trung tâm thấy bản mới ngay.
- Gỡ khỏi app là xoá mềm (`removed_at`): không phát mã mới, học sinh đã kích hoạt vẫn học tới hết hạn. Thêm lại được.
- MOOV rút khoá khỏi kho (`is_library = false`): trung tâm đã thêm vẫn xem, phát mã và dạy được; trung tâm chưa thêm không thấy nữa. Gỡ hẳn vì khiếu nại là việc của Moov admin (tuần 7).
- Trung tâm MOOV không thêm khoá kho vào app (409 `LIBRARY_OWN_CENTER`): nó không có app học sinh. Trung tâm SUSPENDED/CLOSED không thêm hay gỡ được (409 `CENTER_NOT_EDITABLE`).
- Sếp xác nhận: chỉ OWNER thêm/gỡ khoá kho; MOOV rút khỏi kho không ảnh hưởng trung tâm đã thêm.
- Đã làm (B10), Moov admin gỡ nội dung khi khiếu nại:
  - `POST /api/moov-admin/content/courses/{id}/remove` `{reason}`: xoá mềm `courses.removed_at`, `is_library=false`, gỡ khỏi mọi `center_courses`. Khoá biến mất khỏi Studio/kho, không phát mã mới, học sinh không tải được; bản xuất bản, mã đã phát, enrollment và báo cáo cũ vẫn còn. Gọi lặp 204, không ghi nhật ký lần hai. Mã AVAILABLE của khoá bị gỡ trả 409 `COURSE_NOT_AVAILABLE` khi kích hoạt (mã vẫn AVAILABLE) và bị chặn gửi email (`CODE_NOT_SENDABLE`). Trung tâm tự gỡ khoá kho khỏi app thì mã đã bán vẫn kích hoạt/gửi được (`CourseCatalog.isLive`).
  - `POST /api/moov-admin/content/media/{id}/remove` `{reason}`: xoá thật file khỏi storage, xoá dòng `media_assets`, các tham chiếu `activity_media`/`course_version_media`, trả quota. Bài đã xuất bản mất ảnh/audio đó nhưng không hỏng bài; giáo viên sửa bài sẽ được yêu cầu chọn media khác. Media chỉ còn trong khoá bị gỡ vẫn xoá được bởi trung tâm (không tính "đang dùng").
  - Cả hai bắt buộc lý do và ghi `audit_log` (`content.course_removal`, `content.media_removal`). Quyền MOOV_ADMIN.

### 4.9. Học, gamification và báo cáo

**Tiến độ:** `activity_attempts`, `lesson_progress`, `exam_attempts` gắn với bộ (học sinh, trung tâm, khoá học). Gia hạn bằng mã mới không mất tiến độ. Báo cáo tách theo trung tâm.

**Nộp bài khi mạng yếu:** mỗi lần nộp gửi kèm `client_attempt_id` (uuid do app sinh), cột này UNIQUE trong `activity_attempts`. Mạng lỗi thì app giữ đáp án và gửi lại với cùng id, nên không bị cộng XP 2 lần.

**Gamification (giao diện trẻ em):**
- XP: cộng điểm của activity, chỉ tính lần hoàn thành đầu tiên.
- Streak: số ngày liên tiếp có ít nhất 1 activity hoàn thành, tính theo múi giờ của trung tâm.
- Huy hiệu theo luật viết trong code: bài đầu tiên, streak 3/7/30 ngày, xong 25/50/100% khoá, đề thi điểm tuyệt đối.
- Bảng xếp hạng tuần theo trung tâm và khoá học, top 20, hiện biệt danh.
- Có âm thanh hiệu ứng, có nút tắt.

**Báo cáo cho giáo viên:**
- Danh sách học sinh: khoá đang học, ngày hết hạn, lần học cuối, streak, XP.
- Tiến độ từng bài, điểm từng bài tập, điểm đề thi theo kỹ năng.
- Xuất Excel.

### 4.10. Trung tâm, Moov admin và các quy định

**Trung tâm:**
- Đăng ký: tên, slug, email chủ trung tâm, tick Điều khoản.
- Mời giáo viên qua email.
- Đổi logo, màu, tên app.
- Trạng thái `ACTIVE | SUSPENDED | CLOSED`. Khi CLOSED: không tạo mã, không sửa bài, học sinh vẫn học tới hết hạn.

**Moov admin:**
- Danh sách trung tâm (tìm theo tên/slug, lọc trạng thái, phân trang, kèm số dư credit), đổi trạng thái (bắt buộc ghi lý do).
- Cộng hoặc trừ credit bằng tay, bắt buộc ghi lý do.
- Tổng quan: số trung tâm, số mã đã tạo và đã kích hoạt, số học sinh. Đã làm (B10): `GET /api/moov-admin/overview` trả `{centers, codeBatches, codesCreated, codesActivated, students}`.
- Settings, quản lý kho giáo trình, gỡ nội dung, nhật ký thao tác. Gỡ nội dung: xem mục 4.8 (B10).

**Mức nạp tối thiểu:**
- Setting: `period` (tháng hoặc năm), `credits` (0 là tắt), `grace_days` (mặc định 30), cờ miễn theo từng trung tâm.
- Đã làm (B9): kỳ đầu tính từ `centers.created_at`, các kỳ sau nối tiếp; credit `TOPUP` cộng dồn từ ngày tạo nên nạp trước được dùng cho kỳ sau. Kỳ chỉ bị coi là thiếu sau khi kết thúc thêm `grace_days`. Job chạy hằng ngày 02:15 giờ Việt Nam, dùng `pg_try_advisory_xact_lock` (một instance chạy, chết giữa chừng không giữ khoá), tìm số kỳ đã quá hạn, gửi email nhắc một lần mỗi kỳ cho chủ trung tâm, rồi bật `code_issuing_blocked` với lý do `MIN_TOPUP`. Trung tâm nạp đủ số credit đã đến hạn (hoặc được miễn, hoặc setting `credits=0`) thì khoá được gỡ: từ 15/11 (A4) gỡ NGAY trong transaction cộng `TOPUP` (`MinTopupService.afterTopup`, cùng luật với job), job chỉ còn gỡ cho trường hợp miễn hay đổi setting. Trước khi khoá, job khoá dòng `centers` rồi đọc lại tổng nạp, nên IPN vừa cộng đủ lúc job đang chạy không bị khoá nhầm. Học sinh vẫn học bình thường.
- Moov admin miễn/bỏ miễn: `PATCH /api/moov-admin/centers/{id}/min-topup-exempt` `{exempt, reason}`. Miễn thì gỡ khoá ngay, không chờ job. Cờ do lý do khác không bị job gỡ.
- Chỉ tính `TOPUP` (tiền thật); Moov admin cộng tay không thay nghĩa vụ nạp. Credit nạp thừa được giữ cho kỳ sau (đúng quy tắc rollover).

**Gửi mã cho phụ huynh:**
- Khi tạo lô, trung tâm dán danh sách email phụ huynh (1 email cho 1 mã). Hoặc bấm gửi từng mã.
- Email đi qua bảng `email_outbox` và một job gửi, lỗi thì thử lại.
- Đã làm (B7): dán danh sách sau khi lô đã tạo (không nằm trong `POST /code-batches`: lỗi email không được làm hỏng việc trừ credit), mỗi dòng gửi mã số `seq` tới một địa chỉ. Danh sách chỉ gửi mã chưa gửi lần nào (A3, 15/11: mã đã gửi trả `ALREADY_SENT`, để một mã không tới hai nhà và gửi lặp không phát mã thứ hai); gửi lại cho đúng nhà là lệnh gửi một mã, sau thời gian chờ. Địa chỉ phụ huynh không lưu lâu (dữ liệu của gia đình học sinh), nên giao diện hiện "đã gửi lúc nào, mấy lần" chứ không hiện lại địa chỉ.

**PWA:**
- Route `manifest.webmanifest` sinh theo trung tâm (tên, icon, màu).
- `sw.js` chỉ cache vỏ app. Chưa học khi không có mạng.
- Cùng địa chỉ đó mở trên trình duyệt laptop là học được, không cần cài.
- Giao diện responsive: thiết kế cho điện thoại trước, rồi tablet và laptop. Trên màn hình rộng, EXAM và WRITING chia 2 cột: bài đọc bên trái, câu hỏi bên phải.
- Manifest có `short_name` tối đa 12 ký tự, icon 192 và 512 (kèm bản `maskable`) cắt từ logo trung tâm. iOS cần thêm `apple-touch-icon` 180×180.
- Gợi ý cài app hiện ngay sau khi kích hoạt mã thành công. Android dùng prompt của trình duyệt, iOS hiện hướng dẫn "Chia sẻ → Thêm vào MH chính".
- `sw.js` không cache `/api/*` và trang có dữ liệu học sinh. Cache gắn theo bản build, có bản mới thì app báo tải lại.
- Bài nghe phát bằng thẻ `<audio>` khi học sinh bấm nút Nghe. iOS chặn autoplay và tắt Web Audio khi máy ở chế độ im lặng.
- Quy tắc giao diện mobile chi tiết ở `AGENTS.md`, mục "PWA trên mobile".

**Nạp credit:**
- VNPAY: copy gateway, IPN và job đối soát từ moovpark-backend.
- Gói nạp và tỷ lệ quy đổi tiền ra credit là setting.
- Đã làm (B8): `GET /api/admin/topups/options`, `POST /api/admin/topups` (OWNER; `{credits, requestId}` trả link VNPAY), `GET /api/admin/topups[/{id}]`. IPN `GET /api/public/payments/vnpay/ipn` là nguồn sự thật; khách quay về `app.moovpark.com/payments/topup/<id>` (trang web có từ A4), trang hỏi `GET /api/public/payments/topups/{id}` để biết trung tâm rồi chuyển sang `<slug>.app.moovpark.com/admin/wallet?order=<id>`, nơi đọc trạng thái đơn bằng `GET /api/admin/topups/{id}`. Ví và sổ cho trung tâm (A4): `GET /api/admin/wallet`, `GET /api/admin/wallet/ledger` (OWNER). Job đối soát mỗi 5 phút hỏi querydr các đơn chờ quá 5 phút; Moov admin đối soát tay `POST /api/moov-admin/topups/{id}/reconcile`. Credit chỉ cộng ở một chỗ (`TopupService.settle`), đúng một lần dù IPN trùng hay chạy chồng đối soát.
- Cấu hình bên VNPAY: IPN URL `https://app.moovpark.com/api/public/payments/vnpay/ipn`, return URL `https://app.moovpark.com/payments/topup/<id>` (gửi theo từng đơn), IP máy chủ VNPAY vào `VNPAY_IPN_ALLOWED_IPS`.
- PayPal làm sau khi pilot chạy.

### 4.11. Bảng dữ liệu

Tạo bằng Flyway, đánh số `V1__...`, `V2__...`:

`centers`, `staff_users`, `center_members`, `refresh_tokens`, `platform_settings`, `audit_log`, `credit_ledger` (idempotency_key UNIQUE, balance_after), `topup_orders`, `code_batches`, `activation_codes`, `students`, `student_center_profiles`, `devices`, `otp_challenges`, `enrollments`, `courses`, `course_modules`, `lessons`, `activities`, `course_versions`, `center_courses`, `media_assets`, `activity_attempts` (`client_attempt_id` UNIQUE), `lesson_progress`, `exam_attempts`, `student_badges`, `email_outbox`, `staff_tokens`, `weekly_xp` (XP cộng dồn theo tuần, cho bảng xếp hạng), `export_jobs` (job xuất báo cáo lớn của tuần 6; xuất Excel và PDF của lô mã chạy trong request, không dùng bảng này, xem mục 4.12), `rate_limits` (đếm số lần gửi OTP, nhập mã sai).

V2 đổi `staff_users.password_hash` thành cho phép NULL (mục 4.5) và tạo `refresh_tokens`, `email_outbox`. `staff_tokens` và `rate_limits` tạo ở V3, khi có chỗ dùng. Mỗi bảng thuộc đúng một module của api, bảng phân công ở `AGENTS.md`, mục API.

SĐT và email của học sinh mã hoá AES-GCM. Tra cứu bằng blind index.

### 4.12. Tải và vận hành

**Mục tiêu giai đoạn 1:** 5 trung tâm, tối đa 2.500 học sinh, 300 học sinh học cùng lúc vào giờ cao điểm. Ở mức này API trả p95 dưới 500ms, lỗi dưới 1%.

**Sức chịu của VM:**
- e2-medium là máy shared-core: chạy bền 1 vCPU, chỉ lên 2 vCPU trong thời gian ngắn. 4 container dùng chung 1 vCPU và 4GB.
- Giả định: mỗi học sinh đang học gửi 1 request mỗi 15–20 giây. Ảnh và audio tải thẳng từ GCS, không qua VM.
- Ước lượng trần: 80–150 request/giây, tức khoảng 1.000 học sinh học cùng lúc. Con số này phải đo lại bằng load test ở tuần 7 (mục 7.4).

**Quy tắc để không nghẽn sớm** (chi tiết ở `AGENTS.md`, mục Hiệu năng):
- Gửi email hàng loạt và báo cáo lớn (xuất Excel báo cáo học sinh, tuần 6) chạy nền, không chạy trong request. Ngoại lệ: Excel và PDF thẻ in của MỘT lô mã (trần `code.max_per_batch`, mặc định 1.000) dựng vào bộ nhớ trong request rồi trả quyền chạy trước khi ghi ra mạng. Mỗi instance chỉ dựng một PDF cùng lúc và tối đa 4 Excel cùng lúc (quá thì 503 `EXPORT_BUSY`). PDF có trần riêng 2.000 thẻ (`PDF_MAX_CARDS`, quá thì 400 `EXPORT_TOO_LARGE`) vì `code.max_per_batch` nâng được tới 10.000; Excel không có trần riêng ngoài setting đó. Đo ngày 28/10 trên máy dev, lô 1.000 mã: PDF 1,6 MB mất 1,2–2,0 giây, Excel 50 KB mất 0,1 giây, đỉnh heap khoảng 110 MB (đã gồm ~45 MB nền) trong khi heap api tối đa khoảng 700 MB. Chưa đo lô 10.000 mã (Excel) và chưa đo trên e2-medium dùng chung CPU: đo lại ở tuần 7 (mục 7.4); chậm hoặc nặng quá thì chuyển sang job nền với `export_jobs` và `FileStorage` riêng tư.
- Upload stream thẳng lên GCS.
- Số liệu tổng hợp (XP tuần, streak, bảng xếp hạng, báo cáo) đọc từ bảng cộng dồn.
- Cache `course_versions` đã xuất bản và URL ký GCS.
- App học sinh lấy dữ liệu ở phía client, không SSR mỗi lần chuyển bài.
- Mọi lời gọi ra dịch vụ ngoài có timeout.
- Không giữ state trong RAM, để chạy được 2 instance api khi cần.

**Vận hành:**
- Deploy làm api ngừng vài chục giây. Caddy giữ request chờ tối đa 30 giây khi không kết nối được api (`lb_try_duration`), nên request gửi lúc đó chờ thay vì lỗi ngay. Chỉ deploy ngoài 17h–22h và không deploy khi có lịch thi (mục 2, điểm 9).
- Player giữ đáp án trên máy và gửi lại khi API lên lại.
- Backup DB 1 lần/ngày. Hỏng VM thì mất tối đa 24 giờ dữ liệu (mục 2, điểm 8).
- Cloudflare chỉ dùng DNS, nên không có chống DDoS. Rate limit OTP và kích hoạt mã nằm ở API (mục 4.5, 4.7).

**Lộ trình nâng cấp:** chỉ làm khi đo thấy dấu hiệu.

| Dấu hiệu | Việc | Đổi code |
|---|---|---|
| CPU VM trên 70% kéo dài vào giờ cao điểm, hoặc p95 trên 500ms | Đổi máy sang e2-standard-2 (2 vCPU thật, 8GB) | Không |
| Trên khoảng 1.000 học sinh học cùng lúc, hoặc cần mất dữ liệu ít hơn 24 giờ | Chuyển DB sang Cloud SQL (có khôi phục theo thời điểm) | Không, chỉ đổi `SPRING_DATASOURCE_URL` |
| Cần deploy không gián đoạn, hoặc 1 máy không đủ | Chạy 2 instance api sau Caddy | Không, nếu giữ quy tắc không lưu state trong RAM |
| Bị tấn công DDoS | Bật proxy Cloudflare, mua Advanced Certificate Manager cho `*.app.moovpark.com` | Không |

## 5. Code tái dùng

Copy code sang repo mới. Không import và không gọi sang repo cũ.

### 5.1. Backend

Đường dẫn tính từ `moovpark-backend/src/main/java/com/moovpark/moovparkbackend/`.

| Mảng | File |
|---|---|
| Thanh toán | `services/payment/PaymentGateway.java`, `services/payment/impl/VnPayGateway.java`, `utils/VnPayLibrary.java`, `security/VnPayIpnInterceptor.java`, luồng IPN ở `controllers/PaymentController.java:188`, `VnPayReconciliationJob`, `services/payment/impl/PayPalGateway.java` (verify webhook ở dòng 449), `PayPalPendingExpiryJob`, khoá đơn ở `repositories/InvoiceSubscriptionRepository.java:40` |
| Ledger | `moovpark-backend-fee-pay/.../services/talentwallet/TalentWalletService.java` (dòng 99, 177), migration `V83_2__talent_fee_wallet.sql` |
| PDF, QR, Excel, Email | `services/PdfRenderSupport.java:43` + `resources/fonts`, `services/impl/QRCodeServiceImpl.java`, `utils/ExcelImportSupport.java`, `utils/EmailLayout.java`, `services/impl/EmailServiceImpl.java`, mẫu i18n `utils/SubscriptionEmailI18n.java` |
| File | `services/impl/GcsFileServiceImpl.java` (Content-Disposition dòng 164–184), quota ở `services/quota/PlanQuotaValidator.java:271` |
| Bảo mật, PII | `utils/PiiCipher.java`, `utils/PhoneBlindIndex.java`, `utils/PhoneCanonicalizer.java`, `utils/EncryptedStringConverter.java`, `security/AuditLogFilter.java`, `exceptions/GlobalExceptionHandler.java` |
| Cập nhật nguyên tử | `repositories/PromoCodeRepository.java:21-30` |
| Khoá job | `services/points/PointBonusExpiryWarningJob.java:67` |
| Test, CI | `src/test/.../testsupport/EmbeddedPostgresAutoConfiguration.java`, `Dockerfile`, `.github/workflows/test.yml`, `.github/workflows/deploy.yml` |

**Không copy:**
- `JwtService.generatePasswordResetToken`: đặt mật khẩu mới vào JWT.
- Cách lưu OTP plain text ở `models/TalentOtpCode.java:31`.
- Revoke token không làm gì (`security/TokenController.java`).

### 5.2. Web

| Mảng | File |
|---|---|
| Khung app | `moovpark-center-web`: `src/libs/http/client.ts`, `src/libs/query-client.ts`, `messages/`, `public/sw.js`, `src/libs/pwa-install.ts`, `src/components/shell/InstallBanner.tsx`. Bố cục `src/features/<domain>/ui` lấy từ `moovpark-teacher-web` |
| Subdomain | `moovpark-web/src/proxy.ts:134-199` |
| Bảng quản trị | `moovpark-web/src/components/ui/data-table.tsx`, `pagination.tsx`, `modal.tsx`, `form-field.tsx`, `toast.tsx`, `moovpark-web/src/libs/download-xlsx.ts` |
| Studio và player | academy của moovpark-web: `src/app/admin/(dashboard)/academy/[id]/_components/course-builder-client.tsx`, `.../academy/[id]/_components/quiz-editor.tsx`, `src/app/subdomains/academy/course/[slug]/lesson/[lessonSlug]/_components/quiz-runner.tsx`, `.../lesson/[lessonSlug]/_components/lesson-viewer-client.tsx`. Kéo thả: `src/app/admin/(dashboard)/reports/_components/layout-block-builder.tsx` (dnd-kit) |
| Màn hình OTP | `moovpark-web/src/app/subdomains/talent/login/TalentLoginClient.tsx` |
| Hiển thị QR | `qrcode.react`, như `moovpark-family-web/src/screens/cards-list.tsx` |

Thư viện mới: `katex`, `function-plot`, `@dnd-kit/*`, `@playwright/test`, `openapi-typescript`.

## 6. Lộ trình

| Tuần | Ngày | Việc | Xong khi |
|---|---|---|---|
| 0 | 27–31/10 | Tạo repo, khung api và web, Flyway V1 lõi, CI. Tạo VM mới, Caddy wildcard, đổi DNS. Gửi danh sách mục 3 cho sếp | `https://test.app.moovpark.com/api/health` trả 200, TLS hợp lệ |
| 1 | 2–8/11 | **Đã xong ở api:** migration V2–V4; đăng nhập nhân sự (cookie JWT, refresh xoay vòng); đăng ký trung tâm; đặt/quên mật khẩu; email outbox + SMTP; giới hạn tần suất; trung tâm MOOV và Moov admin đầu tiên; Moov admin: danh sách trung tâm, đổi trạng thái, cộng trừ credit tay có lý do, sổ credit, settings, nhật ký thao tác; mời giáo viên và phân quyền OWNER/TEACHER (trung tâm A không đọc được trung tâm B); đổi logo/màu/tên app, sinh icon app từ logo (192, 512, maskable, apple-touch 180), endpoint `/api/public/centers/current`. **Đã xong ở web:** đăng ký trung tâm, đăng nhập, quên/đặt mật khẩu, nhận lời mời, quản trị trung tâm (tổng quan, giáo viên, thương hiệu), Moov admin (trung tâm, credit, trạng thái, cài đặt, nhật ký), e2e Playwright. **Còn lại:** trang giới thiệu (chờ nội dung) | Tạo trung tâm, đổi logo, Moov admin cộng credit, số dư đúng |
| 2 | 9–15/11 | Code Engine: tạo lô, danh sách mã, huỷ và hoàn credit, xuất Excel, PDF thẻ QR. Học sinh: OTP, thiết bị, kích hoạt, deep link, tick đồng ý. Course tối thiểu (chỉ có tên) để gắn mã | Quét QR trên thẻ PDF, đăng nhập, mã tự điền, kích hoạt thành công |
| 3 | 16–22/11 | Studio: cây khoá học, kéo thả thứ tự, upload ảnh/audio có quota, link video, xuất bản | Soạn và xuất bản 1 khoá có Module và Lesson |
| 4 | 23–29/11 | Editor và player cho CONTENT, FLASHCARD, MCQ, FILL_BLANK, MATCH, ORDER, NUMERIC. KaTeX, đồ thị. Chấm điểm phía server | Học sinh làm đủ 7 loại, điểm lưu đúng |
| 5 | 30/11–6/12 | DIALOGUE, EXAM. Kho Moov và "Thêm vào app". App học sinh: trang chủ trung tâm, danh sách khoá, bản đồ bài học, menu chuyển trung tâm, manifest theo trung tâm, giao diện trẻ em responsive cho điện thoại và laptop | Trung tâm thêm khoá từ kho, tạo mã, học sinh học được trên điện thoại và laptop |
| 6 | 7–13/12 | XP, streak, thanh năng lượng, huy hiệu, bảng xếp hạng tuần. Báo cáo giáo viên và xuất Excel. Gửi mã qua email. Bên nội dung bắt đầu nhập 2 khoá kho | Giáo viên xem đúng tiến độ và điểm |
| 7 | 14–20/12 | Nạp VNPAY và đối soát. Job mức nạp tối thiểu. Trạng thái CLOSED. Gỡ nội dung. Reset thiết bị. Rà tiếng Việt và tiếng Anh. Rà bảo mật. Backup DB. Load test k6 (mục 7.4) | Nạp VNPAY sandbox cộng credit đúng 1 lần dù IPN gọi lặp. Load test 300 học sinh ảo đạt p95 dưới 500ms |
| 8 | 21–27/12 | Đưa 5 trung tâm vào dùng, UAT, sửa lỗi | Pilot chạy |
| 9+ | 1/2027 | PayPal, SMS dự phòng (nếu chưa xong), các phần còn lại | |

Nếu trễ tiến độ, cắt theo thứ tự sau:
1. Bảng xếp hạng tuần.
2. Gửi mã qua email. Vẫn giữ Excel và PDF thẻ.
3. Dạng bài DIALOGUE.
4. Giờ đếm ngược của đề thi.

## 7. Kiểm tra

### 7.1. API

Chạy `cd api && bash ./gradlew test`. Test dùng embedded-postgres. Các case bắt buộc:

- Tạo lô khi thiếu credit: bị từ chối, số dư không đổi.
- 2 request kích hoạt cùng một mã chạy song song: chỉ 1 request thành công.
- Huỷ mã 2 lần: chỉ hoàn credit 1 lần. Mã đã kích hoạt: không huỷ được.
- IPN VNPAY gọi lặp: chỉ cộng credit 1 lần. Sai chữ ký: bị từ chối.
- Thiết bị thứ 3: bị chặn. Lần tự xoá thứ 4 trong 12 tháng: bị chặn. Máy thứ 2 bắt đầu học: máy 1 nhận 409.
- Trung tâm A không đọc và không sửa được dữ liệu của trung tâm B. Test cho mọi endpoint `/admin`.
- Dữ liệu bài học gửi cho học sinh không chứa đáp án.
- Job mức nạp tối thiểu: khoá đúng hạn, tự gỡ khoá khi trung tâm nạp đủ.

### 7.2. Web

- Chạy `npm run lint && npm run typecheck && npm run build`.
- Playwright e2e cho luồng chính: đăng ký trung tâm, soạn và xuất bản khoá, tạo mã, học sinh đăng nhập OTP (`LogOtpSender`), kích hoạt mã, làm bài, giáo viên thấy điểm.
- Luồng của học sinh chạy ở 2 kích thước: điện thoại (390×844) và laptop (1366×768).

### 7.3. Hạ tầng

- `curl -I https://abc.app.moovpark.com` trả chứng chỉ hợp lệ.
- `/manifest.webmanifest` trả đúng tên và màu của trung tâm.
- Cài app ra màn hình chính được trên Android Chrome và iOS Safari.
- Mở bằng Chrome và Safari trên laptop học được, không cần cài.
- Trên iPhone thật: kích hoạt mã bằng Safari, cài app, đăng nhập lại trong app. Danh sách thiết bị phải hiện đúng, và xoá máy Safari không tốn lượt. Bài nghe phát được khi máy ở chế độ im lặng.
- Trên một máy Android tầm trung: cài app, làm đủ các loại bài, kéo thả bằng tay không bị trang cuộn theo.

### 7.4. Tải

- Script k6 đặt ở `loadtest/`. Viết ở tuần 7, khi đã có luồng học.
- Chạy trên VM tạm cùng loại e2-medium, dựng bằng chính `infra/docker-compose.yml`, dùng `LogOtpSender`. Đo xong thì xoá VM. Không load test trên prod.
- Kịch bản: 300 học sinh ảo, mỗi em mở bài và nộp activity mỗi 15–20 giây, chạy 30 phút. Cùng lúc, 1 trung tâm tạo lô 1.000 mã và xuất PDF thẻ (PDF dựng ngay trong request, xem mục 4.12: ghi lại thời gian và RAM đo được). Thêm một kịch bản xuất song song: 5 trung tâm cùng xuất PDF và Excel (có cả một lô 10.000 mã chỉ Excel); ghi lại tỉ lệ 503 `EXPORT_BUSY`, thời gian chờ và đỉnh heap.
- Đạt khi: p95 dưới 500ms, lỗi dưới 1%, container api không khởi động lại, RAM các container không chạm `mem_limit`.
- Đạt xong thì tăng dần số học sinh ảo tới khi p95 vượt 500ms. Ghi con số trần đo được vào mục 4.12.
