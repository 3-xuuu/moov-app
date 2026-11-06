# Moov App — Kế hoạch triển khai Giai đoạn 1

**Phạm vi:** Template English và STEAM. Chỉ phần mềm. Phần AI do bạn AI làm riêng.
**Nguồn:** sếp chốt 26 câu trong "Moov App Technical & Business Specification Masterplan" (trang 3–4). Câu hỏi gốc ở `docs/MOOV_APP_GIAI_DOAN_1_CAU_HOI.md`. Spec gốc ở `docs/MoovApp_Technical_Business_Spec.docx`.
**Người làm:** 1 dev + AI agent.
**Mốc:** pilot 5 trung tâm Việt Nam cuối tháng 12/2026.
**Cập nhật:** 2026-11-06 (tuần 3 và tuần 4 xong ở bản local, đã push lên `main`. Tuần 5 chưa bắt đầu).

Mốc của sếp là tháng 10 xong Code Engine. Tài liệu này bắt đầu ngày 27/10, nên Code Engine xong khoảng giữa tháng 11. Studio và app học sinh xong đầu tháng 12. Pilot vẫn giữ cuối tháng 12.

Mọi con số liên quan tiền (giá credit, gói nạp, mức nạp tối thiểu) là setting trong trang quản trị Moov. Dev không chờ quyết định giá.

---

## Tiến độ

Chỉ ghi việc đã làm xong và đã kiểm tra. Chi tiết từng tuần ở mục 6. Cập nhật mục này mỗi khi xong một phần.

**Đang ở:** cuối ngày 6/11, nhanh hơn lịch (theo lịch là tuần 0 đến 1). Tuần 1 đến 4 xong ở bản local, kể cả e2e. Tuần 4 đạt tiêu chí "xong khi": giáo viên soạn bài tập trên giao diện (7 loại, có Markdown, KaTeX, đồ thị), học sinh làm đủ 7 loại, điểm chấm phía server và lưu đúng. CSP đã có. Hai lượt review riêng cho tuần 4 (api, rồi web) đã sửa hết các điểm có căn cứ. Tất cả đã lên `main` (`f22d0f6`, CI Web xanh). Hạ tầng (VM, DNS, deploy) hoãn, không chặn việc code. Chưa thử OTP qua SĐT thật, quét QR từ thẻ in, kéo bằng ngón tay và audio trên điện thoại thật (xem Rủi ro).

**Làm tiếp ngày mai (7/11): bắt đầu tuần 5.** Đề xuất thứ tự, mỗi mục xong thì cập nhật bảng dưới:
1. **Kho Moov và "Thêm vào app"** (api + web): trung tâm MOOV soạn giáo trình trong Studio, trung tâm khác thêm khoá từ kho. Cần trước tiên vì không có nó trung tâm chỉ dạy được nội dung tự soạn. Đọc plan mục 4.8 và 4.10 trước; bảng `center_courses` (module `content`) chưa có.
2. **App học sinh**: trang chủ trung tâm, bản đồ bài học, menu chuyển trung tâm, manifest PWA theo trung tâm (`short_name`, icon, `apple-touch-icon`), gợi ý cài app sau khi kích hoạt. Api đã có `/api/public/centers/current` và icon sinh từ logo.
3. **DIALOGUE và EXAM**: loại bài mới (thêm đúng theo hướng dẫn "Thêm loại mới" ở `AGENTS.md`: `ActivityType`, `ActivityContent`, `ActivityCodec`, bộ chấm, bộ bỏ đáp án, `ck_activities_type` bằng migration, kèm đáp án gài trong `LearningIT`). EXAM có hai cột trên màn hình rộng và giờ đếm ngược (giờ đếm ngược nằm trong danh sách cắt nếu trễ, mục 6; DIALOGUE cũng vậy).
4. **`GcsFileStorage`** để sau, khi bắt đầu hạ tầng: cần bucket và tài khoản dịch vụ GCP nên không kiểm tra thật được ở máy dev. Vẫn chặn deploy prod, nên làm trước khi dựng VM.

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
| Hạ tầng: VM, DNS, deploy | Chưa làm | Cố ý hoãn, đang chạy localhost. `infra/README.md` có sẵn các bước |
| Nền api: tenant, lỗi `ProblemDetail`, kiểm tra `Origin`, ranh giới module | Xong | Spring Modulith kiểm tra bằng `ModularityTests` |
| Đăng nhập nhân sự | Xong | Cookie JWT, refresh token xoay vòng, đăng xuất, giới hạn số lần đăng nhập |
| Đăng ký trung tâm, đặt/quên mật khẩu | Xong | Link một lần qua email, giới hạn tần suất |
| Email: hàng đợi, SMTP, mẫu vi/en | Xong | Chưa thử gửi thật qua SMTP của MoovPark |
| Trung tâm MOOV và Moov admin đầu tiên | Xong | Tạo lúc khởi động từ `MOOV_BOOTSTRAP_ADMIN_EMAIL` |
| Moov admin (api): trung tâm, trạng thái, credit tay, sổ, settings, nhật ký | Xong | Quyền kiểm tra mỗi request |
| Mời giáo viên, phân quyền OWNER/TEACHER | Xong | `CenterAccess` xét quyền theo host mỗi request. Có test trung tâm A không đọc, không sửa được B. Chưa thử gửi email mời qua SMTP thật |
| Đổi logo/màu/tên app, sinh icon, `/api/public/centers/current` | Xong | Dev và test lưu file ở thư mục máy (`LocalFileStorage`). **`GcsFileStorage` chưa làm**, cần bucket `moov-app-public`; thiếu nó api prod không khởi động |
| Web: đăng ký trung tâm, đăng nhập, quên/đặt mật khẩu, nhận lời mời, chọn trung tâm | Xong | E2E Playwright ở 1366×768 và 390×844, chạy trên stack dev thật (`npm run e2e`), chưa vào CI |
| Web: quản trị trung tâm (khung, tổng quan, giáo viên, thương hiệu) | Xong | Màu chính của trung tâm tô giao diện quản trị. Tổng quan có các bước thiết lập app; thêm số liệu khi có mã và học sinh |
| Web: Moov admin (trung tâm, credit tay, sổ, trạng thái, cài đặt, nhật ký) | Xong | `GET /api/moov-admin/centers/{id}` thêm cho màn chi tiết |
| Web: trang giới thiệu | Chưa làm | Chờ nội dung từ bên kinh doanh; tạm có lối vào đăng ký và đăng nhập |
| Code Engine (api): khoá tối thiểu, tạo lô, danh sách lô và mã, huỷ mã hoàn credit | Xong | Migration V5. Quyền: TEACHER xem, OWNER tạo lô và huỷ. Trung tâm SUSPENDED/CLOSED hoặc bị khoá do mức nạp tối thiểu không tạo được lô. Có test song song (cùng `requestId`, nhiều lô tranh số dư, huỷ cùng lúc) và test trung tâm A không đụng được B |
| Code Engine: xuất Excel, PDF thẻ QR | Xong | Ghi thẳng ra response, không job nền (xem AGENTS.md). Test giải mã từng QR trong PDF và đối chiếu link. Cỡ thẻ A4, 10 thẻ mỗi trang, in bằng máy in thường |
| Code Engine: giao diện web (khoá học, lô mã, tạo lô, tải file, huỷ mã) | Xong | E2E ở 1366×768 và 390×844. Giáo viên xem và tải, chỉ chủ trung tâm tạo lô và huỷ |
| Học sinh: đăng nhập OTP (SĐT, email), phiên, thiết bị, kích hoạt mã, gia hạn, tick Điều khoản | Xong | SĐT và email mã hoá AES-GCM + blind index. **OTP gửi tới SĐT chưa có bản thật** (Zalo ZNS, SMS): chỉ có bản log cho dev. OTP email chạy thật qua SMTP |
| Học sinh: web (link QR, đăng nhập, kích hoạt, danh sách khoá, thiết bị) | Xong | Là bản tối thiểu của tuần 2. Vỏ PWA, manifest theo trung tâm, gợi ý cài app: tuần 5 |
| Rà soát bảo mật tuần 1–2 (5/11) | Xong | Sửa 9 mục: Điều khoản không tự ghi khi lỗi tải, chặn khởi động prod với khoá dev hoặc sender `log`, OTP email mã hoá trong `email_outbox`, link đặt/quên mật khẩu cũ hết hiệu lực, access token chết khi đăng xuất/đổi mật khẩu (`sid`), đếm sai mã kích hoạt nguyên tử, Origin chỉ nhận trang Moov hoặc chính host (Moov admin chỉ ở trang Moov), đăng ký trùng email không lộ, giới hạn kích thước body. Còn mở: ngưỡng IP khi kích hoạt mã, các mục "để sau" trong báo cáo review |
| Studio: cây Course > Module > Lesson, kéo thả đổi thứ tự, xuất bản (api + web) | Xong | Migration V7 (`course_modules`, `lessons`, `course_versions`). Xuất bản chụp cả cây thành JSON bất biến. TEACHER làm được mọi việc, kể cả xuất bản (mặc định, sếp đổi được). Trung tâm SUSPENDED/CLOSED không sửa được (409 `CENTER_NOT_EDITABLE`). Trần module/bài là setting `content.max_modules_per_course` (50), `content.max_lessons_per_module` (100). Test song song (thêm, xuất bản), test trung tâm A không đụng được B, e2e bàn phím ở 2 kích thước. Chưa thử kéo bằng ngón tay trên máy thật |
| Studio: thư viện media (upload ảnh PNG/JPEG/WebP và audio MP3/M4A/WAV, quota, URL ký, xoá) | Xong (bản local) | Migration V8 (`media_assets`, `media_usage`, 2 setting trần file). Loại file nhận diện từ nội dung, không tin MIME hay đuôi. Quota giữ chỗ bằng một câu UPDATE có điều kiện (test 6 upload song song chỉ lọt 2). URL ký hạn 1 giờ, phát có `Range` cho iOS. Caddy mở 22MB riêng cho `POST /api/admin/media`. **Mới có `LocalFileStorage`** (đã qua một lượt review riêng, đã sửa các điểm có căn cứ): bản GCS (bucket `moov-app-media`, URL ký thật) chưa làm, vẫn chặn deploy prod. Web: màn `/admin/media`. Chưa thử trên điện thoại thật |
| Tuần 4, lát 1: bài tập trong Studio (api) | Xong | Migration V9 (`activities`, `activity_media`, `course_version_media`). 7 loại bài (CONTENT, FLASHCARD, MCQ, FILL_BLANK, MATCH, ORDER, NUMERIC), nội dung kiểm tra chặt (`ActivityCodec`: trường lạ bị từ chối, id không trùng, ô trống khớp đáp án). Khối nội dung gồm chữ, ảnh, audio, link YouTube/Vimeo (chuẩn hoá, host lạ bị từ chối), đồ thị. Media phải đúng loại và thuộc trung tâm; xoá media đang dùng trong bản nháp hoặc bản xuất bản mới nhất trả 409 `MEDIA_IN_USE`. Xuất bản đòi mỗi bài học có ít nhất một bài tập (409 `LESSON_EMPTY`), snapshot `schema: 2` có bài tập kèm đáp án. Chưa có giao diện soạn bài |
| Tuần 4, lát 2: phía học sinh (api) | Xong | Migration V10 (`activity_attempts`, `activity_progress`). Học sinh chỉ đọc bản đã xuất bản (`PublishedCourses`, cache theo id bản), nhận bài đã bỏ đáp án và lời giải, ORDER và vế phải của MATCH được xáo. `ActivityScorer` chấm 7 loại phía server (MCQ và NUMERIC đúng/sai, FILL_BLANK, MATCH, ORDER theo tỉ lệ), đáp án đúng và lời giải chỉ trả sau khi nộp. Nộp bài với `clientAttemptId`: gửi lại trả kết quả cũ, không tính hai lần; chỉ lần nộp đầu tính điểm (`counted`), tính bằng chính câu upsert của bảng tiến độ nên song song vẫn chỉ một lần. Quyền học theo `enrollments` còn hạn (hết hạn 403 `ENROLLMENT_EXPIRED`, chưa kích hoạt 404), qua cổng máy đang học. Hạn mức nộp bài là setting `learning.attempts_per_hour`. `lesson_progress` không làm: tiến độ bài học tính từ `activity_progress`. Đã qua một lượt review riêng, sửa 1 lỗi nặng (id của MATCH trùng đáp án) và các điểm có căn cứ (V11). Chưa có giao diện |
| Tuần 4, lát 3: player web của học sinh | Xong (6/11) | Trang chủ có link và thanh tiến độ, `/courses/<id>` (sườn kèm tiến độ), `/courses/<id>/lessons/<id>` (từng bài tập: nộp, kết quả đúng sai kèm đáp án và lời giải, làm lại). 7 player ở `web/src/features/activities/<loại>/`; MATCH nối bằng chạm, ORDER bằng nút lên/xuống. Lỗi 409 máy học (`OTHER_DEVICE_ACTIVE`) và `ENROLLMENT_EXPIRED` xử lý một chỗ (`StudentError`). E2E `learning.spec.ts` ở 2 kích thước xanh. Chưa thử trên máy thật |
| Tuần 4, lát 4: editor web của giáo viên | Xong (6/11) | Trang `/admin/courses/<khoá>/lessons/<bài>/activities/new?type=` và `/admin/courses/<khoá>/activities/<id>`; mỗi bài học trong Studio có danh sách bài tập (kéo thả, sửa, xoá hai bước, thêm theo loại). 7 editor ở `web/src/features/activities/<loại>/Editor.tsx`, mô hình dữ liệu ở `editor/model.ts` (`_k` là khoá cục bộ, không gửi lên). Lỗi `ACTIVITY_INVALID` hiện nguyên câu của api. E2E `activity-editor.spec.ts` ở 2 kích thước xanh. Chưa thử trên máy thật |
| CSP cho web | Xong (6/11) | Nonce theo request (`proxy.ts`), `script-src` không `unsafe-inline`, `frame-ancestors 'none'`, iframe chỉ YouTube-nocookie và Vimeo, ảnh/audio chỉ cùng origin và `MEDIA_ORIGIN`. Kiểm tra: toàn bộ e2e (40 lượt) xanh ở dev, `learning.spec.ts` bắt vi phạm CSP trong console; bản build production (không `unsafe-eval`) hydrate được, không vi phạm. Chưa thử với URL ký của GCS thật |
| Tuần 4, lát 5: Markdown, KaTeX, đồ thị | Xong (6/11) | `RichText` (react-markdown + remark-math + rehype-katex, `trust: false`, HTML thô và ảnh trong chữ bị bỏ, link chỉ http/https/mailto) và `GraphPlot` (function-plot), cả hai nạp bằng `next/dynamic`; chữ thường không có ký hiệu định dạng hiện ngay, không tải thư viện. Editor có khối đồ thị và gợi ý cú pháp. katex ghim `^0.19.1` bằng `overrides` (bản <0.18.2 có lỗi bypass `trust`, GHSA-238p-pmpm-9mq7). E2E `learning.spec.ts` kiểm tra nội dung thù địch (HTML thô, `javascript:`, `\href`) không chạy được |
| Review tuần 4 phần web (6/11) | Xong | 9 phát hiện của hai lượt `/code-review` (slice 3, rồi slice 4–5), đã kiểm chứng từng điểm trước khi sửa: trang chủ không được gọi API học bài (nó giành chỗ "máy đang học"), cache bài học cập nhật sau mỗi lần nộp, `clientAttemptId` bỏ khi đổi câu trả lời, đồ thị với `pi`/`e`/`ln`, tiền `$` không thành công thức, link chỉ http/https/mailto, nhập số dạng mũ, bản cache cũ không ghi đè được bài của người khác |
| Kho Moov, "Thêm vào app" | Chưa làm | Tuần 5, việc đầu tiên |
| App học sinh: trang chủ trung tâm, bản đồ bài học, menu chuyển trung tâm, manifest PWA | Chưa làm | Tuần 5 |
| DIALOGUE, EXAM | Chưa làm | Tuần 5 |
| Gamification (XP, streak, huy hiệu, xếp hạng), báo cáo giáo viên, nạp VNPAY | Chưa làm | Tuần 6 và 7 |

**Số liệu:** api có 11 migration (V1–V11), 479 test xanh. Đã chạy thật trên api dev: tải logo qua Tomcat, giới hạn 2MB trả 413, icon phát đúng. Web lint, typecheck và build xanh; 20 kịch bản e2e × 2 kích thước (1366×768, 390×844) = 40 lượt xanh.

**Rủi ro đang mở:**
- `npm audit` báo `next` 16.2.2 có lỗi DoS với Server Components (cần ≥ 16.2.3), kèm `postcss` và `sharp` đi theo `next`. Có từ trước, chưa nâng vì nâng `next` ngoài phạm vi tuần 4; làm trước khi deploy.
- Chưa có bản gửi OTP tới SĐT (Zalo ZNS, SMS): để trống `moovapp.otp.sender` thì api không khởi động, chặn deploy prod cho tới khi làm. Cần Zalo OA và mẫu ZNS được duyệt (mục 3). Email OTP không bị chặn.
- `MOOV_PII_KEY` (mã hoá SĐT và email học sinh) phải sinh ở prod và sao lưu riêng, ngoài backup DB: mất khoá là mất khả năng đọc dữ liệu đã lưu và học sinh không đăng nhập lại được bằng SĐT/email cũ.
- Chưa thử trên máy thật: quét QR từ thẻ in, cookie của app cài ra màn hình chính trên iOS (mục 7.3).
- Điều khoản chỉ là bản nháp `draft-1`, chờ luật sư (mục 3).
- Chưa có `GcsFileStorage` (xem bảng trên): chặn deploy prod cho tới khi có bucket (`moov-app-public`, `moov-app-media`) và bản cài đặt đủ `putPublic`, `putPrivate`, `signedUrl`. Dev và test dùng `LocalFileStorage`.
- Hạ tầng và việc bên kinh doanh ở mục 3 (Zalo ZNS, VNPAY, VM) chưa bắt đầu; ZNS và VNPAY cần thời gian duyệt từ bên ngoài, chậm sẽ ảnh hưởng tuần 2 và 7.
- Trạng thái trung tâm `SUSPENDED`/`CLOSED` đã chặn tạo lô mã và sửa bài trong Studio (`CENTER_NOT_EDITABLE`). Chưa chặn đăng nhập quản trị, và chưa có phía học sinh (học tới hết hạn mã, tuần 7).

**Còn thiếu của Giai đoạn 1** (ghi 2026-11-05, cập nhật 2026-11-06; việc xong thì xoá dòng ở đây và ghi vào bảng trên):

Tuần 3 (Studio) còn lại:
- [ ] `GcsFileStorage`: `putPublic`, `putPrivate` (stream), `deletePrivate`, `signedUrl` (V4, hạn 1 giờ); phát file với `nosniff` và `Content-Security-Policy: sandbox`. Cần bucket `moov-app-public`, `moov-app-media` và tài khoản dịch vụ. Chặn deploy prod.
- [ ] Job dọn file mồ côi trong storage riêng tư (file không có dòng `media_assets`). Cần trước prod.
- [x] CSP cho web (6/11): `web/src/shared/csp.ts`, gắn nonce theo từng request ở `proxy.ts`. Chưa thử với bucket GCS thật.
- [ ] Chuyển bài sang module khác (mới đổi thứ tự trong cùng module).
- [ ] Thử kéo bằng ngón tay và nghe audio trên điện thoại thật.
- [ ] Sếp xác nhận: TEACHER được xuất bản và xoá media (mặc định hiện tại).

Các tuần sau (chưa bắt đầu, chi tiết ở mục 6):
- [x] Tuần 4: editor và player web cho 7 loại bài; KaTeX, đồ thị; CSP; e2e cả luồng giáo viên soạn, học sinh làm bài (6/11). Phần còn lại ở mục "Làm tiếp ngày mai".
- [ ] Tuần 5: DIALOGUE, EXAM; kho Moov và "Thêm vào app"; app học sinh (trang chủ, danh sách khoá, bản đồ bài học, menu chuyển trung tâm, manifest PWA, giao diện trẻ em).
- [ ] Tuần 6: XP, streak, thanh năng lượng, huy hiệu, bảng xếp hạng tuần; báo cáo giáo viên và xuất Excel (job nền, `export_jobs`); gửi mã qua email; nhập 2 khoá kho.
- [ ] Tuần 7: nạp VNPAY và đối soát; job mức nạp tối thiểu; CLOSED phía học sinh; gỡ nội dung của Moov admin; reset thiết bị; rà tiếng Việt và Anh; rà bảo mật; backup DB; load test k6.
- [ ] Tuần 8: 5 trung tâm pilot, UAT.

Chặn prod, không thuộc tuần nào:
- [ ] Gửi OTP qua Zalo ZNS và SMS dự phòng (cần Zalo OA, mẫu ZNS được duyệt).
- [ ] VM GCP, DNS Cloudflare, TLS wildcard, deploy (`infra/README.md`).
- [ ] Trang giới thiệu (chờ nội dung của bên kinh doanh).
- [ ] Điều khoản thật (luật sư duyệt) thay `draft-1`.
- [ ] Thử gửi email thật qua SMTP của MoovPark (OTP, đặt mật khẩu, mời giáo viên).
- [ ] Thử trên iPhone (Safari và app đã cài) và Android tầm trung: quét QR từ thẻ in, cookie tách riêng của iOS, audio khi im lặng.
- [ ] Sinh `MOOV_PII_KEY` ở prod và sao lưu riêng.
- [ ] Việc bên kinh doanh ở mục 3 (VNPAY merchant, PayPal, SPF/DKIM, danh sách 5 trung tâm pilot): ZNS và VNPAY cần thời gian duyệt, chậm sẽ ảnh hưởng tuần 7.
- [ ] Nhỏ, để sau: ngưỡng IP khi kích hoạt mã (sếp quyết); endpoint tổng quan cho Moov admin; CI kiểm tra `schema.d.ts` lệch api; đưa e2e vào CI.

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
| 11 | Gia hạn | Học sinh nhập mã mới cùng khoá. Tiến độ cũ giữ nguyên |
| 12 | Mức nạp tối thiểu | Setting. Quá 30 ngày chưa nạp thì khoá nút "Tạo mã". Học sinh vẫn học |
| 13 | Nạp credit | VNPAY (Việt Nam), PayPal (quốc tế), cộng credit tự động. Moov admin cộng tay được |
| 14 | Giao mã cho phụ huynh | Email tự động hoặc thủ công, file Excel, PDF thẻ in có QR tự điền mã |
| 15 | Trung tâm ngừng dùng | Học sinh học tới hết hạn mã. Trung tâm không tạo mã, không sửa bài |
| 16, 17 | Đăng nhập | SĐT + OTP qua Zalo ZNS, hoặc email + OTP email. SMS chỉ là dự phòng cuối |
| 18 | Thiết bị | Tối đa 2 thiết bị. Chỉ 1 máy học tại một thời điểm. Tự xoá máy tối đa 3 lần/năm. Quá số này thì trung tâm reset |
| 19 | Học ở 2 trung tâm | 1 tài khoản dùng chung. App có menu chuyển trung tâm. Báo cáo tách riêng từng trung tâm |
| 20, 21 | App và quyền | 1 subdomain cho mỗi trung tâm. 2 vai trò: Chủ trung tâm, Giáo viên |
| 22, 23 | Báo cáo và upload | Tiến độ, điểm, streak. Ảnh và audio tối đa 2GB/trung tâm (setting). Video chỉ dán link YouTube/Vimeo |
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
11. Menu chuyển trung tâm (Câu 19) trong app đã cài ra màn hình chính: mỗi trung tâm là một subdomain (Câu 20), nên chuyển trung tâm sẽ mở trang của trung tâm kia ra ngoài app (Safari hoặc tab trình duyệt). Trên iOS còn phải đăng nhập OTP lại. Mặc định chấp nhận, vì học ở 2 trung tâm là trường hợp ít. Muốn chuyển ngay trong app thì phải bỏ subdomain riêng của app học sinh.
12. Trên iOS, app đã cài và Safari có cookie riêng. Học sinh học trên Safari rồi mới cài app có thể bị tính 2 thiết bị. Mặc định: gợi ý cài app ngay sau khi kích hoạt mã, và xoá máy chưa học bài nào thì không tính vào lượt tự xoá (mục 4.6).
13. Trung tâm SUSPENDED hoặc CLOSED không kích hoạt thêm mã (học sinh có mã chưa dùng nhận lỗi, trung tâm huỷ mã để lấy lại credit). Plan chỉ ghi "CLOSED: học sinh vẫn học tới hết hạn", chưa nói mã chưa kích hoạt. Mặc định: chặn kích hoạt.
14. Phiên đăng nhập của học sinh sống 90 ngày (nhân sự 30 ngày), vì OTP qua Zalo tốn tiền và trẻ em không nên bị bắt nhập lại mỗi tháng. Là cấu hình `moovapp.student-auth.refresh-ttl`.

## 3. Việc bên kinh doanh cần bắt đầu ngay

Các việc này cần thời gian duyệt từ bên ngoài. Nên làm từ tuần 0.

- Zalo OA và đăng ký mẫu ZNS: mẫu gửi OTP, mẫu gửi mã kích hoạt.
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
  infra/   docker-compose.yml, Caddyfile, Dockerfile.caddy, backup.sh
  .github/workflows/  api.yml, web.yml (lọc theo path), deploy có bước duyệt
```

### 4.2. Hạ tầng

- 1 VM GCP mới chạy Docker Compose gồm 4 container: `caddy`, `web` (Next standalone), `api`, `db` (postgres:16-alpine).
- File lưu ở 2 bucket GCS riêng: `moov-app-media` (riêng tư, ảnh và audio bài học) và `moov-app-public` (công khai, logo và icon app).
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
- Với SĐT: gửi qua ZNS trước, lỗi thì gửi SMS. Với email: gửi qua email.
- Code dùng interface `OtpSender`. Môi trường dev dùng `LogOtpSender` (in OTP ra log).
- Cookie của học sinh đặt trên `.app.moovpark.com`. Nhờ vậy trên trình duyệt, menu chuyển trung tâm không bắt đăng nhập lại. Ngoại lệ: app đã cài ra màn hình chính trên iOS có cookie riêng, tách khỏi Safari, nên mở trung tâm khác từ app đó phải đăng nhập lại (mục 2, điểm 11).

### 4.6. Thiết bị (Câu 18)

- API sinh `device_uid` (UUID) lần đầu trình duyệt gọi tới, đặt trong cookie HttpOnly trên `.app.moovpark.com`, hạn 1 năm. Khi đăng nhập, thiết bị được ghi vào bảng `devices`.
- Không lưu `device_uid` bằng JS (localStorage, `document.cookie`). Safari xoá dữ liệu do JS ghi sau 7 ngày không mở trang, máy cũ sẽ bị tính là máy mới và học sinh mất lượt tự xoá máy.
- Tài khoản đã có 2 thiết bị: app hiện danh sách để học sinh xoá 1 máy.
- Học sinh tự xoá tối đa 3 lần trong 12 tháng gần nhất (setting). Quá số này, app báo liên hệ trung tâm. Trung tâm có nút "Reset thiết bị".
- Xoá máy chưa học bài nào thì không tính lượt (mục 2, điểm 12). Ví dụ: tab Safari dùng để kích hoạt mã trước khi cài app.
- Chỉ 1 máy học tại một thời điểm: lưu `students.active_device_id`. Máy khác gọi API học bài sẽ nhận 409 `OTHER_DEVICE_ACTIVE`. App hỏi "Học trên máy này?" rồi chuyển phiên sang máy đó.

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
- Ghi hoặc cập nhật `enrollments`: `access_end = max(now, access_end hiện tại) + thời hạn`. Gia hạn trước khi hết hạn không mất ngày.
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
| `DIALOGUE` | Hội thoại theo kịch bản, học sinh chọn câu trả lời |
| `NUMERIC` | Điền đáp số, có sai số cho phép |
| `WRITING` | Chỉ dùng trong đề thi. Lưu bài, không chấm |

**Khối nội dung dùng chung trong đề bài:** text (markdown + `$latex$`), ảnh, audio, link YouTube/Vimeo, đồ thị (`function-plot`).

**Đề thi:** Lesson có `kind = STANDARD | EXAM`. EXAM có giờ đếm ngược, chia phần theo kỹ năng, tính điểm theo kỹ năng.

**Chấm điểm:** dữ liệu gửi cho học sinh đã bỏ đáp án. Server chấm điểm qua `ActivityScorer` theo từng loại.

**Media:**
- Upload qua server. Ảnh tối đa 5MB, audio tối đa 20MB. Kiểm tra MIME.
- Dung lượng cộng dồn vào quota của trung tâm (mặc định 2GB, setting).
- Học sinh nhận URL ký của GCS, hạn 1 giờ.
- Logo và icon app (192, 512, maskable, apple-touch 180) để ở bucket công khai `moov-app-public`, URL không hết hạn. Lý do: điện thoại lưu icon lúc cài app, URL ký hết hạn thì icon hỏng. Tên file có hash, đổi logo là ra URL mới, nên không bị cache cũ.
- Code dùng interface `FileStorage`. Dev dùng `LocalFileStorage` (thư mục trên máy), chỉ bật ở profile dev.

**Kho giáo trình Moov:**
- Moov là một bản ghi trong `centers`, loại `MOOV`, dùng chung Studio với trung tâm.
- Khoá xuất bản vào kho có `is_library = true`.
- Trung tâm bấm "Thêm vào app" thì tạo dòng trong `center_courses`.
- Studio của trung tâm mở khoá kho ở chế độ chỉ xem.
- Moov admin có nút gỡ khoá học hoặc media khi có khiếu nại.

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
- Tổng quan: số trung tâm, số mã đã tạo và đã kích hoạt, số học sinh.
- Settings, quản lý kho giáo trình, gỡ nội dung, nhật ký thao tác.

**Mức nạp tối thiểu:**
- Setting: `period` (tháng hoặc năm), `credits` (0 là tắt), `grace_days` (mặc định 30), cờ miễn theo từng trung tâm.
- Job chạy hằng ngày, dùng `pg_try_advisory_lock`. Job tìm kỳ nạp thiếu, gửi email nhắc, quá hạn thì bật `code_issuing_blocked`.
- Trung tâm nạp đủ thì tự gỡ khoá.

**Gửi mã cho phụ huynh:**
- Khi tạo lô, trung tâm dán danh sách email phụ huynh (1 email cho 1 mã). Hoặc bấm gửi từng mã.
- Email đi qua bảng `email_outbox` và một job gửi, lỗi thì thử lại.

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
