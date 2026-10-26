# Moov App — Kế hoạch triển khai Giai đoạn 1

**Phạm vi:** Template English và STEAM. Chỉ phần mềm. Phần AI do bạn AI làm riêng.
**Nguồn:** sếp chốt 26 câu trong "Moov App Technical & Business Specification Masterplan" (trang 3–4). Câu hỏi gốc ở `docs/MOOV_APP_GIAI_DOAN_1_CAU_HOI.md`. Spec gốc ở `docs/MoovApp_Technical_Business_Spec.docx`.
**Người làm:** 1 dev + AI agent.
**Mốc:** pilot 5 trung tâm Việt Nam cuối tháng 12/2026.
**Cập nhật:** 2026-10-26.

Mốc của sếp là tháng 10 xong Code Engine. Tài liệu này bắt đầu ngày 27/10, nên Code Engine xong khoảng giữa tháng 11. Studio và app học sinh xong đầu tháng 12. Pilot vẫn giữ cuối tháng 12.

Mọi con số liên quan tiền (giá credit, gói nạp, mức nạp tối thiểu) là setting trong trang quản trị Moov. Dev không chờ quyết định giá.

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
  api/     Spring Boot 3.4, Java 21, Gradle, Flyway, JPA, Postgres 16
  web/     Next.js 16 App Router, React 19, Tailwind 4, TanStack Query 5, zustand, next-intl (vi, en)
  infra/   docker-compose.yml, Caddyfile, Dockerfile.caddy, backup.sh
  .github/workflows/  api.yml, web.yml (lọc theo path), deploy có bước duyệt
```

### 4.2. Hạ tầng

- 1 VM GCP mới chạy Docker Compose gồm 4 container: `caddy`, `web` (Next standalone), `api`, `db` (postgres:16-alpine).
- File lưu ở bucket GCS riêng `moov-app-media`.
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

### 4.5. Xác thực

**Nhân sự trung tâm và nhân viên Moov:**
- Đăng nhập bằng email và mật khẩu (BCrypt). Xác minh email khi đăng ký. Quên mật khẩu: gửi link dùng một lần.
- Access JWT sống 15 phút, lưu trong cookie HttpOnly.
- Refresh token xoay vòng, lưu hash trong bảng `refresh_tokens`, thu hồi được khi đăng xuất.

**Học sinh:**
- Đăng nhập bằng SĐT (chuẩn hoá E.164) hoặc email.
- OTP 6 số, lưu dạng hash, hết hạn sau 5 phút, sai tối đa 5 lần, gửi lại sau 60 giây. Giới hạn số lần gửi theo SĐT mỗi ngày và theo IP.
- Với SĐT: gửi qua ZNS trước, lỗi thì gửi SMS. Với email: gửi qua email.
- Code dùng interface `OtpSender`. Môi trường dev dùng `LogOtpSender` (in OTP ra log).
- Cookie của học sinh đặt trên `.app.moovpark.com`. Nhờ vậy menu chuyển trung tâm không bắt đăng nhập lại.

### 4.6. Thiết bị (Câu 18)

- Trình duyệt tự sinh `device_uid` (UUID), lưu trong localStorage và cookie. Khi đăng nhập, thiết bị được ghi vào bảng `devices`.
- Tài khoản đã có 2 thiết bị: app hiện danh sách để học sinh xoá 1 máy.
- Học sinh tự xoá tối đa 3 lần trong 12 tháng gần nhất (setting). Quá số này, app báo liên hệ trung tâm. Trung tâm có nút "Reset thiết bị".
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
  - Web: type TypeScript cùng tên, đặt trong `web/src/features/activities/<type>/` (editor, player, schema).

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

**Kho giáo trình Moov:**
- Moov là một bản ghi trong `centers`, loại `MOOV`, dùng chung Studio với trung tâm.
- Khoá xuất bản vào kho có `is_library = true`.
- Trung tâm bấm "Thêm vào app" thì tạo dòng trong `center_courses`.
- Studio của trung tâm mở khoá kho ở chế độ chỉ xem.
- Moov admin có nút gỡ khoá học hoặc media khi có khiếu nại.

### 4.9. Học, gamification và báo cáo

**Tiến độ:** `activity_attempts`, `lesson_progress`, `exam_attempts` gắn với bộ (học sinh, trung tâm, khoá học). Gia hạn bằng mã mới không mất tiến độ. Báo cáo tách theo trung tâm.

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
- Danh sách trung tâm, đổi trạng thái.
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

**Nạp credit:**
- VNPAY: copy gateway, IPN và job đối soát từ moovpark-backend.
- Gói nạp và tỷ lệ quy đổi tiền ra credit là setting.
- PayPal làm sau khi pilot chạy.

### 4.11. Bảng dữ liệu

Tạo bằng Flyway, đánh số `V1__...`, `V2__...`:

`centers`, `staff_users`, `center_members`, `refresh_tokens`, `platform_settings`, `audit_log`, `credit_ledger` (idempotency_key UNIQUE, balance_after), `topup_orders`, `code_batches`, `activation_codes`, `students`, `student_center_profiles`, `devices`, `otp_challenges`, `enrollments`, `courses`, `course_modules`, `lessons`, `activities`, `course_versions`, `center_courses`, `media_assets`, `activity_attempts`, `lesson_progress`, `exam_attempts`, `student_badges`, `email_outbox`.

SĐT và email của học sinh mã hoá AES-GCM. Tra cứu bằng blind index.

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
| Studio và player | academy của moovpark-web: `course-builder-client.tsx`, `quiz-editor.tsx`, `quiz-runner.tsx`, `lesson-viewer-client.tsx`. Kéo thả: `layout-block-builder.tsx` (dnd-kit) |
| Màn hình OTP | `moovpark-web/src/app/subdomains/talent/login/TalentLoginClient.tsx` |
| Hiển thị QR | `qrcode.react`, như `moovpark-family-web/src/screens/cards-list.tsx` |

Thư viện mới: `katex`, `function-plot`, `@dnd-kit/*`, `@playwright/test`.

## 6. Lộ trình

| Tuần | Ngày | Việc | Xong khi |
|---|---|---|---|
| 0 | 27–31/10 | Tạo repo, khung api và web, Flyway V1 lõi, CI. Tạo VM mới, Caddy wildcard, đổi DNS. Gửi danh sách mục 3 cho sếp | `https://test.app.moovpark.com/api/health` trả 200, TLS hợp lệ |
| 1 | 2–8/11 | Trung tâm: đăng ký, đăng nhập, mời giáo viên, phân quyền, đổi logo/màu/tên. Moov admin: danh sách trung tâm, settings, cộng credit tay. Ledger | Tạo trung tâm, đổi logo, Moov admin cộng credit, số dư đúng |
| 2 | 9–15/11 | Code Engine: tạo lô, danh sách mã, huỷ và hoàn credit, xuất Excel, PDF thẻ QR. Học sinh: OTP, thiết bị, kích hoạt, deep link, tick đồng ý. Course tối thiểu (chỉ có tên) để gắn mã | Quét QR trên thẻ PDF, đăng nhập, mã tự điền, kích hoạt thành công |
| 3 | 16–22/11 | Studio: cây khoá học, kéo thả thứ tự, upload ảnh/audio có quota, link video, xuất bản | Soạn và xuất bản 1 khoá có Module và Lesson |
| 4 | 23–29/11 | Editor và player cho CONTENT, FLASHCARD, MCQ, FILL_BLANK, MATCH, ORDER, NUMERIC. KaTeX, đồ thị. Chấm điểm phía server | Học sinh làm đủ 7 loại, điểm lưu đúng |
| 5 | 30/11–6/12 | DIALOGUE, EXAM. Kho Moov và "Thêm vào app". App học sinh: trang chủ trung tâm, danh sách khoá, bản đồ bài học, menu chuyển trung tâm, manifest theo trung tâm, giao diện trẻ em | Trung tâm thêm khoá từ kho, tạo mã, học sinh học được |
| 6 | 7–13/12 | XP, streak, thanh năng lượng, huy hiệu, bảng xếp hạng tuần. Báo cáo giáo viên và xuất Excel. Gửi mã qua email. Bên nội dung bắt đầu nhập 2 khoá kho | Giáo viên xem đúng tiến độ và điểm |
| 7 | 14–20/12 | Nạp VNPAY và đối soát. Job mức nạp tối thiểu. Trạng thái CLOSED. Gỡ nội dung. Reset thiết bị. Rà tiếng Việt và tiếng Anh. Rà bảo mật. Backup DB | Nạp VNPAY sandbox cộng credit đúng 1 lần dù IPN gọi lặp |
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

### 7.3. Hạ tầng

- `curl -I https://abc.app.moovpark.com` trả chứng chỉ hợp lệ.
- `/manifest.webmanifest` trả đúng tên và màu của trung tâm.
- Cài app ra màn hình chính được trên Android Chrome và iOS Safari.
