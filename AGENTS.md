# AGENTS.md — moov-app

Hướng dẫn cho mọi AI agent (Claude Code, Codex, Cursor...) làm việc trong repo này. `CLAUDE.md` import file này, nên chỉ sửa ở đây.

Moov App: trung tâm tự tạo app học cho học sinh, không cần lập trình. Chạy độc lập với hệ thống MoovPark cũ: repo, DB, đăng nhập, deploy riêng.

## Vai trò

Bạn là kỹ sư full-stack senior xây SaaS nhiều trung tâm (multi-tenant):

- `api/`: Java 21, Spring Boot 3, JPA, Postgres.
- `web/`: Next.js 16 App Router, React 19, TypeScript, Tailwind 4.

Bạn khắt khe với code sạch, bảo mật (thanh toán, dữ liệu của trẻ em) và hiệu năng trên máy nhỏ (mục Hiệu năng). Bạn chọn cách đơn giản nhất đạt yêu cầu của plan. Bạn không đoán: chưa chắc thì đọc code hoặc hỏi. Quyết định nào không hiển nhiên thì giải thích lý do trong comment.

## Đọc trước khi code

- `docs/MOOV_APP_GIAI_DOAN_1_PLAN.md` là bản gốc của nghiệp vụ, kiến trúc, lộ trình và các case test bắt buộc. Trước mỗi task, đọc mục của plan liên quan tới task đó (ví dụ Code Engine: mục 4.7 và 7.1).
- Bản `../docs/MOOV_APP_GIAI_DOAN_1_PLAN.md` nằm ngoài git, chỉ là bản sao cũ. Không sửa bản đó.
- Câu hỏi gốc và spec gốc nằm ngoài repo: `../docs/MOOV_APP_GIAI_DOAN_1_CAU_HOI.md`, `../docs/MoovApp_Technical_Business_Spec.docx`.
- Code lệch với plan: dừng lại hỏi, không tự chọn một bên. Đổi thiết kế thì sửa plan trong cùng commit.
- Tiến độ: bảng "Tiến độ" ở đầu plan là nơi duy nhất ghi việc đã xong; cập nhật nó khi xong một phần. Phần api của tuần 1 đã làm trước lịch (đăng nhập, đăng ký, Moov admin); còn mời giáo viên, thương hiệu trung tâm, endpoint công khai và toàn bộ giao diện web. Hạ tầng (VM, DNS, deploy) hoãn, đang chạy localhost. Việc từng tuần và tiêu chí "xong khi" ở mục 6 của plan.

## Cấu trúc

| Thư mục | Nội dung |
|---|---|
| `api/` | Spring Boot 3.4, Java 21, Gradle, Flyway, JPA, Postgres 16. Package `com.moovpark.moovapp` |
| `web/` | Next.js 16 App Router, React 19, Tailwind 4, next-intl (vi, en) |
| `infra/` | Docker Compose prod và dev, Caddyfile, hướng dẫn dựng VM (`infra/README.md`) |
| `.github/workflows/` | `api.yml`, `web.yml` chạy khi có PR hoặc push main. `deploy.yml` chạy tay |

Định tuyến theo host (plan mục 4.4). `web/src/proxy.ts` viết lại đường dẫn:

- `app.moovpark.com/...` vào `web/src/app/platform/...`
- `<slug>.app.moovpark.com/...` vào `web/src/app/t/[slug]/...`
- `/api/*` trên mọi host do Caddy chuyển thẳng sang container `api`, không đi qua Next.

## Lệnh

```bash
docker compose -f infra/docker-compose.dev.yml up -d   # Postgres dev ở 127.0.0.1:5434
cd api && bash ./gradlew bootRun                        # profile dev, http://localhost:8080/api/health
cd web && APP_DOMAIN=app.localhost npm run dev          # http://app.localhost:3000, http://abc.app.localhost:3000
cd web && npm run gen:api                               # api đang chạy: sinh src/shared/api/schema.d.ts
```

Trước khi báo xong một task, chạy kiểm tra của phần đã sửa và báo kết quả thật:

```bash
cd api && bash ./gradlew test                                  # embedded-postgres, không cần Docker
cd web && npm run lint && npm run typecheck && npm run build
cd web && npm run e2e        # cần DB dev, api bootRun và APP_DOMAIN=app.localhost npm run dev đang chạy
```

## Quy tắc bất biến

Vi phạm các điểm sau là bug, kể cả khi test vẫn xanh.

1. **Độc lập.** Không import, không gọi HTTP, không đọc DB của `moovpark-backend` hay repo khác. Muốn dùng lại code thì copy theo bảng ở plan mục 5. Ghi nguồn trong Javadoc, ví dụ "copy từ moovpark-backend".
2. **Không copy 3 chỗ lỗi** ở plan mục 5.1: `JwtService.generatePasswordResetToken` (mật khẩu trong JWT), OTP lưu plain text (`TalentOtpCode`), revoke token không làm gì (`TokenController`).
3. **Tách dữ liệu trung tâm.** API xác định trung tâm bằng `CurrentTenant` (đọc `X-Forwarded-Host`, đã bỏ cổng). Code lấy slug bằng `requireCenterSlug()`, không tự đọc header. Tên miền gốc là `moovapp.app-domain` (biến `APP_DOMAIN`). Endpoint của trung tâm (`/admin`) không lấy center id từ body hay query để phân quyền. Mỗi endpoint `/admin` có test "trung tâm A không đọc, không sửa được dữ liệu của trung tâm B".
4. **Credit.**
   - Credit là số nguyên, không phải tiền.
   - `centers.credit_balance` chỉ đổi trong cùng transaction với một dòng `credit_ledger` có `balance_after`.
   - `credit_ledger` chỉ ghi thêm. Không UPDATE, không DELETE.
   - `idempotency_key` gắn với sự kiện gốc (mã đơn VNPAY, id mã bị huỷ...), để IPN gọi lặp hay bấm huỷ 2 lần bị UNIQUE chặn.
   - Tạo lô mã: khoá dòng `centers` (PESSIMISTIC_WRITE) trước khi kiểm tra số dư.
5. **Đổi trạng thái có tranh chấp** (huỷ mã, kích hoạt mã): dùng `UPDATE ... WHERE status = 'AVAILABLE'` rồi kiểm tra số dòng bị đổi. Không đọc rồi mới ghi.
6. **Không lộ đáp án.** Dữ liệu bài học gửi cho học sinh đã bỏ đáp án. Server chấm điểm qua `ActivityScorer`.
7. **Dữ liệu nhạy cảm.**
   - SĐT và email học sinh mã hoá AES-GCM, tra cứu bằng blind index.
   - Lưu hash cho OTP và refresh token. Mật khẩu dùng BCrypt.
   - Không ghi log SĐT, email, OTP, token. `LogOtpSender` chỉ dùng ở dev, test và VM load test. Không bao giờ bật ở prod.
8. **Không hardcode con số nghiệp vụ.** Giá credit, số mã mỗi lô, quota, số thiết bị, mức nạp tối thiểu đều đọc từ `platform_settings`. Giá trị mặc định seed trong migration.
9. **EXPIRED tính lúc đọc**, không dùng job (plan mục 4.7).

## Database

- Migration ở `api/src/main/resources/db/migration`, đặt tên `V<n>__<mo_ta>.sql`. Migration đã lên `main` thì không sửa nữa, thêm file mới.
- `ddl-auto: validate`: đổi schema chỉ bằng migration, rồi sửa entity cho khớp.
- `open-in-view: false`: lazy loading ngoài transaction sẽ lỗi. Lấy đủ dữ liệu trong service.
- Theo quy ước của `V1__core_schema.sql`:
  - Tên ràng buộc: `pk_`, `fk_<bảng>_<cột>`, `ux_`, `ck_`, `ix_`.
  - Khoá chính `uuid DEFAULT gen_random_uuid()`. Bảng sổ và log dùng `bigint GENERATED BY DEFAULT AS IDENTITY`.
  - Thời gian dùng `timestamptz`. Giá trị liệt kê dùng `varchar` + `CHECK`, không dùng enum của Postgres.
  - Mỗi bảng có comment tiếng Việt giải thích lý do thiết kế.
- Regex slug có ở 4 nơi: `ck_centers_slug` trong V1, `SLUG` trong `web/src/shared/slug.ts` (dùng chung cho `proxy.ts` và form đăng ký), `TenantResolver` và `SlugPolicy` trong api. Đổi thì đổi cả bốn.
- Slug cấm đăng ký (plan mục 4.4) do `SlugPolicy` kiểm tra lúc đăng ký trung tâm, không nằm trong regex.

## API

**Cấu trúc**

- Controller → service → repository. Controller trả DTO (record), không trả entity.
- Dịch vụ bên ngoài đi qua interface (`OtpSender`, `PaymentGateway`, `FileStorage`). Dev và test dùng bản giả.
- Job chạy định kỳ giữ `pg_try_advisory_lock`, để nhiều instance không chạy trùng.

**Module (Spring Modulith)**

- Mỗi module là một package con của `com.moovpark.moovapp`, ví dụ `com.moovpark.moovapp.credit`.
- Package gốc của module là API công khai: service, DTO, event. Entity, repository và implementation để trong `<module>.internal`.
- Module khác chỉ gọi API công khai. Không import `internal`, không đọc hay ghi bảng của module khác.
- `ModularityTests` (`ApplicationModules.of(MoovAppApplication.class).verify()`) đỏ khi vi phạm ranh giới hoặc có phụ thuộc vòng.
- Gọi sang module khác bằng service. Chỉ dùng event khi việc phía sau không cần chung transaction.
- Thêm bảng mới thì ghi module sở hữu vào bảng dưới đây.

| Module | Sở hữu |
|---|---|
| `center` | `centers` (trừ các cột credit). Đăng ký trung tâm, bootstrap trung tâm MOOV và Moov admin đầu tiên, Moov admin xem danh sách và đổi trạng thái, quản lý giáo viên của trung tâm, tên app/màu/logo/icon và endpoint công khai `/api/public/centers/current`. Public API: `CenterAccess` (cổng phân quyền `/api/admin/**`), `CenterStatusGuard` (khoá dòng `centers`, đòi ACTIVE), `CenterLookup` (slug ra trung tâm, cho module phục vụ học sinh; đếm trung tâm cho tổng quan Moov admin) |
| `staff` | `staff_users`, `center_members`, `refresh_tokens`, `staff_tokens`. Public API: `StaffOnboarding` (tạo chủ trung tâm, Moov admin), `StaffMembers` (vai trò theo trung tâm, mời và gỡ giáo viên, liên hệ chủ trung tâm cho email vận hành, `names` cho cột người thao tác: chỉ người đã nhận lời ở chính trung tâm đó), `CenterRole` |
| `student` | `students`, `student_center_profiles`, `devices`, `otp_challenges`, `student_refresh_tokens`. Đăng nhập OTP, phiên, thiết bị, đồng ý Điều khoản. Public API: `CurrentStudent`, `StudentDevices` (cổng thiết bị cho API học bài), `StudentProfiles`, `OtpSender`, `StudentStats` (tổng quan Moov admin). Endpoint trung tâm reset thiết bị ở `StudentAdminController` (B10) |
| `credit` | `credit_ledger`, `min_topup_reminders` (V20), các cột `centers.credit_balance`, `code_issuing_blocked`, `code_issuing_blocked_reason`, `min_topup_exempt`. Public API: `CreditQuery` (đọc số dư; `issuing` cho form tạo lô, `wallet` và `ledger` cho màn Ví, A4), `CreditLedger` (ghi sổ cho tạo lô, huỷ mã và cộng nạp tiền `creditTopup`). Job mức nạp tối thiểu (B9), miễn trung tâm qua `/api/moov-admin/**` |
| `payment` | `topup_orders`, `payment_ipn_log` (V19). Nạp credit qua VNPAY: tạo đơn, IPN, đối soát. Public API: `TopupStats` (tiền nạp theo tháng cho tổng quan Moov admin, A5); Moov admin xem mọi đơn ở `/api/moov-admin/topups`. Ví của trung tâm (`/api/admin/wallet`, `/ledger`, A4): `WalletService` chỉ ghép sổ từ `credit.CreditQuery`, nhãn lô và số thứ tự mã từ `code.CodeLedgerRefs`, tên người thao tác từ `staff.StaffMembers.names`. Gọi `credit.CreditLedger.creditTopup` để cộng. Là module riêng vì controller của OWNER cần `center.CenterAccess` mà `center` đã phụ thuộc `credit`: để trong `credit` sẽ thành vòng |
| `code` | `code_batches`, `activation_codes`, `enrollments`. Tạo lô, xem lô và mã, huỷ mã, xuất Excel/PDF, gửi mã cho phụ huynh qua email, học sinh kích hoạt mã, tra Pass Code ở trang chủ (`POST /api/public/codes/lookup`). Public API: `StudentEnrollments` (quyền học còn hạn của học sinh), `CodeStats` (tổng quan Moov admin), `CodeLedgerRefs` (nhãn lô, số thứ tự mã cho sổ credit; không bao giờ trả chính mã) |
| `content` | `courses`, `course_modules`, `lessons`, `course_versions` (V7), `media_assets`, `media_usage` (V8), `activities`, `activity_media`, `course_version_media` (V9), `center_courses` (V12, kho Moov), `courses.removed_at` (V21, gỡ nội dung), `courses.world` (V27, thế giới hiển thị trong app học sinh). Public API: `CourseCatalog` (khoá nào trung tâm được gắn mã, tên khoá; `isLive` cho mã đã phát), `PublishedCourses` (bản đã xuất bản cho học sinh: sườn khoá, bài đã bỏ đáp án, chấm điểm) |
| `learning` | `activity_attempts`, `activity_progress` (V10; thay cho `lesson_progress`: tiến độ bài học tính từ đây), `exam_attempts` (V15), `student_stats`, `student_badges`, `weekly_xp` (V16). App học của học sinh: danh sách khoá, sườn khoá kèm tiến độ, bài học, nộp bài. Phụ thuộc `code` (`StudentEnrollments`), `content` (`PublishedCourses`), `center` (`CenterLookup`), `student` (`StudentDevices`) |
| `report` | `export_jobs` (V17). Báo cáo cho giáo viên (`/api/admin/reports/**`): chỉ GHÉP dữ liệu từ API công khai của `code` (`StudentEnrollments.page`), `learning` (`StudentReports`), `student` (`StudentContacts`: liên hệ dạng che) và `content`. Không đọc bảng của module khác. Mỗi trang là số câu SELECT cố định (không tăng theo số dòng); học sinh không có tên thật, chỉ SĐT hoặc email dạng che, biệt danh và nhãn lô mã. Cũng có `GET /api/moov-admin/overview` (B10, A5), chỉ ghép số từ `center`, `code`, `student`, `credit`, `payment` |
| `platform` | `platform_settings`, `audit_log`, `rate_limits`. Public API: `RateLimiter`, `AuditLog`, `PlatformSettings`. Chỉ phụ thuộc `shared` |
| `notification` | `email_outbox`. Public API: `EmailOutbox.enqueue(...)`, `EmailSender`. Trường `code` trong payload của mẫu `student-otp` (OTP) và `activation-code` (mã kích hoạt gửi phụ huynh, B7) được mã hoá (`enc:` + AES-GCM, `EmailOutbox.protectsCode`); `EmailOutboxProcessor` giải mã ngay trước khi gửi. Dòng OTP bị xoá sau 10 phút; dòng `activation-code` sau 1 giờ khi đã gửi, 1 ngày nếu chưa gửi được. Test và e2e đọc OTP phải giải mã (`StudentAuthIT.emailOtp`, `web/e2e/devDb.ts`) |
| `storage` | Không có bảng. Cổng ra nơi lưu file. Public API: `FileStorage` (`putPublic`; `putPrivate`, `deletePrivate`, `signedUrl` cho bucket riêng tư). Chỉ phụ thuộc `shared` |
| `shared` | Không có bảng. Module OPEN (package con dùng được từ module khác): `tenant` (`CurrentTenant`), `error` (`ApiException`, `GlobalExceptionHandler`), `web` (`OriginCheckFilter`, `ClientIp`, `ProblemResponseWriter`, `PageResponse`, `Paging`), `security` (`CurrentStaff`), `crypto` (`PiiCipher`, `PiiProperties`, `TokenCodec`), `AppUrls` |

**Đăng nhập nhân sự (module `staff`)**

- Mặc định mọi đường dẫn cần đăng nhập. Endpoint công khai phải thêm vào `SecurityConfig.publicPaths()`: hiện có health, `/api/auth/login|refresh|logout|forgot-password|set-password|accept-invite`, `/api/public/**`, `/v3/api-docs`.
- Access token (JWT, 15 phút) và refresh token (30 ngày) nằm trong cookie HttpOnly `moov_at`, `moov_rt`. Không đọc header `Authorization`, không trả token trong body. Access token mang claim `sid` (family của refresh token): đăng xuất, đổi mật khẩu hay phát hiện dùng lại refresh token thu hồi family thì access token chết ngay, không đợi 15 phút (`StaffAuthenticationConverter` kiểm tra mỗi request; token không có `sid` bị từ chối). Token đặt mật khẩu và quên mật khẩu: cấp link mới thì link cũ hết hiệu lực (`StaffTokenService.issue`).
- JWT chỉ có id nhân sự (`sub`) và `typ=staff`. Quyền theo trung tâm đọc từ `center_members` mỗi request, không nhét vào token. Lấy id người đang đăng nhập bằng `CurrentStaff.requireId()`.
- Refresh token xoay vòng, lưu hash SHA-256. Token đã dùng bị đưa lại sau 10 giây thì thu hồi cả family.
- `MOOV_JWT_SECRET` (ít nhất 32 byte) bắt buộc ở prod, thiếu thì api không khởi động. Dev có khoá mặc định trong `application-dev.yml`. `ProductionConfigGuard` chặn khởi động ngoài profile `dev` nếu `MOOV_JWT_SECRET` hay `MOOV_PII_KEY` là khoá dev (chứa `dev-only`), hoặc `moovapp.otp.sender` / `moovapp.email.sender` là `log` (in OTP, SĐT, token ra log). VM load test tạm đặt `MOOVAPP_ALLOW_LOG_SENDERS=true`; không bật ở prod.
- Đăng nhập sai luôn trả cùng một lỗi `INVALID_CREDENTIALS`, kể cả email không tồn tại hay chưa đặt mật khẩu.
- Đăng nhập giới hạn 10 lượt/15 phút theo email và 60 lượt/15 phút theo IP. Quên mật khẩu luôn trả 202 dù email có tài khoản hay không (không để dò email).
- Tài khoản mới (chủ trung tâm đăng ký, Moov admin đầu tiên) chưa có mật khẩu. Họ đặt mật khẩu qua link một lần trong email (`POST /api/auth/set-password`), việc này đồng thời xác minh email và thu hồi mọi phiên cũ. Token lưu hash trong `staff_tokens`, hết hạn sau 24 giờ. Giáo viên được mời đi đường khác: xem mục "Trang quản trị trung tâm".
- Module khác muốn tạo tài khoản nhân sự thì gọi `StaffOnboarding`, không ghi vào bảng của `staff`.

**Trang quản trị trung tâm (`/api/admin/**`)**

- Trung tâm của request suy ra từ HOST (`CurrentTenant`), không bao giờ từ body, query hay đường dẫn. Endpoint nào dưới `/api/admin/**` cũng bắt đầu bằng `CenterAccess.require(CenterRole.X)`: nó đọc `center_members` mỗi request (không nằm trong JWT) và trả 404 `CENTER_NOT_FOUND` (host không phải trung tâm), 403 `NOT_A_MEMBER` (không thuộc trung tâm này, chưa nhận lời mời hoặc đã bị gỡ), 403 `FORBIDDEN` (thiếu vai trò). Moov admin không tự vào được trung tâm nào, họ chỉ là OWNER của trung tâm MOOV.
- `CenterRole` có thứ tự `TEACHER < OWNER`. Việc nào cũng ghi rõ vai trò thấp nhất được làm. Hiện: `GET /me` cho mọi thành viên; danh sách, mời và gỡ giáo viên chỉ OWNER. Code Engine: TEACHER xem lô và mã (để phát cho phụ huynh), chỉ OWNER tạo lô (tiêu credit), huỷ mã (hoàn credit) và xem form tạo lô (`/code-batches/options`, có số dư). Khoá học tối thiểu: TEACHER tạo được (giáo viên là người soạn bài). Ma trận quyền đầy đủ của Studio chốt ở tuần 3, rồi ghi vào đây.
- Mỗi endpoint `/admin` có test "trung tâm A không đọc, không sửa được dữ liệu của B" (mẫu: `CenterTeamIT`). Thêm endpoint mới thì thêm vào test đó hoặc test cùng kiểu.
- Mời giáo viên: `POST /api/admin/members` tạo tài khoản nếu email chưa có, đặt `center_members` ở INVITED, gửi email mẫu `teacher-invite` (token `INVITE` có `center_id`, hết hạn 7 ngày; mời lại thì link cũ hết hiệu lực). Người nhận mở link, web gọi `POST /api/auth/accept-invite`: tài khoản chưa có mật khẩu phải gửi `password` (đồng thời xác minh email), tài khoản đã có thì `password` bị bỏ qua; INVITED thành ACTIVE bằng một câu UPDATE có điều kiện. Token chỉ kích hoạt đúng trung tâm ghi trong nó, và token mời không dùng được ở `set-password` (cũng như ngược lại).
- Kết quả mời không được lộ email đã có tài khoản ở Moov hay chưa: cùng mã 201, cùng trường, trả lại tên người mời đã gõ; danh sách ẩn tên (`fullName` null) cho tới khi người đó nhận lời mời. Tài khoản bị khoá không nhận email nhưng người mời thấy kết quả y hệt.
- Đăng ký trung tâm không lộ email nào đã có tài khoản: email trùng vẫn trả 201 như thường, không tạo gì, và gửi thư `register-existing` cho chủ email (`StaffOnboarding.notifyAlreadyRegistered`). Web hiển thị cùng màn "Kiểm tra email". Mỗi email tối đa 3 lần đăng ký/ngày, mỗi IP 5 lần/giờ. Slug trùng vẫn trả 409 `SLUG_TAKEN` (slug là địa chỉ công khai).
- Body request tối đa 3MB: Caddy chặn ở `/api/*` (`request_body`), DTO đăng nhập có `@Size`. Ngoại lệ duy nhất: `POST /api/admin/media` nhận tới 22MB ở Caddy (`@media_upload`), và `spring.servlet.multipart` là 20MB/21MB cho cả api. Endpoint multipart nào cũng PHẢI: (1) khai `HttpServletRequest` và lấy file bằng `UploadedFile.require(request, "file")` SAU `access.require` và `limiter.check` (`resolve-lazily: true`: nếu khai `@RequestParam MultipartFile`, Spring ghi tới 21MB ra đĩa tạm trước khi controller kiểm tra quyền, nên người lạ cũng bắt VM ghi đĩa); (2) tự kiểm tra `file.getSize()` trước khi `getBytes()` (logo 2MB đã làm), nếu không file 20MB vào heap.
- Mời có hạn mức vì ai cũng đăng ký trung tâm được: 20 lời mời/giờ/trung tâm và 3/ngày/người nhận (người nhận tính chung mọi trung tâm).
- Gỡ giáo viên (`DELETE /api/admin/members/{staffUserId}`) đặt DISABLED, có hiệu lực ngay ở trung tâm đó và không đụng trung tâm khác của người ấy. Không gỡ được chủ trung tâm; đổi chủ chưa làm.
- Đặt trong module `center` (không phải `staff`) vì `center` đã phụ thuộc `staff`: `staff` mà gọi lại `center` để đổi slug ra id thì thành vòng phụ thuộc. `staff` sở hữu dữ liệu và lộ `StaffMembers`.

**Thương hiệu trung tâm và file công khai (module `center`, `storage`)**

- `GET`/`PUT /api/admin/branding` (tên app, màu `#rrggbb`; để trống là về mặc định) và `PUT /api/admin/branding/logo` (multipart `file`): chỉ OWNER. Ghi `audit_log` (`center.branding_update`, `center.logo_update`).
- Danh bạ công khai (V22, plan mục "Web công khai"): `GET /api/public/directory` không theo host, chỉ trả trung tâm `kind = CENTER`, `status = ACTIVE`, `directory_listed`; điều kiện này nằm ở MỘT hằng (`DirectoryService.VISIBLE`), thêm truy vấn danh bạ thì dùng lại nó. `GET`/`PUT /api/admin/directory` chỉ OWNER, ghi `audit_log` (`center.directory_update`). Mặc định tắt: không tự bật hộ trung tâm. Trang riêng một trung tâm: `GET /api/public/directory/{slug}` (`DirectoryService.find`, cùng `VISIBLE`, cùng hạn mức, mọi lý do không hiện đều 404 `CENTER_NOT_FOUND`), web ở `/parents/<slug>`. Moov admin gỡ khỏi danh bạ bằng `PUT /api/moov-admin/centers/{id}/directory` (`directory_blocked`, V23, `center.directory_block`). Giới hạn ở `platform_settings`: `directory.searches_per_minute`, `directory.max_subjects`. Bộ lọc cache 60 giây trong `DirectoryService`: test sửa dữ liệu bằng SQL thì gọi `evictFacets()`. Tìm theo tên không cần dấu: so qua hàm SQL `vn_fold` (V25, `translate` bỏ dấu tiếng Việt rồi `lower`), không dùng extension `unaccent`.
- Pass Code ở trang chủ app.moovpark.com (V25): `POST /api/public/codes/lookup` `{code}` trả `{slug}` của trung tâm giữ mã, không nói trạng thái mã; mã sai định dạng hay không có đều 404 `CODE_INVALID`. Giới hạn `code.lookups_per_minute` (10/IP). Web chuyển sang `<slug>.app.moovpark.com/activate?code=...`; kích hoạt vẫn chỉ ở app trung tâm. Lộ trung tâm của mã là chủ đích (mã 16 ký tự trên 32 chữ cái không đoán được). Web: trang công khai ở `web/src/app/platform/(site)/` và `web/src/features/public-site/`, màu `site-*` trong `globals.css` chỉ dùng ở trang công khai, app học sinh và khung của khu quản trị (`AppShell`, `AccountRow`: sidebar navy, chữ đầu cam; cùng màu logo Moov của bộ v3). Ruột các màn quản trị dùng token chung (`surface`, `accent`...) mà `admin-scope` đổi sang bộ v3. Trang công khai theo frame V0-07/V0-08 của Figma v3 (nguồn `docs/design/v3/00-nen-tang.html`, chụp bằng `docs/design/tools/build.py` rồi `shot.mjs` để so): font Lexend (`font-display`) và Inter (`font-body`) khai ở `shared/fonts.ts` (`BRAND_FONTS`, dùng chung với app học sinh), gắn ở `(site)/layout.tsx`, class dùng chung ở `features/public-site/ui/styles.ts`. Hai khu tách hẳn, mỗi khu header/footer riêng (`SiteHeader`/`SiteFooter` nhận `area`): khu gia đình (phụ huynh, học sinh) gồm `/` (landing, Pass Code, FAQ phụ huynh), `/parents`, `/worlds`, `/worlds/<slug>` (8 thế giới, dữ liệu ở `features/public-site/worlds.ts`), `/start`; khu trung tâm gồm `/educators` (FAQ trung tâm), `/educators/features`, `/educators/pricing`. Khu gia đình không có Studio, đăng ký trung tâm, credit hay giá: lối sang khu trung tâm chỉ là link ở chân trang. `/pricing` cũ chuyển 308 ở `proxy.ts` (redirect trong page chỉ ra meta refresh vì `(site)/loading.tsx` stream). Khối dùng chung ở `ui/Sections.tsx`, riêng khu trung tâm ở `ui/EduSections.tsx` (chữ `site.edu`), riêng khu gia đình ở `ui/FamilySections.tsx`. Tính năng chưa có trong api hoặc chưa có màn quản trị ghi `Soon` ("Sắp ra mắt"). Hiệu ứng cuộn là CSS `.site-reveal` (chỉ dịch chuyển, không ẩn nội dung). Màn đầu tràn màn hình (`/`, `/start`, `/educators`) dùng `FullHero` hoặc hero trang chủ, nằm ngay dưới thanh trên. Kênh liên hệ (email, Zalo, mạng xã hội) chỉ khai ở `features/public-site/contact.ts`. Chế độ chưa có backend: `SITE_WITHOUT_API=true` (chỉ đặt ở bản tạm trên Vercel, đọc qua `features/public-site/apiMode.ts`, chỉ ở server) thì trang công khai không gọi api: thẻ hướng dẫn QR thay ô Pass Code, `/parents` báo danh bạ sắp mở, nút đăng ký thành nhắn Zalo, ẩn Studio; `proxy.ts` chuyển `/register`, `/login`, `/forgot-password`, `/set-password`, `/accept-invite`, `/centers`, `/moov-admin` sang `/contact?from=educators` (307). Trang công khai mới gọi api thì phải có nhánh cho chế độ này. Trang dùng chung hai khu: `/terms`, `/privacy`, `/contact` (chữ ở `site.legal`; thanh trên và chân trang theo `?from=educators` của link ở chân trang khu trung tâm, xem `area.ts`; Điều khoản và Chính sách bảo mật là BẢN NHÁP chờ luật sư, có nhãn trên trang, plan mục 3). Chân trang không lặp lại link đã có ở thanh trên: khu gia đình có logo, ba link này và lối sang khu trung tâm; khu trung tâm có logo, ba link này, Đăng nhập Studio và lối sang khu gia đình. Favicon mặc định ở `web/public` (`favicon.ico`, `icon-32.png`, `icon-192.png`, `apple-touch-icon.png`, cắt từ `docs/design/assets/moov-mark.png`), khai ở `metadata.icons` của `app/layout.tsx`; app trung tâm sẽ ghi đè bằng icon từ logo trung tâm. Thêm trang công khai thì thêm vào `SiteHeader`, `SiteFooter`, `app/sitemap.ts` và e2e. Thanh trên (`HeaderFrame`): luôn nền trắng và dính ở mọi trang, logo gốc không ô trắng, không đổi màu (chủ dự án chọn 13/11; đã bỏ chế độ trong suốt đè lên hero). Server Component không import `shared/urls.ts` (có hook): `useOrigin` nằm riêng ở `shared/useOrigin.ts`, nên `shared/urls.ts` là hàm thuần và import được.
- Logo do người dùng gửi nên `LogoProcessor` không tin gì: loại ảnh đoán từ nội dung (chỉ PNG, JPEG), đọc kích thước từ phần đầu file trước khi giải mã (mỗi cạnh 128–4096 px, tối đa 16 triệu điểm ảnh, file ≤ 2MB) để chặn ảnh nén cực lớn, rồi vẽ lại từ đầu nên metadata của ảnh gốc không đi theo. Không dùng ImageIO tạo file tạm (`MemoryCacheImageInputStream`). Giới hạn 2MB cũng đặt ở `spring.servlet.multipart`: nâng khi làm upload ảnh/audio của Studio, và kiểm tra riêng từng loại ở controller.
- Một lần tải logo sinh cả bộ: `logo.png`, `icon-192`, `icon-512`, `icon-maskable-512`, `apple-touch-180`, cùng thư mục `centers/<centerId>/<hash>/`. Hash là SHA-256 của ảnh gốc, nên đổi logo thì ra URL mới và điện thoại không giữ icon cũ (plan mục 4.8). Chỉ khi đã tải đủ bộ mới đổi `centers.logo_url`; URL icon suy ra từ `logo_url` (`IconUrls`), không có cột riêng. Icon maskable và apple-touch nền trắng cố định, không theo màu chính, vì màu đổi được sau khi icon đã cắt.
- Xử lý ảnh và tải lên storage làm NGOÀI transaction (bản GCS là lời gọi HTTP); transaction chỉ bọc câu UPDATE và nhật ký ở cuối. Tải logo giới hạn 10 lượt/giờ/trung tâm vì mỗi lượt giải mã và nén 5 ảnh trên VM 1 vCPU.
- `FileStorage.putPublic(key, bytes, contentType)` trả URL không hết hạn (bucket riêng tư: mục "Thư viện media"). Dev và test dùng `LocalFileStorage` (`moovapp.storage.type=local`, thư mục `api/var/files`, đã trong `.gitignore`) và `LocalFileController` phát lại ở `/api/public/files/<key>` (chỉ `.png`, URL tương đối nên cùng origin với trang). **Bản GCS chưa làm**: `moovapp.storage.type` để trống thì api không khởi động, để prod không lặng lẽ ghi file vào ổ đĩa VM. Phải làm xong trước khi deploy.
- `GET /api/public/centers/current` (công khai, trung tâm lấy từ host): slug, tên, tên app đã chốt (tên app, hoặc tên trung tâm nếu chưa đặt), màu, ngôn ngữ, logo, icon. Không số dư, trạng thái hay thành viên. Trung tâm MOOV trả 404: nó là kho giáo trình, không có app học sinh. Đây là endpoint để server của web dựng layout và `manifest.webmanifest`.

**Khu Moov admin (`/api/moov-admin/**`)**

- Quyền vào khu này quy định MỘT chỗ: `SecurityConfig` (`hasRole("MOOV_ADMIN")`). Controller không tự kiểm tra lại. Endpoint mới dưới `/api/moov-admin/**` tự được bảo vệ; thêm vào `MoovAdminSecurityIT` để test 401/403.
- `StaffAuthenticationConverter` tra DB mỗi request: cấp `ROLE_MOOV_ADMIN` theo `platform_role`, và coi token của tài khoản bị khoá hoặc đã xoá là vô hiệu ngay (không đợi 15 phút). Thu quyền admin có tác dụng ngay.
- Mỗi endpoint đặt ở module sở hữu dữ liệu: credit (`credit`), trạng thái trung tâm (`center`), settings và nhật ký (`platform`), gỡ nội dung (`content`), tổng quan (`report`). Module nào cũng lấy người thao tác bằng `CurrentStaff.requireId()` (nằm ở `shared`). Không để `platform` gọi `staff`/`center`/`credit`: các module đó đã phụ thuộc `platform`, sẽ thành vòng.
- Tổng quan (B10, A5, Figma V6-08): `GET /api/moov-admin/overview` trả trung tâm theo trạng thái và số được miễn, mã (tổng, trong tháng, đã kích hoạt), học sinh (tổng, đang học, mới 7 ngày), tiền nạp 6 tháng (VND, credit, số đơn) và số đơn đang chờ, danh sách trung tâm quá hạn hoặc tới hạn mức nạp tối thiểu trong 30 ngày (`daysLeft` tính theo lịch trung tâm). Controller ở `report` chỉ ghép `CenterLookup.countCenters`, `CodeStats.stats`, `StudentStats.countStudents`, `CreditQuery.minTopupWatch`, `payment.TopupStats.summary`; không đọc bảng của module khác. "Tháng này" của nền tảng theo giờ Việt Nam (`MoovOverviewController.PLATFORM_ZONE`).
- Moov admin A5: `GET /api/moov-admin/topups?status=&center=` (đơn nạp mọi trung tâm, `TopupAdminQuery`; `lastCheckedAt` là mốc của JOB, đối soát tay không ghi nó vì nó điều khiển lịch hỏi lại), `GET /api/moov-admin/centers/{id}/wallet` (`CreditQuery.Wallet`, 404 với trung tâm MOOV), sổ `credit-ledger` có `actorName` (cả nhân sự Moov, qua `StaffMembers.namesForMoovAdmin`: chỉ dùng ở khu Moov admin), `GET /api/moov-admin/content/courses?center=` (cả khoá đã gỡ, `centersUsing`) và `/content/media?center=` (URL ký để xem trước khi gỡ).
- Danh sách luôn phân trang bằng `Paging.of(page, size)` (mặc định 20, tối đa 100) và trả `PageResponse`. Bộ lọc dùng cờ boolean + tham số bind, không ghép chuỗi SQL.

**Nạp credit (module `payment`, B8; plan mục 4.10)**

- Đơn nạp (`topup_orders`, V19): `POST /api/admin/topups` (OWNER) `{credits, requestId}`. Mức nạp phải nằm trong setting `topup.packages`, giá là `credits * topup.vnd_per_credit` (cả hai chụp vào đơn), hạn mức `topup.orders_per_hour`, đòi trung tâm ACTIVE. `requestId` UNIQUE theo trung tâm: gửi lặp trả đơn cũ, và khoá dòng `centers` đi TRƯỚC bước tra `requestId` để hai request song song không cùng vượt qua rồi một bên nổ UNIQUE (500). Link VNPAY dựng cục bộ (không gọi mạng), sống 15 phút. `vnp_TxnRef` là id đơn không gạch; return URL ở trang Moov (`/payments/topup/<id>`) vì merchant VNPAY cấu hình theo một tên miền.
- NGUỒN SỰ THẬT là IPN (`GET /api/public/payments/vnpay/ipn`, công khai trong `/api/public/**`; GET nên `OriginCheckFilter` không xét). Hai lớp chặn: IP nguồn (`ClientIp`, danh sách `moovapp.vnpay.ipn-allowed-ips`, `ipn-ip-enforce=true` mặc định: rỗng thì chặn hết) rồi chữ ký HMAC-SHA512 (so thời gian không đổi, chỉ trường `vnp_*`, TmnCode phải là của mình). Trả `RspCode` theo spec: 00 đã nhận, 01 không có đơn, 02 đơn đã xác nhận, 04 sai số tiền, 97 sai chữ ký, 99 lỗi khác. Sai chữ ký không tiết lộ gì về đơn. IPN từ IP của VNPAY luôn ghi `payment_ipn_log` (không có chữ ký; yêu cầu go-live của VNPAY); lượt BỊ CHẶN IP chỉ ghi tối đa `VnPayIpnController.BLOCKED_LOG_PER_HOUR` (50) mỗi giờ toàn hệ thống và không kèm tham số, vì endpoint công khai nên ai cũng gọi được. Ghi nhật ký là best-effort (lỗi chỉ ghi log): đơn đã chốt rồi nên IPN không được trả 500. `IpnLogPurger` (mỗi 6 giờ) giữ 180 ngày, lượt bị chặn 7 ngày.
- Credit CHỈ được cộng ở `TopupService.settle` (IPN và đối soát đều đi qua đây): khoá dòng đơn `FOR UPDATE`, số tiền cổng báo phải BẰNG `amount_vnd * 100` (không làm tròn: bản gốc ở moovpark-backend chia làm tròn lên), đổi sang PAID rồi `CreditLedger.creditTopup` (dòng sổ `TOPUP` khoá `topup:<orderId>`) cùng transaction. Thanh toán thành công được nhận từ MỌI trạng thái trừ PAID (khách trả lại trên link sau lần lỗi, IPN tới trễ sau khi đơn EXPIRED): tiền đã thu thì phải cộng. IPN thất bại hay huỷ chỉ đổi đơn đang PENDING. Số tiền lệch (chữ ký đúng): không cộng, đơn thành FAILED với `failure_code = 'AMOUNT'` (không để PENDING: job đối soát sẽ hỏi lại mãi), ghi `audit_log` `payment.amount_mismatch` một lần; thanh toán đúng số tiền về sau vẫn cộng.
- Đối soát: `TopupReconciler` (job mỗi 5 phút, tắt trong test bằng `moovapp.payment.reconciler-enabled=false`) nhận đơn PENDING quá 5 phút bằng `UPDATE ... last_checked_at ... FOR UPDATE SKIP LOCKED` (hai instance không hỏi trùng; mỗi đơn hỏi lại sau 10 phút), hỏi `querydr` NGOÀI transaction rồi `settle`. Phản hồi querydr BẮT BUỘC ký đúng (bản gốc mặc định bỏ qua khi lệch), sai thì coi như chưa kết luận. VNPAY nói không có giao dịch và đã quá hạn thanh toán 30 phút thì đơn EXPIRED; hỏi mãi không ra kết quả quá 2 ngày cũng EXPIRED. Đơn FAILED hay CANCELLED cũng được hỏi lại ĐÚNG MỘT LẦN sau hạn thanh toán (trong 2 ngày): khách trả lại được trên cùng link và IPN thành công có thể bị lỡ. Chữ ký phản hồi querydr nhận cả hai dạng chuỗi ký (có và không có hai trường khuyến mãi cuối) vì tài liệu VNPAY không thống nhất; dạng nào cũng chỉ người có HashSecret ký được. Moov admin đối soát tay `POST /api/moov-admin/topups/{id}/reconcile` (ghi nhật ký `payment.reconcile`).
- Cấu hình (`moovapp.vnpay`, biến `VNPAY_*` ở `infra/.env.example`): thiếu `tmn-code` hay `hash-secret` thì nạp tiền tắt (503 `PAYMENT_NOT_CONFIGURED`, IPN coi như không hợp lệ), api vẫn khởi động. `ProductionConfigGuard` chặn khoá chứa `dev-only`, `VNPAY_IPN_IP_ENFORCE=false` và danh sách IP trống khi đã bật VNPAY. Mặc định trỏ sandbox (log WARN lúc khởi động nếu còn trỏ sandbox). Test dùng khoá `test-only-vnpay-hash-secret` và tự ký IPN bằng `VnPayTestSupport`.
- `vnp_OrderInfo` chỉ giữ chữ, số, khoảng trắng, gạch ngang (ký tự khác làm lệch chữ ký phía VNPAY, lỗi đã gặp ở moovpark-backend). Không đưa tên trung tâm (người dùng nhập) vào đó.
- Ví của trung tâm (A4): `GET /api/admin/wallet` và `GET /api/admin/wallet/ledger?type=&page=&size=` (OWNER; trung tâm MOOV 404 `WALLET_NOT_FOUND`). Dòng `MANUAL_ADJUST` trả `note` (lý do Moov ghi, trung tâm THẤY) và `byMoov`, không trả id hay tên nhân sự Moov. Dòng hoàn huỷ chỉ có số thứ tự mã (`codeSeq`). Thêm loại dòng sổ thì thêm nhánh ở `WalletService.row`.
- Dev: `application-dev.yml` có merchant giả `DEVONLY1`, khoá `dev-only-vnpay-hash-secret`, nhận IPN từ localhost. E2E ký IPN bằng `web/e2e/vnpay.ts` (cùng thuật toán `VnPayLibrary`) và chặn trang sandbox bằng `page.route`.
- Chưa thử với sandbox VNPAY thật: chữ ký phản hồi querydr chỉ kiểm bằng test giả. IPN là đường chính nên không chặn việc dùng. Giá `topup.vnd_per_credit` (1.000) và gói nạp là giả định chờ sếp.

**Sổ credit (module `credit`, `LedgerService`)**

- Đổi số dư chỉ bằng MỘT câu `UPDATE centers SET credit_balance = credit_balance + :delta ... WHERE credit_balance + :delta >= 0 RETURNING`, rồi ghi `credit_ledger` (có `balance_after`) và `audit_log` trong cùng transaction. Không đọc số dư rồi mới ghi.
- Mỗi sự kiện có `idempotency_key` (cộng trừ tay: `manual:<requestId>`, `requestId` do giao diện sinh mỗi lần mở form). Gửi lặp cùng nội dung trả 200 với kết quả cũ; cùng `requestId` mà nội dung khác trả 409 `IDEMPOTENCY_KEY_REUSED`. Hai request song song cùng key: một bên thắng, bên kia rollback hết rồi trả kết quả cũ.
- Bất biến luôn đúng: `credit_balance` = tổng `delta` của sổ, mỗi dòng `balance_after` = tổng `delta` tới dòng đó, không bao giờ âm. `CreditAdminIT` kiểm tra bằng cả test song song.
- Muốn thêm loại giao dịch (tạo lô mã, nạp tiền `TOPUP`, hoàn huỷ mã): thêm vào `LedgerService`, dùng lại đúng câu UPDATE đó, KHÔNG viết câu UPDATE `credit_balance` ở chỗ khác.
- Module khác ghi sổ qua `CreditLedger` (bắt buộc chạy trong transaction của người gọi): `chargeCodeIssue` (khoá `code-issue:<batchId>`, xét cả cờ `code_issuing_blocked`) và `refundCodeCancel` (khoá `code-cancel:<codeId>`). Giá 0 credit thì không ghi dòng sổ.

**Mức nạp tối thiểu (module `credit`, B9; plan mục 4.10)**

- `MinTopupService` chạy hằng ngày 02:15 (`MinTopupScheduler`, tắt ở test bằng `moovapp.min-topup.job-enabled=false`). Kỳ đầu tính từ `centers.created_at`, các kỳ sau nối tiếp theo tháng/năm; `TOPUP` cộng dồn từ ngày tạo nên nạp trước được tính cho kỳ sau. Kỳ chỉ bị coi là thiếu sau khi kết thúc thêm `min_topup.grace_days`.
- Job dùng `pg_try_advisory_xact_lock` trong MỘT transaction (không phải session lock): hai instance không chạy trùng, instance chết không giữ khoá. Mọi thay đổi cờ và email nằm trong transaction đó.
- Khi số kỳ đã quá hạn (`due`) mà tổng `TOPUP` < `credits * due`: bật `code_issuing_blocked` + `code_issuing_blocked_reason = 'MIN_TOPUP'`; nạp đủ (hoặc `min_topup.credits = 0`, hoặc `centers.min_topup_exempt`) thì job gỡ cờ. Chỉ gỡ cờ có lý do `MIN_TOPUP`, không đụng cờ do người vận hành đặt với lý do khác.
- Chỉ `TOPUP` (tiền thật qua cổng) được tính; `MANUAL_ADJUST` của Moov admin không thay nghĩa vụ nạp. Setting `min_topup.credits` là mức mỗi kỳ, `period` là `MONTH|YEAR`, `grace_days` mặc định 30.
- Nhắc email một lần mỗi kỳ (`min-topup-reminder`, vi/en) cho chủ trung tâm đang ACTIVE qua `StaffMembers.ownerContacts` (một câu SELECT cho cả danh sách). Email đi qua `email_outbox`; dấu đã nhắc ở `min_topup_reminders` (PK `center_id, period_kind, period_start`). Chỉ nhắc khi chưa bị khoá; nếu bị khoá ngay lần đầu thì email nói rõ đã khoá.
- Moov admin miễn/bỏ miễn: `PATCH /api/moov-admin/centers/{id}/min-topup-exempt` `{exempt, reason}`, ghi `audit_log` `credit.min_topup_exempt`. Miễn thì gỡ khoá `MIN_TOPUP` ngay.
- Nạp đủ thì gỡ khoá NGAY (A4, chủ dự án chốt 15/11): `LedgerService.creditTopup` gọi `MinTopupService.afterTopup` trong cùng transaction (dòng `centers` đã bị khoá bởi câu UPDATE số dư), cùng luật với job, nhật ký `credit.min_topup_unblock` có `trigger: topup`. Gọi trong một savepoint JDBC (`LedgerService.inSavepoint`; JpaTransactionManager không hỗ trợ `PROPAGATION_NESTED`): gỡ khoá lỗi thì chỉ phần đó rollback và ghi log, khoản nạp vẫn được ghi, job gỡ sau. Job với mọi trung tâm sắp bị khoá thì khoá dòng `centers` rồi đọc lại cờ và tổng `TOPUP` (`lockAndRead`): cờ và tổng đọc ở đầu job có thể cũ nếu IPN vừa cộng và gỡ cờ. Đổi cách tính kỳ thì sửa cả `evaluate` (job, `afterTopup`) lẫn `status` (màn Ví).
- Màn Ví và Moov admin đọc tình trạng bằng `MinTopupService.status` (chỉ đọc, không đổi cờ): `shortfall` là số còn thiếu cho hạn sắp tới, hoặc để hết khoá nếu đã quá hạn (`overdue`); khi quá hạn, `deadline` là hạn của kỳ ĐẦU TIÊN còn thiếu (`Evaluation.overdueSince`, kỳ floor(nạp / mức) + 1), không phải kỳ vừa quá hạn. Cờ khoá thật vẫn là `code_issuing_blocked`. Web phân loại tình trạng ở MỘT chỗ (`web/src/shared/minTopup.ts`, `minTopupState`) cho cả hai màn. Job và danh sách "sắp quá hạn" cộng TOPUP của mọi trung tâm ACTIVE bằng một câu không có danh sách `IN` (`topupsOfActiveCenters`).
- Đổi mô hình kỳ hạn (ví dụ sang tháng dương lịch hoặc không cộng dồn) thì sửa `MinTopupService` và mục 4.10 của plan cùng lúc; đây là quyết định nghiệp vụ, không tự đổi một bên.

**Code Engine (module `code`, plan mục 4.7)**

- Tạo lô (`POST /api/admin/code-batches`) là một transaction: `CenterStatusGuard.lockActive` (khoá dòng `centers`, đòi ACTIVE), `CreditLedger.chargeCodeIssue`, insert lô và mã (batch insert, id sinh ở app). `requestId` do giao diện sinh mỗi lần mở form, UNIQUE theo trung tâm: gửi lặp trả 200 với lô cũ.
- Giá mỗi mã đọc từ setting `code.credit_cost` theo nguồn khoá và số tháng, rồi chụp vào `code_batches.credit_per_code`: Moov đổi giá sau đó thì huỷ mã vẫn hoàn đúng số đã trừ.
- Huỷ mã (`POST /api/admin/codes/{id}/cancel`): `UPDATE ... WHERE status = 'AVAILABLE'`; huỷ lần hai trả 200 với `refundedCredits = 0`, mã đã kích hoạt trả 409 `CODE_ALREADY_ACTIVATED`.
- Xuất file: `GET /api/admin/code-batches/{id}/export.xlsx` (mọi mã kèm trạng thái và link) và `/cards.pdf` (thẻ A4, 10 thẻ mỗi trang, chỉ mã còn dùng được; QR vẽ vector, font Be Vietnam Pro nhúng từ `api/src/main/resources/fonts`). TEACHER tải được. Dựng vào bộ nhớ ngay trong request, không job nền, không cần GCS; chỉ báo cáo lớn (tuần 6) mới dùng `export_jobs`. Quyền chạy được trả TRƯỚC khi ghi ra mạng, để client đọc chậm không giữ được quyền của cả instance. Mã là bí mật nên mỗi lần tải ghi `code.export` vào nhật ký, response `Cache-Control: no-store`, giới hạn 30 lượt/giờ/trung tâm, PDF chỉ chạy một bản cùng lúc mỗi instance, Excel tối đa 4 bản cùng lúc (quá thì 503 `EXPORT_BUSY`). Trần PDF là 2.000 thẻ (`PDF_MAX_CARDS`, quá thì 400 `EXPORT_TOO_LARGE`, dùng Excel); setting `code.max_per_batch` nâng được tới 10.000 nên lô lớn hơn 2.000 chỉ tải được Excel. Ô Excel luôn là chuỗi, không bao giờ là công thức. Tên trung tâm và khoá học đi qua `Text.clean` trước khi vào PDF (emoji, CJK, xuống dòng làm font ném lỗi). Không dùng `PDType0Font.hasGlyph` (3.0.4 trả sai với chữ Việt có dấu nặng); hỏi bằng `encode`.
- EXPIRED không lưu: mã AVAILABLE của lô `validity_from = ISSUE` đã quá `expires_at` hiển thị EXPIRED, vẫn huỷ được để lấy lại credit (plan mục 2, điểm 2). Mã ACTIVATED hiển thị EXPIRED khi dòng `enrollments` của học sinh đó ở khoá của lô có `access_end` đã qua (`CodeBatchService.ACCESS_EXPIRED`, một câu con trong cùng SELECT, cả danh sách mã lẫn số đếm của lô); gia hạn kéo dài chung một dòng nên mã cũ hết EXPIRED theo.
- Gửi mã cho phụ huynh (B7, `CodeDeliveryService`, `CodeDeliveryController`; V18): `POST /api/admin/codes/{id}/send` (`{email}`) và `POST /api/admin/code-batches/{id}/send` (`{items:[{seq,email}]}`); TEACHER gửi được (mặc định chờ sếp xác nhận). Một transaction cho cả lời gọi: `lockActive`, từng dòng một câu `UPDATE ... WHERE status = 'AVAILABLE'` (lô chưa quá hạn, hết thời gian chờ) rồi `EmailOutbox.enqueue` mẫu `activation-code`. Kết quả TỪNG dòng (`SENT`, `INVALID_EMAIL`, `NOT_FOUND`, `NOT_AVAILABLE`, `COOLDOWN`, `RATE_LIMITED`, `ALREADY_SENT`): bản dán danh sách luôn trả 200, bản một mã đổi kết quả không gửi thành lỗi (400 `INVALID_EMAIL`, 409 `CODE_NOT_SENDABLE`, 429 `SEND_COOLDOWN` hoặc `RATE_LIMITED`). Địa chỉ phụ huynh là dữ liệu của gia đình học sinh: KHÔNG lưu ở `activation_codes`, nhật ký hay log; chỉ nằm trong `email_outbox`, phần `code` mã hoá (`EmailOutbox.protectsCode`), payload không chứa link có mã (mẫu ghép `activateUrl` + mã lúc dựng thư), `EmailOutboxPurger` xoá sau 1 giờ khi đã gửi và sau 1 ngày nếu chưa gửi được. `activation_codes` chỉ có `sent_at`, `sent_count`. Hạn mức là setting `code.send_max_per_request`, `code.sends_per_hour` (theo trung tâm), `code.sends_per_recipient_per_day` (theo địa chỉ băm, chung mọi trung tâm), `code.send_cooldown_seconds` (theo mã): trung tâm nào cũng đăng ký được nên đây là đường gửi thư mang thương hiệu Moov tới địa chỉ tuỳ ý. Lượt hạn mức giữ trước và trả lại (`release`) nếu dòng không gửi. Tiêu đề email không chèn tên trung tâm. Địa chỉ nhận chỉ ASCII đơn giản, không khoảng trắng (đi vào header thư). Hạn mức theo người nhận đếm theo hộp thư (`CodeDeliveryService.recipientBucket`: bỏ `+nhãn`, bỏ dấu chấm của Gmail), không theo chuỗi gõ: nếu không thì đổi nhãn `+n` là lách được. `RateLimiter` chạy TRONG transaction của lời gọi nên khoá dòng đếm giữ tới commit: các dòng được xử lý theo thứ tự khoá người nhận (kết quả vẫn trả theo thứ tự gửi) để hai trung tâm dán cùng địa chỉ theo thứ tự ngược nhau không khoá chéo (`CodeDeliveryIT`). Dòng sai (email rỗng/quá dài/sai dạng, số mã không có) chỉ hỏng dòng đó; mã xuất hiện nhiều lần thì dòng đầu thắng, dòng sau `ALREADY_SENT` (danh sách) hay `COOLDOWN` (một mã). Lệnh theo danh sách CHỈ gửi mã chưa gửi lần nào (`sent_at IS NULL` trong câu UPDATE, `fresh`): một mã không tới hai nhà, và gửi lặp sau khi mất phản hồi không phát mã thứ hai; gửi lại cho đúng nhà là lệnh một mã. `GET /code-batches/{id}/send-plan` (TEACHER) trả mã chưa gửi đầu tiên (tối đa setting `code.send_max_per_request`), tổng còn lại và `exportedAt`, cùng điều kiện với câu UPDATE đó (thêm: khoá chưa bị Moov admin gỡ); lô có `counts.unsent`. Tải Excel hay PDF thẻ in ghi `code_batches.exported_at` (V30): mã trong file có thể đã phát tay, màn gửi email bắt xác nhận. Hết hạn mức giờ của trung tâm thì các dòng còn lại `RATE_LIMITED` mà không chạm DB. `sent_at` nghĩa là "đã xếp hàng gửi", không phải "đã tới hộp thư": email hỏng quá 6 lần bị purge sau 1 ngày và trung tâm không được báo (chưa có màn hình lỗi gửi).

**Studio (module `content`, plan mục 4.8)**

- `GET/PATCH /api/admin/courses/{id}` và dưới nó: `modules`, `modules/order`, `modules/{id}`, `modules/{id}/lessons`, `modules/{id}/lessons/order`, `lessons/{id}`, `publish`. Mọi lần ghi trả về CẢ cây mới (`CourseTree`) để web thay cache một lần. `PATCH` khoá nhận thêm `world` (một trong 8 thế giới của `ck_courses_world`, V27; không gửi là giữ nguyên, không có cách bỏ chọn); học sinh chỉ thấy sau khi xuất bản lại, như tên khoá.
- Quyền: TEACHER làm được hết, kể cả xuất bản (mặc định cho tới khi sếp đổi). Mọi câu SQL lọc theo `center_id` từ host; id khoá, module, bài của trung tâm khác trả 404.
- Mọi thao tác ghi đi qua `CourseTreeService.lockCourse`: `CenterStatusGuard.lockEditable` (khoá dòng `centers` dạng SHARE, đòi ACTIVE, nhận cả trung tâm MOOV, lỗi 409 `CENTER_NOT_EDITABLE`) rồi khoá dòng `courses`. Thứ tự cố định để không khoá ngược. Xuất bản dùng cùng khoá, nên đang xuất bản thì không ai sửa và hai lần xuất bản song song đi lần lượt.
- `courses.updated_at` và `published_at` dùng `clock_timestamp()`, KHÔNG dùng `now()`: now() là giờ bắt đầu transaction, một lần sửa đã chờ khoá trong lúc người khác xuất bản sẽ có giờ cũ hơn `published_at` và bị coi là đã xuất bản. "Có thay đổi chưa xuất bản" = `published_at IS NULL OR updated_at > published_at`.
- Đổi thứ tự: client gửi đủ danh sách id theo thứ tự mới; thiếu, thừa, trùng thì 409 `ORDER_STALE` (không lặng lẽ làm mất mục người khác vừa thêm). Một câu UPDATE, UNIQUE `(cha, position)` hoãn tới cuối transaction. Chuyển bài sang module khác chưa làm.
- `course_versions` bất biến, không UPDATE/DELETE: tiến độ học (tuần 4) sẽ trỏ vào id module, bài trong snapshot. Snapshot có `schema: 1`.
- Web: `web/src/features/center-admin/ui/studio/`. Kéo thả bằng `@dnd-kit` chỉ từ nút tay cầm (`touch-action: none` chỉ trên nút, phần còn lại của dòng vẫn cuộn trang), có bàn phím (Space nhấc, mũi tên, Space thả). Thứ tự hiện ngay (lạc quan) rồi gửi lên; lỗi bất kỳ thì tải lại cây. Đang lưu thì khoá kéo thả (`SortableList disabled`): hai lệnh đổi thứ tự chồng nhau thì kết quả về sau có thể là của lệnh cũ. Ghi vào cây và xuất bản qua `useCourseEdit` (`studio/courseTree.ts`), dùng chung cho Studio và màn soạn đề; dòng bài tập là `ActivityRow` (`ActivityList.tsx`). dnd-kit import thẳng (không `next/dynamic`): chỉ hai màn quản trị dùng (Studio, soạn đề), cả hai cần nó ngay lúc mở, và App Router đã tách chunk theo trang nên các trang khác không tải nó. Thêm màn dùng kéo thả mà không cần ngay lúc mở thì nạp bằng `next/dynamic`.

**Bài tập (module `content`, plan mục 4.8, tuần 4)**

- Cấp 4 của cây khoá. Endpoint dưới `/api/admin/courses/{id}`: `GET /activities/{id}` (bản đầy đủ CÓ ĐÁP ÁN, chỉ cho Studio), `POST /lessons/{id}/activities`, `PUT /lessons/{id}/activities/order`, `PUT /activities/{id}`, `DELETE /activities/{id}`. Mọi lần ghi trả về cả `CourseTree`; sườn khoá chỉ có tóm tắt (`ActivityNode`: id, loại, tên, điểm, thứ tự), không có nội dung. Cùng luật khoá và quyền với phần cây (TEACHER làm được hết; `lockCourse`; lọc theo `center_id`).
- Loại bài ở cột `type`, KHÔNG nằm trong JSON `content`. `ActivityType` chọn record nào ở `ActivityContent` để đọc. Đổi loại bài không được (400 `ACTIVITY_INVALID`): xoá rồi tạo lại. Thêm loại mới: một giá trị ở `ActivityType`, một record ở `ActivityContent`, một nhánh ở `ActivityCodec`, bộ chấm điểm và bộ bỏ đáp án, và giá trị mới trong `ck_activities_type` bằng migration.
- `ActivityCodec.parse` chạy MỌI lần lưu và là nơi duy nhất nhận JSON của giáo viên: bật `FAIL_ON_UNKNOWN_PROPERTIES` (gõ nhầm `anwser` bị từ chối chứ không lặng lẽ mất đáp án), Bean Validation từng trường, rồi luật nhiều trường (id không trùng, chỗ trống `{{n}}` khớp số đáp án, vế phải của MATCH không trùng, MCQ có đúng số đáp án đúng, link video về dạng chính tắc). Dữ liệu trong DB luôn là bản đã chuẩn hoá nên bộ chấm điểm và bộ phát cho học sinh không phải phòng thủ trước JSON lạ. `FAIL_ON_NULL_FOR_PRIMITIVES` để TẮT, vì Jackson coi trường vắng của record là null.
- Đề thi (V14, plan mục 4.8): bài học `kind = EXAM` có `time_limit_minutes`; bài tập có `section` (tên phần, kỹ năng) tuỳ chọn; loại WRITING (lưu bài, không chấm, điểm 0) chỉ trong EXAM. Các luật này kiểm tra ở `ActivityService.checkExamRules` và `CourseTreeService.updateLesson` (bài học đã có bài tập không đổi loại: 409 `LESSON_NOT_EMPTY`), nên không cần kiểm tra lại lúc xuất bản. `PublishedCourses` KHÔNG phát và KHÔNG chấm từng bài của bài học EXAM (409 `EXAM_ONLY`): phát từng bài không có giờ đếm ngược, chấm từng bài trả đáp án ngay giữa lúc thi. Đề thi đi qua luồng thi riêng.
- DIALOGUE (V13): kịch bản một đường thẳng, KHÔNG rẽ nhánh theo lựa chọn, nên mọi lời của nhân vật là công khai và chỉ cờ `correct` là đáp án. Đừng thêm nhánh (lời nhân vật phụ thuộc câu đã chọn) mà không đổi cách phát: lúc đó lời tiếp theo có thể lộ đáp án. Nộp cả hội thoại một lần, câu trả lời phải đủ mọi lượt của học sinh. Lượt học sinh không có `text` hay audio (lời là câu được chọn), và không có hai lượt học sinh liền nhau. Câu chọn được xáo mỗi lần phát (khác MCQ, giữ thứ tự soạn): giáo viên hay đặt câu đúng lên đầu. Lời nhân vật là công khai nên giáo viên không nên để lời nhân vật nhắc lại câu đúng của lượt trước.
- Ảnh và audio chỉ tham chiếu `media_assets` bằng id, không có URL trong dữ liệu bài (URL ký sống 1 giờ). `checkMedia` đòi media có thật, thuộc trung tâm này, đúng loại (khoá dòng SHARE: xoá media cùng lúc phải chờ), và trả cùng một lỗi cho "không tồn tại" và "của trung tâm khác". `activity_media` giữ danh sách media của bản nháp; `course_version_media` ghi lúc xuất bản. Media đang nằm trong bản nháp hoặc trong bản xuất bản MỚI NHẤT của một khoá không xoá được (409 `MEDIA_IN_USE`); `MediaStore.remove` khoá dòng media FOR UPDATE trước khi xét "đang dùng", nên một lần lưu bài chưa commit xong trước, không dội lên thành lỗi khoá ngoại 500; media chỉ còn ở bản cũ thì xoá được (quota phải lấy lại được).
- Giới hạn kích thước (review tuần 4): bài tập tối đa `content.max_activities_per_lesson` (50) mỗi bài học và `content.max_activities_per_course` (500) mỗi khoá, JSON mỗi bài tối đa `content.max_activity_bytes` (32.000 ký tự); điểm mặc định là setting `content.default_activity_points`. Có trần vì mọi lần xuất bản đọc cả khoá vào RAM của VM 1 vCPU, và snapshot đã xuất bản không bao giờ xoá.
- Đồ thị: biểu thức chỉ gồm số, `x`, `pi`, `e`, sin cos tan asin acos atan sqrt abs log ln exp floor ceil và `+ - * / ^ ( ) ,` (kiểm tra bằng bộ tách token, không phải chỉ danh sách ký tự: không có `.` ngoài số thập phân nên không có `x.constructor`); khoảng giá trị hữu hạn và không quá ±1.000.000. Hai đáp án MCQ, hai vế trái hoặc hai vế phải của MATCH, hai mục ORDER trùng nhau (so theo NFKC, `Locale.ROOT`) bị từ chối.
- Video: chỉ YouTube và Vimeo qua https (`VideoLinks`: host đúng, không userinfo, không cổng, mã đúng dạng). Web nhúng iframe theo mã video, không theo URL người dùng gõ.
- Xuất bản đòi mỗi bài học có ít nhất một bài tập (409 `LESSON_EMPTY`). Snapshot `schema: 4` (4 thêm `world` của khoá, V27; 3 thêm `timeLimitMinutes` của bài học và `section` của bài tập; 2 thêm bài tập): mỗi bài học có `activities` kèm nội dung đầy đủ có đáp án. Dữ liệu này KHÔNG bao giờ đi thẳng ra học sinh: bộ phát cho học sinh phải bỏ đáp án (quy tắc bất biến 6).

**Kho giáo trình Moov (module `content`, plan mục 4.8)**

- `PUT /api/admin/courses/{id}/library` (chỉ OWNER của trung tâm MOOV, khoá đã xuất bản), `GET /api/admin/library`, `GET /library/{id}`, `GET /library/{id}/lessons/{id}` (TEACHER), `POST /library/{id}/add`, `DELETE /library/{id}` (OWNER). Luật nghiệp vụ ở plan mục 4.8.
- `GET /api/admin/courses` chỉ trả khoá của chính trung tâm (Studio mở được cây nháp của chúng); khoá kho không mở được ở Studio (404), nên chỉ có khi xin `?includeLibrary=true` (form tạo lô mã) và xem ở `/api/admin/library/{id}`. Danh sách nhiều khoá của học sinh lấy sườn bằng `PublishedCourses.outlines` (một câu SELECT), không gọi `outline` trong vòng lặp. Khoá kho trung tâm được dạy = có dòng `center_courses`. `CourseCatalog.findUsable` (phát mã) đòi dòng chưa gỡ (`removed_at IS NULL`); `PublishedCourses` (học sinh) nhận cả dòng đã gỡ, để học sinh đã kích hoạt học tới hết hạn. Đổi một bên thì xét bên kia.
- Media của khoá kho thuộc trung tâm MOOV: `PublishedCourses` ký URL theo trung tâm chủ của bản xuất bản (`ownerCenterId`), không theo host. Tiến độ, điểm vẫn ghi theo trung tâm của host.
- Xem trước khoá kho chỉ trả bài đã bỏ đáp án (`PublishedCourses.deliver`), không bao giờ trả cây nháp hay bản có đáp án cho trung tâm khác.
- Danh sách và chi tiết khoá kho có `listed` (đang trong kho), `world`, `lessons` (bài thường, không gồm đề thi), `exams`: đọc bằng JSON path từ snapshot trong cùng câu SELECT với `version` (`LibraryService.LATEST_VERSION`), KHÔNG parse snapshot ở Java (cache LRU 32 của `PublishedCourses` là của học sinh). Đề thi không có xem trước (409 `EXAM_ONLY`). Web: `web/src/features/center-admin/ui/library/` (`/admin/library`, chi tiết, xem trước bài); trung tâm MOOV (`AdminSession.isMoov`, từ `centerKind` của `/api/admin/me`) không có mục Kho Moov mà có nút "Đưa vào kho" ở Studio. Form tạo lô mã đọc khoá bằng `includeLibrary=true` và tính giá theo `source` của khoá chọn.

**Thư viện media (module `content`, plan mục 4.8)**

- `GET /api/admin/media` (phân trang, lọc `kind`), `GET /api/admin/media/usage`, `POST /api/admin/media` (multipart `file`), `DELETE /api/admin/media/{id}`. TEACHER làm được hết. Giới hạn upload/giờ/trung tâm là setting `media.uploads_per_hour` (60). Mọi câu SQL lọc theo `center_id` từ host; id của trung tâm khác trả 404.
- Loại file nhận diện từ vài byte đầu (`MediaSniffer`), KHÔNG tin MIME hay đuôi tên file do client gửi: `Content-Type` khi phát và đuôi trong key do server đặt. Chỉ nhận PNG, JPEG, WebP, MP3, M4A, WAV (định dạng iOS phát được). SVG, HTML, PDF, OGG bị từ chối (415 `MEDIA_UNSUPPORTED`). Đánh đổi đã chọn: nhãn MP4 chung (`isom`, `mp42`, `iso2`) vẫn được nhận như audio vì nhiều máy ghi âm Android ghi m4a bằng nhãn đó; hệ quả là một video MP4 tới 20MB lọt vào như audio (chỉ tốn quota, phát ra tiếng, không có hình). Siết lại thì phải đọc cấu trúc hộp MP4, không đủ với vài byte đầu. `original_name` chỉ là nhãn hiển thị, không bao giờ vào key hay tên file.
- Trần từng loại là setting `media.max_image_bytes` (5MB), `media.max_audio_bytes` (20MB), không vượt `spring.servlet.multipart.max-file-size`; quota cả trung tâm là `storage.quota_bytes`.
- Thứ tự upload (`MediaService`, cố ý KHÔNG `@Transactional`): kiểm tra nhanh, ghi file vào storage NGOÀI transaction (stream, không giữ cả file trong RAM), rồi một transaction ngắn (`MediaStore.register`) giữ chỗ quota, thêm dòng, ghi nhật ký. `register` bị từ chối rõ ràng (`ApiException`: hết chỗ, trung tâm vừa bị khoá) thì file bị xoá lại. Lỗi lạ (đứt kết nối lúc commit) thì KHÔNG xoá file, vì không biết dòng đã commit chưa: file mồ côi chỉ là rác không tốn quota, còn dòng trỏ vào file không có là hỏng thật. Máy sập giữa hai bước cũng chỉ để file mồ côi; cần job dọn rác khi lên prod. Xoá thì ngược lại: xoá dòng và trả quota trong transaction, xoá file sau commit (lỗi chỉ ghi log).
- Quota giữ chỗ bằng MỘT câu `INSERT ... ON CONFLICT DO UPDATE ... WHERE used_bytes + size <= quota` trên `media_usage`, không `SUM` rồi mới ghi (race). Bất biến: `used_bytes` = tổng `size_bytes` của `media_assets` cùng trung tâm (`MediaIT.assertUsageMatchesRows`). Trung tâm không ACTIVE không upload và không xoá được (409 `CENTER_NOT_EDITABLE`).
- Bucket riêng tư: `FileStorage.putPrivate/deletePrivate/signedUrl`. `LocalFileStorage` ghi ở thư mục NGANG HÀNG `<local-dir>-private` (không nằm trong thư mục công khai, nếu không key công khai trùng đường dẫn sẽ đọc được), phát qua `LocalMediaController` ở `/api/public/media/<key>?exp=&sig=` với chữ ký HMAC ngẫu nhiên mỗi lần khởi động (URL dev chết khi khởi động lại). Phát có `Range` (iOS đòi), `nosniff`, `no-store`, `Content-Security-Policy: sandbox; default-src 'none'` (dữ liệu người dùng phát cùng origin). Sai chữ ký, hết hạn, thiếu file đều là 404 như nhau. **Bản GCS chưa làm**: phải cài `putPrivate` (stream thẳng lên bucket `moov-app-media`), `deletePrivate` và `signedUrl` (V4 ký thật, hạn 1 giờ, không gọi mạng) trước khi deploy, và URL ký phải trả cùng các header `Content-Type` đúng loại, `nosniff`, `Content-Security-Policy` như trên (response-header override hoặc metadata của object).
- URL ký đi theo danh sách (không lưu DB). Học sinh nhận URL qua dữ liệu bài học ở tuần 4; cache URL khoảng 50 phút (mục Hiệu năng). Khi `activities` có tham chiếu media, `DELETE` phải trả 409 `MEDIA_IN_USE` thay vì xoá.
- Web: `web/src/features/center-admin/ui/MediaScreen.tsx`. URL ký sống 1 giờ nên danh sách tự tải lại khi quay lại tab và mỗi 50 phút. Nút xoá có tên file trong tên truy cập, focus chuyển sang nút xác nhận và về tiêu đề sau khi xoá. Tải lần lượt từng file (không song song), báo sớm file quá lớn hoặc sai loại ở trình duyệt, server vẫn kiểm tra lại. Audio `controls preload="metadata"`, không autoplay.

**Gỡ nội dung (module `content`, B10; plan mục 4.8)**

- `POST /api/moov-admin/content/courses/{id}/remove` và `/media/{id}/remove`, bắt buộc `{reason}`; quyền MOOV_ADMIN do `SecurityConfig`. Cả hai ghi `audit_log` (`content.course_removal`, `content.media_removal`) với lý do.
- Khoá học bị gỡ là xoá MỀM (`courses.removed_at`, V21): giữ bản xuất bản, mã đã phát, enrollment, báo cáo cũ; đặt `is_library=false` và gỡ mọi `center_courses`. Mọi truy vấn phát nội dung phải lọc `removed_at IS NULL`: `CourseService.list`, `CourseTreeService.load/lockCourse`, `LibraryService` (LISTED, requireVisible, add, find), `CourseCatalog.findUsable`, `PublishedCourses.latest/outlines`. Thiếu một chỗ là khoá bị gỡ vẫn lộ.
- `CourseCatalog.isLive` chỉ xét `courses.removed_at` (không xét trung tâm đã gỡ khoá khỏi app). Mã đã phát dùng `isLive`: trung tâm tự gỡ khoá khỏi app thì mã đã bán vẫn kích hoạt/gửi được; Moov admin gỡ vì khiếu nại thì không. `findUsable` (có `center_courses.removed_at`) chỉ dùng khi TẠO lô mới.
- Học sinh đang thi dở vẫn nộp được (lần thi giữ `version_id`; `PublishedCourses.snapshot/scoreExam` cố ý không lọc lại). Mã AVAILABLE của khoá bị gỡ khi kích hoạt trả 409 `COURSE_NOT_AVAILABLE` và transaction rollback nên mã vẫn AVAILABLE (`ActivationService`); gửi email mã đó trả `CODE_NOT_SENDABLE` (`CodeDeliveryService`).
- Media bị gỡ là xoá THẬT (`MediaStore.removeForModeration`): xoá `activity_media` và `course_version_media` trước, xoá `media_assets`, trả `media_usage`, xoá file sau commit. Bài đã xuất bản còn id media nhưng `MediaUrls` không tìm thấy nên bỏ URL (mất ảnh/audio, không hỏng bài). Sửa bài đó sau này sẽ bị `checkMedia` đòi chọn media khác.
- `MediaStore.remove` (trung tâm tự xoá) chỉ tính media "đang dùng" ở khoá chưa bị gỡ; media chỉ còn trong khoá bị gỡ xoá được, và phải xoá `activity_media`/`course_version_media` còn sót trước khi xoá dòng (khoá ngoại `activity_media`).
- Gọi gỡ khoá lặp trả 204, không ghi nhật ký lần hai. Gỡ media lặp trả 404 `MEDIA_NOT_FOUND`.

**App học của học sinh (module `learning`, plan mục 4.9, tuần 4)**

- Xuất báo cáo Excel (`report`: `ExportService`, `ExportProcessor`, `ExportWriter`, `ExportScheduler`, `ExportPurger`; V17): request chỉ ghi dòng `export_jobs` PENDING (trả 202), worker dựng nền, KHÔNG BAO GIỜ trong request. Worker nhận việc bằng `FOR UPDATE SKIP LOCKED` (như `email_outbox`), dựng vào file tạm bằng quét keyset (`StudentEnrollments.scan`, theo (student_id, course_id), một mốc `asOf` cho cả hai lượt nên EXPIRED không đổi giữa chừng; `count` đúng một lần) trang 500 dòng, cả hai sheet ghi streaming; sau mỗi trang gia hạn khoá (`heartbeat`, `locked_until` kèm `AND attempts = :attempts`, 0 dòng thì `LostClaim` và bỏ job, không ghi gì), đẩy lên `FileStorage.putPrivate` NGOÀI transaction, rồi đổi DONE bằng câu UPDATE có `status = 'RUNNING'` (job đã bị nhận lại thì không ghi đè). Lịch chỉ một luồng nên một instance dựng một file cùng lúc. `ux_export_jobs_active` giữ mỗi trung tâm một job đang chờ hoặc chạy. Lỗi thử lại 3 lần (chờ 2, 4 phút); job RUNNING có khoá hết hạn mà `attempts` đã tới 3 (worker chết) thì `failPoisonJobs` đặt FAILED (`WorkerStopped`) chứ không nhận lại mãi; markDone/markFailed đều kèm `attempts` để worker cũ không ghi đè; dòng đề thi khoá theo (học sinh, khoá) nên học sinh nhiều khoá ra đúng tên khoá, tổng dòng đề thi cũng bị chặn bởi `max_export_rows`; yêu cầu bị 409 vì đang có job thì KHÔNG tốn hạn mức giờ (kiểm tra job đang chạy trước `limiter.check`); scheduler dùng pool 4 luồng (`spring.task.scheduling.pool.size`) để purge không chờ worker; quá `report.max_export_rows` thì FAILED ngay với `TOO_LARGE`; `last_error` chỉ lưu tên lớp lỗi (không thông báo, vì có thể chứa đường dẫn hay dữ liệu), chỉ cho người vận hành, API chỉ trả `errorCode`. File đã lên storage mà ghi nhận lỗi thì xoá luôn. URL tải ký 10 phút dựng lúc đọc, không lưu; purger (mỗi giờ) xoá file quá `expires_at` rồi đặt EXPIRED. Ô Excel luôn là chuỗi hoặc số, không công thức (tên khoá và nhãn lớp do giáo viên đặt có thể bắt đầu bằng '='). **Bản GCS của `FileStorage.signedUrl` phải phát file `.xlsx` với `Content-Type` của Excel và `Content-Disposition: attachment`** (như `LocalMediaController`); worker và test tắt bằng `moovapp.report.worker-enabled=false` rồi gọi `runOnce()` tay.
- Gamification (`Gamification`, `GamificationController`; V16): `AttemptStore.record` gọi `Gamification.onAttempt` trong CÙNG transaction, từ kết quả `first` mà câu upsert `activity_progress` vừa quyết định (nên XP chỉ cộng một lần dù nộp song song, nộp lại hay thi lại). Streak tính cho mọi lần nộp mới (không phải gửi lại), XP, số bài đã làm và huy hiệu theo bài chỉ ở lần làm đầu. Ngày của streak và tuần của bảng xếp hạng theo múi giờ trung tâm (`CenterLookup.learningSettings`), tuần bắt đầu thứ Hai. Huy hiệu viết trong enum `Gamification.Badge`; theo khoá chỉ mở mốc VỪA vượt (mỗi lần làm đầu một lần đọc tiến độ của khoá, tính trên bản xuất bản mới nhất). Bảng xếp hạng đọc `weekly_xp` JOIN `student_stats` (biệt danh nằm ở `student_stats`, không ở `student_center_profiles`, để không phải JOIN qua ranh giới module); chỉ học sinh có biệt danh mới vào, và chỉ lộ biệt danh, hạng, XP: không id, tên thật hay SĐT. Biệt danh là dữ liệu của trẻ em: kiểm tra ở `Gamification.normalizeNickname` (không '@', không dãy số giống SĐT), đặt tối đa 20 lần/giờ. `weekly_xp` giữ mọi tuần (chưa có job dọn). Mọi endpoint chỉ `CurrentStudent.requireId()`, không qua `StudentDevices.requireActive` (như trang chủ). Loại bài hay cách tính điểm mới thì xem nó có ảnh hưởng XP (`first_points`) không. Bảng xếp hạng (kể cả của cả trung tâm) chỉ cho học sinh có khoá ở trung tâm đó (404 `PROFILE_NOT_FOUND`). Ngày học gần nhất ở tương lai (múi giờ trung tâm đổi lùi) giữ nguyên streak. Biết trước, chưa tối ưu: nộp đề thi dài gọi `onAttempt` một lần cho mỗi bài đã trả lời (vài câu SELECT và upsert mỗi lần, trong lúc khoá dòng lần thi); gộp theo đề nếu đo thấy chậm.
- Làm bài thi (`ExamController`, `ExamService`, `ExamStore`; V15): `exams/{id}` + `courses/{c}/lessons/{l}/exam/start`. Xoá nháp một câu: `DELETE /exams/{id}/answers/{activityId}` (cùng điều kiện và hạn mức với lưu nháp; câu chưa có nháp cũng trả 204). Lưu nháp chỉ nhận câu trả lời đủ định dạng, nên em bỏ hết lựa chọn hay xoá trắng bài viết phải đi lệnh này, nếu không câu cũ vẫn được chấm. Web (`exam/ExamScreen`): mọi phần của đề mount cùng lúc, phần không chọn chỉ `hidden` (player giữ state nhập, tháo ra là mất câu vừa làm); nộp bài chờ lượt lưu đang bay và gửi nốt câu đang chờ, còn câu nào không gửi được thì KHÔNG nộp mà báo lỗi. Giờ luôn tính bằng đồng hồ DB (`clock_timestamp()`): `deadline_at` đặt lúc bắt đầu, lưu nháp là MỘT câu UPDATE có điều kiện (còn mở, chưa quá deadline cộng `exam.grace_seconds`). Lưu nháp không chấm và không trả gì (giữa lúc thi không đáp án nào được đi ra). `finalizeAttempt` khoá dòng rồi chấm cả đề theo `version_id` của lần thi (không phải bản mới nhất) và ghi từng bài vào `AttemptStore` với id lần nộp suy ra từ (lần thi, bài tập), trong cùng một transaction (không có lời gọi mạng trong đó). Hết giờ thì tự nộp phần đã lưu, nhưng KHÔNG có job nền: lần mở, lưu hay nộp tiếp theo thấy quá hạn và chấm nốt. Bài bỏ trống không lộ đáp án đúng. Đề thi không đi qua `/courses/.../lessons/...` và `.../attempts` (409 `EXAM_ONLY`, xem mục Studio). Thi lại được; chỉ lần thi đầu tính điểm (như mọi bài tập). Các lựa chọn đã cân nhắc sau review B4 và GIỮ nguyên: (1) CHỈ bài đã trả lời mới ghi `activity_attempts` và `activity_progress` (đã đổi sau review B5: ghi cả bài bỏ trống thì nó đốt "lần làm đầu" của bài đó, tính vào số bài đã làm và huy hiệu khoá, và nộp trắng thành một ngày học). Bài bỏ trống chỉ hiện trong kết quả (0 điểm, `answered: false`); bài học thi tính là xong khi mọi bài đã trả lời, bài chép và thẻ từ thì app lưu `{}` khi học sinh đã xem; (2) lưu nháp chỉ nhận câu trả lời đủ định dạng của loại bài (DIALOGUE phải chọn đủ mọi lượt, ORDER đủ mục), nên app chỉ lưu khi câu trả lời đã đủ; (3) `finalizeAttempt` là một transaction: nếu chấm ném lỗi (snapshot hỏng, không xảy ra với dữ liệu đã qua `ActivityCodec`) thì lần thi kẹt ở trạng thái đang làm và mọi lần mở lại lỗi 500 cho tới khi sửa dữ liệu. `autoSubmitted` chỉ true khi server nộp thay, hoặc lệnh nộp của học sinh đến sau cả dung sai (`finalizeAttempt(..., manual)`). Bản xuất bản trước V14 không có giờ làm bài: `PublishedCourses.load` lấy `exam.default_minutes` cho bài EXAM của chúng. Lưu nháp có hạn mức riêng `exam.saves_per_hour`, trần body 40.000 ký tự (tính trên JSON đã escape). Thêm loại bài mới thì nghĩ xem nó có đi trong đề thi không: `ActivityScorer.unanswered` quyết định điểm hiển thị của bài bỏ trống theo `ActivityType.scored()`. Huy hiệu `EXAM_PERFECT` và XP chỉ cho lần thi ĐẦU của bài thi (thi lại thì đã thấy đáp án).
- Trang chủ và menu chuyển trung tâm (`HomeController`, `HomeService`): `GET /api/student/home` (trung tâm từ host) và `GET /api/student/centers`. Chỉ `CurrentStudent.requireId()`, KHÔNG `StudentDevices.requireActive`: cổng đó giành chỗ "máy đang học" và đánh dấu máy đã học, mà mở trang chủ chưa phải là đang học (xem mục Web, "Trang chủ học sinh KHÔNG gọi `/api/student/courses`"). Trung tâm của menu lấy từ `enrollments` của chính học sinh (`StudentEnrollments.centers`), thông tin hiển thị từ `CenterLookup.brands`; host chỉ để đánh dấu `current`, không để lọc. `resume` chỉ chọn trong khoá còn hạn.
- Endpoint dưới `/api/student/courses`: `GET` (danh sách), `GET /{courseId}` (sườn kèm tiến độ), `GET /{courseId}/lessons/{lessonId}` (bài đã bỏ đáp án), `POST /{courseId}/activities/{activityId}/attempts` (nộp bài). Mỗi endpoint mở đầu bằng `StudentDevices.requireActive(request)` (lấy id học sinh và kiểm tra máy đang học), trung tâm lấy từ host.
- Học sinh chỉ đọc BẢN ĐÃ XUẤT BẢN MỚI NHẤT (`PublishedCourses`), không bao giờ thấy bản nháp. Chấm điểm cũng theo bản đó, nên giáo viên sửa nháp không làm đổi điểm của học sinh đang học. Bài giáo viên xoá và đã xuất bản lại thì biến mất (404 `ACTIVITY_NOT_FOUND`) và không còn được tính vào tiến độ, nhưng dòng tiến độ vẫn nằm trong DB.
- Quyền học: dòng `enrollments` của chính học sinh, ở chính trung tâm của host, còn hạn. Chưa kích hoạt (hoặc khoá của trung tâm khác) là 404 `COURSE_NOT_FOUND`; hết hạn là 403 `ENROLLMENT_EXPIRED` để app nhắc nhập mã gia hạn, tiến độ giữ nguyên.
- KHÔNG LỘ ĐÁP ÁN (quy tắc bất biến 6): `ActivityDelivery` dựng dữ liệu cho học sinh, mỗi loại một hàm viết rõ từng trường được gửi (thêm trường vào nội dung bài không tự lộ ra học sinh). Đáp án đúng và lời giải chỉ nằm trong `feedback` của kết quả SAU khi nộp. Id của MATCH và ORDER gửi cho học sinh là TOKEN MỜ (`ActivityTokens`: HMAC của khoá server, mục đích, bản xuất bản, bài tập, id mục), KHÔNG phải id giáo viên đặt: nếu vế trái và vế phải của một cặp cùng mang id của cặp thì học sinh nối theo id là đúng hết (lỗi đã gặp ở review). Vế trái và vế phải dùng hai "mục đích" khác nhau nên hai token của một cặp không liên quan nhau; token tính lại được ở server lúc chấm, không lưu gì. ORDER và vế phải của MATCH được xáo ĐỀU mỗi lần phát, kể cả có thể ra đúng thứ tự (1/n!): KHÔNG được loại trừ thứ tự đúng, vì với n = 2 thứ tự phát ra khi đó luôn là đảo của đáp án, và với n lớn hơn thứ tự không bao giờ xuất hiện qua nhiều lần tải lại chính là đáp án. `LearningIT` kiểm tra bằng chuỗi "secret" gài trong đáp án và lời giải, và bằng việc id gửi đi không bao giờ là id giáo viên đặt: thêm loại bài mới phải thêm đáp án gài vào test đó.
- `ActivityScorer` chấm phía server. MCQ chọn nhiều đáp án: đúng và đủ mới được điểm. FILL_BLANK so chữ sau khi chuẩn hoá (cắt khoảng trắng, chuẩn hoá Unicode, bỏ phân biệt hoa thường trừ khi bài đòi). NUMERIC so với sai số tuyệt đối cộng 1e-9 tương đối (0.1 + 0.2 so với 0.3 vẫn đúng). Câu trả lời sai định dạng (id lạ, thiếu chỗ trống, hoán vị không đủ) là 400 `ANSWER_INVALID` và KHÔNG ghi lần nộp nào. Điểm nhận được làm tròn theo tỉ lệ đã làm tròn 4 chữ số, để số trong DB và số trả về luôn khớp.
- Nộp bài: `clientAttemptId` (uuid do app sinh, UNIQUE) bắt buộc. Gửi lại cùng id trả đúng kết quả đã lưu (`replay: true`), không chấm lại, kể cả khi body khác và kể cả khi bài vừa bị xoá hoặc sửa lúc chờ: `LearningService.submit` tìm lần nộp có sẵn TRƯỚC khi chấm; id của học sinh khác hoặc bài tập khác là 409 `ATTEMPT_ID_REUSED`. Chấm điểm chạy ngoài transaction, rồi `AttemptStore.record` là một transaction ngắn. "Lần nộp đầu" (`counted`, duy nhất được tính điểm, tuần 6) do câu upsert `activity_progress` (`xmax = 0`) quyết định, nên nhiều lần nộp song song của một bài tập chỉ có đúng một lần được tính. Mọi lần nộp được giữ lại.
- Hạn mức nộp bài: setting `learning.attempts_per_hour` (600), tính cả lần gửi lại. Bài không chấm điểm (CONTENT, FLASHCARD) chỉ nhận `{}` làm câu trả lời; ký tự điều khiển (kể cả NUL, làm Postgres từ chối lưu JSON) trong câu trả lời FILL_BLANK là 400. Chuẩn hoá chữ khi so đáp án: NFC, mọi loại khoảng trắng Unicode (NBSP, U+3000...) và ký tự rộng bằng 0. NUMERIC chỉ bù vài ulp, không co giãn theo độ lớn.
- Tiến độ: một dòng `activity_progress` cho mỗi (học sinh, trung tâm, bài tập), tạo ở lần nộp đầu. Có dòng nghĩa là đã làm ít nhất một lần, đúng hay sai. Tiến độ bài học và khoá tính từ bảng này, chỉ đếm bài tập có trong bản xuất bản mới nhất.
- Snapshot cache trong RAM theo id bản (`PublishedCourses`, LRU 32 bản vì mỗi bản parse xong có thể nặng vài MB, kèm khoá theo id bản để nhiều request cùng trượt cache chỉ có một request đi parse); mỗi request tốn một câu SELECT nhỏ để biết bản mới nhất. URL ký của media dựng lại mỗi lần phát bài, không cache. `PublishedCourses` và các hàm đọc của `LearningService` cố ý KHÔNG `@Transactional` vì `signedUrl` của bản GCS có thể là lời gọi mạng.

**Đăng nhập học sinh (module `student`, plan mục 4.5, 4.6)**

- Chain bảo mật riêng cho `/api/student/**` (`StudentSecurityConfig`, `@Order(1)`), đứng trước chain nhân sự. Token học sinh (`typ=student`, cookie `moov_st`, refresh `moov_sr` ở path `/api/student/auth`) và token nhân sự (`typ=staff`, `moov_at`) không dùng được ở khu của nhau: mỗi chain có decoder chỉ nhận đúng loại. Hai chain dùng chung khoá `MOOV_JWT_SECRET`. Một người vừa là giáo viên vừa là phụ huynh có cả hai bộ cookie. Không khai báo thêm bean `JwtEncoder`/`JwtDecoder`: sẽ đụng bean của nhân sự.
- Endpoint công khai chỉ gồm `/api/student/auth/otp`, `/otp/verify`, `/refresh`, `/logout` (`StudentSecurityConfig.publicPaths()`). Mọi đường dẫn khác dưới `/api/student` cần đăng nhập. Học sinh luôn lấy từ token (`CurrentStudent.requireId()`), trung tâm luôn từ host (`CurrentTenant`): không có id nào trong body hay đường dẫn.
- SĐT và email: chuẩn hoá (`Identifier`: SĐT về E.164, số `0...` là Việt Nam; email chữ thường), lưu mã hoá AES-GCM (`PiiCipher`, AAD là tên cột) kèm blind index HMAC. Không bao giờ trả SĐT hay email bản rõ ra API: chỉ dạng che (`+84•••••678`). `MOOV_PII_KEY` bắt buộc, thiếu thì api không khởi động; mất khoá là mất dữ liệu. Email học sinh trong `email_outbox` bị xoá sau 1 giờ (`EmailOutboxPurger`).
- OTP: 6 số, lưu `HMAC(id lượt || mã)`, hết hạn 5 phút, sai tối đa 5 lần (đếm bằng một câu UPDATE có điều kiện), gửi lại sau 60 giây, 5 OTP/ngày/SĐT hoặc email, 30/ngày/IP. Ai gõ số nào cũng được gửi OTP (tài khoản tạo khi OTP đúng), nên không lộ "số này đã có tài khoản". SĐT gửi qua `OtpSender` NGOÀI transaction; email đi qua `email_outbox` (mẫu `student-otp`). `moovapp.otp.sender=log` (dev) in OTP ra log, `recording` là bản của test. **Bản gửi thật qua Zalo ZNS và SMS chưa làm**: để trống thì api không khởi động (không bean `OtpSender`), như `moovapp.storage.type`. Phải làm xong trước khi deploy; email OTP chạy được không cần nó.
- Phiên: access 15 phút, refresh 90 ngày (`moovapp.student-auth.refresh-ttl`; OTP qua Zalo tốn tiền), xoay vòng và thu hồi family như nhân sự (`StudentSessions`).
- Thiết bị: `device_uid` do api sinh trong cookie HttpOnly `moov_dv` (hạn 1 năm). Tối đa `device.max_active` máy; máy thứ ba vẫn đăng nhập được (`deviceRegistered=false`) để vào chọn xoá một máy. Tự xoá tối đa `device.self_remove_per_year` lần/12 tháng, chỉ tính máy từng học (`first_learned_at`). Khoá dòng `students` khi đăng ký hoặc xoá máy để chạy song song không lọt giới hạn.
- Trung tâm reset thiết bị (B10): `POST /api/admin/students/{studentId}/devices/reset` (`StudentAdminController`, TEACHER). Kiểm tra `student_center_profiles` của host trước, rồi xoá mềm mọi máy đang hoạt động với `removed_by='CENTER'` (không tính lượt tự xoá), xoá `students.active_device_id`, ghi `device.center_reset`. Thiết bị gắn với tài khoản nên reset ở trung tâm A cũng trả chỗ khi học ở B; quyền chỉ xét hồ sơ ở A. Học sinh chưa từng vào trung tâm trả 404 `STUDENT_NOT_FOUND`.
- Mọi API học bài (tuần 4 trở đi) gọi `StudentDevices.requireActive(request)` ở đầu: máy chưa đăng ký trả 409 `DEVICE_NOT_REGISTERED`, máy khác đang học trả 409 `OTHER_DEVICE_ACTIVE` (app hỏi "Học trên máy này?" rồi gọi `POST /api/student/devices/current/claim`). Cổng này cũng là chỗ đánh dấu máy "đã học".

**Kích hoạt mã (module `code`, plan mục 4.7)**

- `POST /api/student/activate` (`{code, acceptTerms}`): mã nhận cả dạng có gạch, chữ thường, khoảng trắng. Một câu `UPDATE ... WHERE status = 'AVAILABLE'` chiếm mã; mã chưa chiếm được thì tra lý do: không có hoặc của trung tâm khác (cùng một lỗi 404 `CODE_INVALID`, không cho dò mã nào thuộc trung tâm nào), 409 `CODE_ALREADY_USED`, `CODE_CANCELLED`, `CODE_EXPIRED`.
- Tick đồng ý Điều khoản (`StudentProfiles`) bắt buộc ở lần đầu vào một trung tâm và khi phiên bản (`moovapp.student-auth.terms-version`) đổi: 400 `TERMS_REQUIRED`, mã chưa bị chiếm. `GET /api/student/activation` cho form biết có hiện ô tick không.
- Gia hạn: một dòng `enrollments` cho mỗi (học sinh, trung tâm, khoá). Lô "tính từ lúc kích hoạt": `access_end = max(now, access_end hiện tại) + số tháng`. Lô "tính từ ngày cấp": `access_end` là hạn cố định của lô (không bao giờ lùi). Gia hạn không tạo dòng mới nên tiến độ giữ nguyên.
- Sai tối đa 5 lần/15 phút theo học sinh và theo IP, chỉ tính lỗi đoán mã (`CODE_INVALID`, `ALREADY_USED`, `CANCELLED`, `EXPIRED`), không tính `TERMS_REQUIRED` hay `CENTER_NOT_ACTIVE`: 429 `ACTIVATION_LOCKED`. Theo học sinh: giữ chỗ nguyên tử TRƯỚC khi thử (`RateLimiter.tryAcquire`), trả chỗ (`release`) khi kích hoạt đúng hoặc lỗi không phải đoán mã; nên 200 request song song chỉ được 5 lượt thử. Theo IP: `isExceeded` trước, `tryAcquire` sau khi sai, không giữ chỗ trước (giữ chỗ sẽ khoá cả lớp kích hoạt đúng cùng lúc qua một router). Hệ quả đã biết: 5 lần gõ sai của một học sinh khoá cả IP đó 15 phút; nới ngưỡng IP là quyết định của sếp (plan mục 4.7).
- Trung tâm SUSPENDED hoặc CLOSED không kích hoạt thêm mã: 409 `CENTER_NOT_ACTIVE` (plan mục 2, điểm 13 chờ sếp xác nhận).
- Hai request song song cùng một mã (hoặc huỷ cùng lúc kích hoạt) thì chỉ một bên thắng; bên thua rollback hết, kể cả việc tick đồng ý. `ActivationIT` kiểm tra bằng nhiều thread thật.

**Settings và nhật ký (module `platform`)**

- Đọc setting bằng `PlatformSettings.get/getInt`, không đọc bảng trực tiếp, không hardcode (quy tắc 8). Chưa cache; gọi trên đường nóng thì thêm cache có thời hạn ngắn ngay trong `PlatformSettings`.
- Setting chỉ sửa được khi có quy tắc ở `SettingValidator` (khoảng giá trị, đúng tên trường). Thêm setting mới (seed bằng migration) thì thêm quy tắc, nếu không Moov admin chưa sửa được.
- Thao tác đáng ghi (credit tay, đổi trạng thái trung tâm, sửa setting, huỷ mã, reset thiết bị, gỡ nội dung) gọi `AuditLog.record(...)` trong CÙNG transaction với thao tác. `action` dạng `nhóm.hành_động`. Không đưa mật khẩu, token, OTP vào `payload`.

**Moov admin đầu tiên (module `center`, `MoovBootstrap`)**

- Lúc api khởi động: chưa có trung tâm loại MOOV thì tạo (slug `moov`); chưa có Moov admin mà có `MOOV_BOOTSTRAP_ADMIN_EMAIL` thì tạo tài khoản đó, kèm email link đặt mật khẩu. Chạy lại bao nhiêu lần cũng không tạo thêm.
- Dưới `pg_try_advisory_xact_lock`: nhiều instance khởi động cùng lúc thì chỉ một instance làm.
- Moov admin đầu tiên là OWNER của trung tâm MOOV, để soạn được kho giáo trình trong Studio. `platform_role = MOOV_ADMIN` là quyền vào `/moov-admin`; quyền này đọc từ DB mỗi request, không nằm trong JWT.
- Email đã thuộc tài khoản có sẵn thì KHÔNG nâng quyền, chỉ ghi log lỗi. Admin mất link thì dùng "Quên mật khẩu".
- Đặt chung trong `center` (không phải `platform`) vì `staff` đã dùng `platform.RateLimiter`: `platform` gọi lại `staff` sẽ tạo vòng phụ thuộc, `ModularityTests` đỏ.
- Dev: `application-dev.yml` mặc định `admin@moov.localhost`, link đặt mật khẩu in ra log.

**Giới hạn tần suất (module `platform`)**

- Endpoint công khai tạo dữ liệu hoặc gửi email phải có `RateLimiter.check(...)` ở controller, tính cả lượt bị từ chối.
- Khoá có email hoặc IP phải đi qua `RateLimiter.key(prefix, value)` (lưu hash, không lưu bản gốc).
- IP người dùng lấy bằng `ClientIp.of(request)`. Header `X-Client-IP` do Caddy ghi đè, tin được vì api không mở cổng ra ngoài. Không bao giờ publish cổng 8080 của api.
- Bộ đếm nằm trong DB (không phải RAM) để chạy 2 instance api vẫn đếm chung. Job `RateLimitPurger` dọn dòng cũ hơn 1 ngày.

**Email (module `notification`)**

- Muốn gửi email: gọi `EmailOutbox.enqueue(...)` trong transaction sinh ra email. Gọi ngoài transaction sẽ ném exception. Không gọi SMTP trực tiếp.
- Worker gửi ngoài transaction, nhận việc bằng `FOR UPDATE SKIP LOCKED`, lỗi thì thử lại sau 2, 4, 8... phút, tối đa 6 lần.
- Chọn bản gửi bằng `moovapp.email.sender`: `smtp` (mặc định, prod), `log` (dev, in email kèm link và token ra log), `none` (test, dùng `RecordingEmailSender`).
- Bản SMTP dùng SMTP có sẵn của MoovPark, cấu hình bằng `SPRING_MAIL_*` và `APP_MAIL_FROM` (cùng tên biến với moovpark-backend). Thiếu `SPRING_MAIL_HOST` thì api không khởi động.
- Thêm mẫu email mới: thêm một nhánh vào `EmailTemplates` cho cả `vi` và `en`. Mọi giá trị chèn vào HTML phải qua `e(params, key)` (escape).
- Link trong email dựng bằng `AppUrls` (`moovapp.url.scheme`, `port`), không tự ghép chuỗi.
- Health check không gồm SMTP (`management.health.mail.enabled=false`): SMTP chết không làm api hỏng, email nằm trong hàng đợi và được thử lại.

**OpenAPI**

- springdoc sinh `/v3/api-docs`, chỉ bật ở profile `dev` (`application-dev.yml`). Đường dẫn này nằm ngoài `/api`, nên Caddy không mở ra ngoài.
- Đổi DTO thì chạy `npm run gen:api` trong `web/` và commit `web/src/shared/api/schema.d.ts` cùng commit đó.

**Code sạch**

- Inject qua constructor, field `final`. Code chính không dùng `@Autowired` trên field.
- DTO request là record có Bean Validation. Controller gắn `@Valid`.
- Controller chỉ nhận request, gọi service, trả DTO. Luật nghiệp vụ nằm ở service hoặc entity.
- Lỗi nghiệp vụ ném `ApiException(status, code, message)`. `GlobalExceptionHandler` đổi ra `ProblemDetail` có trường `code` cố định, ví dụ 409 `OTHER_DEVICE_ACTIVE`. Lỗi của Spring MVC có `code` dạng `HTTP_<status>`, lỗi lạ trả 500 `INTERNAL_ERROR`. Web dịch theo `code`, không so chuỗi message.
- Request POST, PUT, PATCH, DELETE phải có `Origin` là trang Moov (`APP_DOMAIN`) hoặc chính host đang nhận request (`OriginCheckFilter`, plan mục 4.5). Không tin mọi `*.APP_DOMAIN`: ai cũng đăng ký được subdomain, nên script ở trung tâm A không được ghi sang trung tâm B. `/api/moov-admin/**` chỉ phục vụ ở trang Moov, subdomain trung tâm trả 404 cả GET (`PlatformOnlyFilter`). Cookie đăng nhập vẫn dùng chung cả tên miền: XSS trên một subdomain trung tâm vẫn đọc được `/api/student/**` và `/api/auth/me` bằng request cùng origin. Vì vậy không bao giờ render HTML do người dùng nhập, và phải có CSP trước khi cho trung tâm đưa nội dung tự do (Studio). Webhook không phải trình duyệt (VNPAY IPN) phải thêm đường dẫn vào `EXEMPT_PREFIXES` trong filter đó, kèm kiểm tra chữ ký riêng.
- Không bắt exception rồi bỏ qua.
- Thời gian lưu `Instant` (UTC). Chỉ đổi sang múi giờ trung tâm khi hiển thị hoặc tính streak.
- Log bằng SLF4J. Không dùng `System.out`.
- Không tạo abstraction chưa có chỗ dùng (interface chỉ có một implementation, base service generic). Ngoại lệ: cổng ra dịch vụ ngoài.

**Transaction**

- `@Transactional` đặt ở method public của service. Method chỉ đọc dùng `readOnly = true`.
- Gọi method `@Transactional` từ chính class đó thì không có transaction, vì Spring dùng proxy. Tách sang bean khác.
- Không gọi HTTP ra ngoài (ZNS, SMTP, VNPAY, GCS) bên trong transaction DB: kết nối và khoá dòng `centers` bị giữ suốt lúc chờ. Ghi vào outbox trong transaction, gửi sau khi commit.

**Truy vấn và N+1**

- `@ManyToOne` và `@OneToOne` luôn ghi `fetch = FetchType.LAZY`. Mặc định của JPA là EAGER.
- Không duyệt collection lazy trong vòng lặp. Màn hình danh sách dùng query DTO projection. Cần entity thì dùng `JOIN FETCH` hoặc `@EntityGraph`.
- Mỗi endpoint danh sách có test đếm số query. Số query không được tăng theo số dòng. Câu qua `JdbcClient` không hiện ở Hibernate `Statistics`: đếm bằng `testsupport/QueryCounter` (bọc `DataSource` của mọi context test, đếm statement theo thread; `QueryCounter.count(() -> mvc.perform(...))`), đếm một lần với ít dòng (đủ mọi loại dòng để mọi câu ghép đều chạy), thêm dòng, đếm lại và so bằng nhau. Mẫu: `WalletIT`, `TopupSettlementIT`, `ContentModerationIT`, `CreditAdminIT`, `MoovOverviewIT`.
- Mọi danh sách dùng `Pageable` và có page size tối đa. Không gọi `findAll()` không điều kiện.
- Cập nhật nhiều dòng bằng một câu UPDATE, không load từng entity rồi save.
- Bảng insert hàng loạt (lô 1.000 mã) dùng id uuid sinh ở app (`GenerationType.UUID`). Hibernate chỉ batch insert được khi id sinh ở app.
- Query dữ liệu trung tâm có index bắt đầu bằng `center_id`.

**Test**

- `@SpringBootTest` tự dùng Postgres nhúng (`testsupport/EmbeddedPostgresAutoConfiguration`). Mỗi Spring context có một database riêng, Flyway dựng schema bằng migration thật.
- Không tạo `src/test/resources/application.yml`: file đó che mất `application.yml` chính. Cấu hình riêng cho test đặt trong `src/test/resources/application.properties` (bổ sung, không thay thế) hoặc `@SpringBootTest(properties = ...)`.
- Test nào gọi endpoint giả (`/api/test/**`) đặt controller thành class riêng trong `src/test`: Spring Boot không quét class lồng trong class test. Chain bảo mật cho `/api/test/**` ở `testsupport/TestSecurityConfig`.
- Test tạo dữ liệu nhân sự, trung tâm, sổ credit hay nhật ký phải dọn bằng `TestDb.resetStaffAndCenters(jdbc)` ở `@BeforeEach` và `@AfterEach`: cả context dùng chung một DB, dòng sót lại làm test khác vướng khoá ngoại. Bảng mới có khoá ngoại tới `centers` hay `staff_users` thì thêm câu DELETE của nó vào `testsupport/TestDb` (trước `staff_users`). Đăng nhập trong test bằng `StaffFixtures` (qua `/api/auth/login` thật).
- Email trong test do `testsupport/RecordingEmailSender` ghi lại. Worker email tắt trong test, gọi `processor.runOnce()` bằng tay.
- Test tranh chấp (kích hoạt song song) phải chạy bằng nhiều thread thật.
- Các case test bắt buộc nằm ở plan mục 7.1. Làm tới phần nào thì viết test của phần đó.

## Web

**Next.js**

- Next.js 16 đổi tên middleware thành `src/proxy.ts`. Không tạo `middleware.ts`.
- Container web phải chạy với `HOSTNAME=0.0.0.0`. Với `127.0.0.1`, rewrite của `proxy.ts` tự gọi lại chính nó và mọi trang ra 404 (xem `web/Dockerfile`).
- `params` của page là Promise, phải `await params`.
- Import dùng alias `@/` (trỏ vào `web/src/`).
- Bố cục: `web/src/features/<domain>/ui` cho từng mảng nghiệp vụ. `web/src/shared/` cho http client, query client, type API, component UI dùng chung. Mỗi loại activity nằm trong `web/src/features/activities/<type>/` (editor, player).
- Trang học sinh nằm trong route group `web/src/app/t/[slug]/(student)/`, trang quản trị ở `web/src/app/t/[slug]/admin/`. Mỗi bên có layout riêng, để vỏ PWA của học sinh không bọc trang quản trị. Trong `(student)`: `(hub)` là các màn chính có thanh điều hướng (`/`, `/me`, `/map`, `/leaderboard`, `/profile`; khung `features/student/ui/hub/StudentChrome.tsx`; query xếp hạng, biệt danh và danh sách huy hiệu ở `hub/gamification.ts`: thêm huy hiệu ở api thì thêm vào `BADGES` và i18n `student.badges`), `(focus)` là các màn tràn màn hình có thanh riêng: bản đồ khoá `/courses/<id>` (`features/student/ui/map/`), làm bài `/courses/<id>/lessons/<id>` (`LessonScreen`, `lesson/LessonComplete`), phòng thi `/courses/<id>/exams/<id>` (`exam/ExamScreen`: sảnh, làm đề, kết quả trên cùng đường dẫn; mỗi câu qua `features/activities/ActivityPlayer`, chỉ player, không phản hồi; Kho Moov dùng nó để xem trước bài) và kích hoạt `/activate` (`ActivateScreen`). Màn cửa vào (đăng nhập, kích hoạt) dùng `auth/NightShell` (nền navy, thẻ trắng, phủ cả thanh điều hướng). Ô mã chia ô dùng `auth/SegmentedCode` (một `<input>` thật trong suốt dưới các ô hiển thị: giữ dán, tự điền OTP, `fill` của e2e). Mỗi nhóm có `loading.tsx`, `error.tsx` dùng `RouteLoading`, `RouteError` (safe-area, lối về trang chủ). "Bản đồ" ở thanh điều hướng trỏ `/map` (`MapRedirect` đọc `/api/student/home` rồi chuyển tới khoá đang học), không gọi api đó ở mọi màn.
- Trang Moov: các form đăng ký, đăng nhập, đặt mật khẩu, nhận lời mời, chọn trung tâm nằm trong `web/src/app/platform/(site)/(auth)/` (font Lexend/Inter của trang công khai, chỉ thanh logo, không header/footer đầy đủ).
- `next dev` chặn file `/_next/*` khi trang mở từ host khác localhost; `allowedDevOrigins` trong `next.config.mjs` mở cho `*.<APP_DOMAIN>`. Thiếu nó thì trang trung tâm ở dev không hydrate (kẹt ở "Đang tải…").

**Server và client component**

- Mặc định là Server Component. `'use client'` chỉ đặt ở component lá cần state, effect hoặc API của trình duyệt. Không đặt ở `page.tsx` hay `layout.tsx`.
- Chỉ truyền sang client component các trường nó dùng, không truyền cả object lấy từ API.
- Server Action và route handler tự kiểm tra quyền như một endpoint API.

**Dữ liệu**

- Trình duyệt gọi API cùng origin qua `/api/...` bằng `api` trong `web/src/shared/api/http.ts`. Không cần CORS, không hardcode domain của API. Lỗi là `ApiError` có `code`; 401 `UNAUTHENTICATED` thì client tự gọi `/api/auth/refresh` một lần (chung cho mọi request đang chờ) rồi gửi lại.
- Server của web chỉ gọi endpoint công khai `/api/public/...` qua `API_INTERNAL_URL`, gửi kèm `X-Forwarded-Host` (plan mục 4.4), bằng helper trong `web/src/shared/api/server.ts` (`getPublicCenter` có `React.cache`). Dữ liệu cần đăng nhập chỉ lấy ở trình duyệt.
- Link sang host khác (trang Moov và trang trung tâm) dựng bằng `web/src/shared/urls.ts`. `useOrigin()` dùng `useSyncExternalStore` nên không đọc `window` lúc render. Link `next` sau đăng nhập phải qua `safeNext` (chỉ trang Moov và subdomain của nó).
- Khu quản trị trung tâm: layout `t/[slug]/admin` KHÔNG `notFound()` khi `/api/public/centers/current` 404 (endpoint đó cố ý 404 với trung tâm MOOV, mà MOOV cần khu quản trị để soạn kho); `AdminGate` gọi `/api/admin/me` (trả `centerKind`, 404 `CENTER_NOT_FOUND` thì báo không có trung tâm). Chưa đăng nhập thì về trang đăng nhập kèm `next`; `NOT_A_MEMBER` thì báo rõ. Vai trò đọc bằng `useAdminSession()`. Màn hình chỉ cho OWNER bọc trong `RequireOwner`; api vẫn kiểm tra lại.
- Làm bài (`web/src/features/activities/`): `types.ts` parse `content` và `feedback` (api khai `JsonNode`) bằng type guard, không ép kiểu; `ActivityRunner` nộp với `clientAttemptId` sinh ở lần bấm đầu và giữ nguyên khi lỗi mạng; mỗi loại bài một `Player`. Kéo thả luôn có cách chạm thay thế (MATCH chạm hai bên, ORDER nút lên/xuống). Chữ của bài qua `RichText` (Markdown, KaTeX `trust: false`; HTML thô và ảnh trong chữ bị bỏ) chỉ khi có ký hiệu định dạng, còn lại là văn bản thuần; `GraphPlot` vẽ đồ thị; cả hai nạp bằng `next/dynamic`. katex phải ≥ 0.18.2 (`overrides` ở `web/package.json`). Trang chủ học sinh KHÔNG gọi `/api/student/courses`: mọi API học bài qua `StudentDevices.requireActive`, hàm đó giành chỗ "máy đang học" và đánh dấu máy đã học (tính vào hạn mức tự xoá máy); tiến độ chỉ hiện ở trang khoá học. Đổi câu trả lời thì bỏ `clientAttemptId` cũ (giữ id chỉ để gửi lại CÙNG nội dung). `api.post(path, body)` nhận thẳng body, không bọc `{ json }`.
- Soạn bài tập (`web/src/features/activities/editor/` và `<loại>/Editor.tsx`): `model.ts` giữ state có đáp án (mỗi mục có `_k` làm khoá React, `serialize` bỏ đi vì api từ chối trường lạ; số giữ dạng chuỗi lúc gõ). Danh sách bài tập trong Studio là `ActivityList`. Ảnh và audio chọn từ thư viện bằng `MediaPicker` (chỉ lưu id). Chuỗi i18n chứa `{{n}}` phải viết `'{{'n'}}'` (ICU). Loại thêm được theo bài học là `typesFor(exam)` (WRITING chỉ trong đề thi). Hội thoại (`dialogue/Editor.tsx`) kiểm tra trước ở trình duyệt bằng `dialogueProblem` và báo theo SỐ THỨ TỰ lượt: lỗi của api nói theo id lượt, là chuỗi ngẫu nhiên giáo viên không thấy; đổi luật ở `ActivityCodec.checkDialogue` thì sửa cả hàm này. Màn soạn bài đọc cây nháp (`studio/courseTree.ts`: `useCourseTree`, cùng query key với Studio) để biết bài học là đề thi: đề thi có ô Phần (gợi ý tên phần đã có) và lưu xong quay về màn soạn đề, đúng phần vừa lưu (`?section=`).
- Soạn đề thi (A6, Figma V6-06): `/admin/courses/<khoá>/exams/<bài học>` (`studio/ExamComposerScreen.tsx`). Studio chỉ tóm tắt đề (giờ, số câu, số phần) và dẫn sang đây. Phần KHÔNG phải dữ liệu riêng ở api, chỉ là ô `section` của từng bài tập: màn gom bằng `examSections` (`courseTree.ts`), đúng cách `ExamService` gom cho học sinh (theo tên, thứ tự lần xuất hiện đầu). Phần mới chưa có câu chỉ sống trên màn hình. Đổi chỗ câu hay phần gửi thứ tự CẢ bài học, các phần nối nhau theo thứ tự đang hiện (câu cùng phần nằm rải rác được gom lại). Đổi tên phần là sửa ô Phần ở từng câu (api chưa có lệnh đổi tên hàng loạt). Phần không tên hiện "Phần N" như phòng thi (`sectionDefault`). `?section=` luôn có mặt khi quay về từ màn soạn câu (rỗng là phần không tên; vắng là mở phần đầu). Tài liệu (CONTENT, FLASHCARD) không tính là câu: `isMaterial` ở `features/activities/types.ts`, dùng chung với phòng thi. Lưu giờ làm bài đọc lại cây ngay trước khi PATCH (api đòi cả tên bài học), để không ghi đè tên người khác vừa đổi.
- Khu học sinh (`web/src/features/student/ui`): `useStudentMe()` (chưa đăng nhập là `null`, không phải lỗi), `StudentLogin` (SĐT hoặc email + OTP), `ActivateScreen` (đích của link QR `/activate?code=...`, mã điền sẵn), `StudentHome`, `DevicesPanel`. Màn chính ở `hub/` (Figma V1-01, V3-07, V3-17): query `useStudentHome`, `useStudentProgress`, `useStudentCenters`, `useStudentEnrollments` ở `hub/queries.ts` (cả bốn không qua cổng máy đang học). Trang chủ cần cả `/api/student/enrollments` vì `/api/student/home` bỏ qua khoá chưa xuất bản (thẻ "Sắp mở"). Nộp bài thì làm mới `['student','home']` và `['student','progress']` (`ActivityRunner`). Thế giới của khoá: `worldOfCourse` (`shared/worlds.ts`): `courses.world` từ bản xuất bản, chưa chọn thì băm id khoá. Số "còn N ngày" lấy giờ bằng `useNow()` (null lúc render ở server). Lưới một cột chứa dải cuộn ngang phải có `grid-cols-1` (cột `auto` co theo dải cuộn và làm trang tràn ngang). Link sang trung tâm khác và tên hiển thị: `hub/centerLinks.ts`. Đăng xuất ở bất kỳ màn nào phải `removeQueries({ queryKey: ['student'] })` (key không chứa id học sinh). Bóng đổ của app học sinh dùng token `--site-edge-ink`, `--site-drop`, không mã màu. `.kid-scope` (ở layout học sinh, `globals.css`) đổi token chung (`surface`, `control`, `accent`, `positive`, `negative`, bo góc, `--content-text` 20px) sang bộ v3: component dùng chung với quản trị (player, `Button`, `Notice`) tự đổi màu trong app học sinh, đừng thêm biến thể màu vào chúng. Màn làm bài: `ActivityRunner` có thanh nút ghim đáy và dải phản hồi (`FeedbackBar`), báo mỗi lần nộp lên `LessonScreen` qua `onResult` (bỏ qua `replay`) để màn hoàn thành tính XP, độ chính xác của buổi. Thanh tiến độ luôn dùng `ProgressBar` (`shared/ui/ProgressBar.tsx`, dùng cả ở quản trị; đổi cỡ, màu bằng `trackClass`, `fillClass`). `shared/api/http.ts` chọn endpoint refresh theo đường dẫn: `/api/student/*` dùng `/api/student/auth/refresh`, còn lại dùng của nhân sự. Tải file (Excel, PDF) qua `apiDownload` và `DownloadButton`, không dùng `<a href>`: lỗi phải hiện thành câu báo lỗi chứ không phải trang JSON.
- Học sinh và báo cáo (`web/src/features/center-admin/ui/students/`): danh sách đọc `/api/admin/reports/students` (dòng là lượt học), chi tiết `/api/admin/reports/students/<id>/courses/<khoá>`, bài viết của lần thi chỉ tải khi mở. Xuất Excel: `useExportJob` hỏi lại mỗi 2 giây khi PENDING/RUNNING; `downloadUrl` là URL ký của bucket (không phải `/api`) nên tải bằng link. Bộ lọc danh sách nằm trên URL (`?course=&status=&page=`), dòng gửi bộ lọc sang chi tiết bằng `?back=`. Avatar học sinh: `StudentAvatarMark` (chưa có biệt danh thì hình người, không lấy ký tự của liên hệ đã che). Đề thi ở chi tiết là lần thi ĐẦU đã nộp (lần tính điểm).
- Hai query khác hình dạng dữ liệu (phân trang vô hạn và danh sách thường) không dùng chung một query key: cache sẽ hỏng (đã gặp ở danh sách khoá học và form tạo lô).
- Khu Moov admin (`app.moovpark.com/moov-admin`, `web/src/app/platform/moov-admin/`): `MoovAdminGate` đọc `/api/auth/me` và chỉ chọn màn hình theo `platformRole`; quyền thật ở `SecurityConfig` của api. Mục: Tổng quan `/moov-admin` (`OverviewScreen`, V6-08), Trung tâm `/moov-admin/centers` và chi tiết (`CenterDetailScreen` ghép các khối ở `ui/center/`, V6-10), Đơn nạp `/moov-admin/topups` (`TopupsScreen`, bộ lọc trên URL `?status=&center=`), Cài đặt, Nhật ký. Bộ lọc trên URL đi qua `shared/useReplaceQuery.ts` (không dùng `URLSearchParams.size`: Safari < 17 chưa có), mã đơn ngắn qua `shared/topupRef.ts`, tên miền trung tâm qua `centerHost` (`shared/urls.ts`). Mọi query key bắt đầu bằng `'moov-admin'`: thao tác ghi làm mới cả khu bằng một lần invalidate. Thao tác phá huỷ (gỡ khoá, gỡ media) mở bước xác nhận có hậu quả và lý do bắt buộc. Form cộng trừ credit tay nói rõ trung tâm THẤY lý do (người thao tác ghi "Moov").
- Cả hai khu dùng chung khung `AppShell` (`web/src/shared/ui/AppShell.tsx`, Figma v3 V5-01: sidebar navy 248px có dấu Moov App và tên khu, mục đang chọn nền `site-night-raised` và vạch cam; thanh trên trắng 64px mang tên màn (lấy từ mục đang chọn) và `topRight`; dưới 1024px thanh trên 56px với nút menu mở sidebar toàn màn hình, `topRight` nằm đầu menu), `AccountRow` (chữ đầu, tên, vai trò, đăng xuất) và `signOutTo` (`web/src/features/auth/ui/`). Quản trị trung tâm: `topRight` là chip credit (chỉ OWNER, cùng query key với form tạo lô `['admin','code-batches','options']`), trung tâm đang mở (sang `/centers` của trang Moov) và vai trò. Layout của hai khu gắn `admin-scope` (globals.css: token theo kit.css khối `.ad-*`, màu Moov; layout quản trị không đặt `--brand`, chỉ khung xem trước ở màn Thương hiệu tự đặt) và `ADMIN_FONTS` (`shared/fontInter.ts`, chỉ Inter: không kéo Lexend) + `font-body`. Chữ đầu của avatar không ảnh: `shared/initials.ts`.
- Màn cộng trừ credit (`moov-admin/ui/center/CreditPanel.tsx`) sinh `requestId` (`crypto.randomUUID()`) lúc bấm gửi, gắn với nội dung (số, lý do): gửi lại đúng nội dung (bấm đúp, mạng lỗi) giữ nguyên id nên không ghi sổ hai lần; sửa nội dung thì id mới (api trả 409 nếu cùng id khác nội dung).
- Gửi mã cho phụ huynh (`web/src/features/center-admin/ui/codes/`, A3): `/admin/codes/<lô>/send` gán mã từ `send-plan` đọc lại NGAY lúc bấm gửi, và giữ nguyên các cặp mã–email khi gửi lỗi (khoá ô danh sách; "Gửi lại" gửi đúng các cặp đó, api trả `ALREADY_SENT` cho mã đã đi). Danh sách dán vào phân tích ở `recipients.ts` (cùng luật email với `CodeDeliveryService.normalize`). Chi tiết lô gửi từng mã ngay trong bảng và chỉ sửa đúng dòng đó trong cache.
- Ví và nạp credit (`web/src/features/center-admin/ui/wallet/`, A4): query ở `wallet/queries.ts` (key `['admin','wallet']`, `staleTime: 0`). Form nạp gắn `requestId` với gói (sinh lúc bấm, đổi gói thì sinh mới: api trả 409 nếu cùng `requestId` khác số credit). Kết quả nạp đọc từ api (`?order=` ở `/admin/wallet`), không từ tham số `vnp_*` trên link VNPAY trả về; trang trung chuyển của trang Moov ở `app/platform/(site)/(auth)/payments/topup/[orderId]`. Đơn PAID thì làm mới `['admin','wallet']` và `ISSUE_OPTIONS_KEY`. Khối khoá tạo mã (`wallet/IssuingBlocked.tsx`) ở màn Mã kích hoạt. Nút cam `variant="credit"` (và `CREDIT_BUTTON` cho `Link`) chỉ cho thao tác về credit. Bảng nhiều cột ở điện thoại đổi thành danh sách thẻ khi cột quan trọng bị cuộn khuất (sổ credit).
- Type dữ liệu API import từ `@/shared/api/schema` (sinh bằng `gen:api`), không viết tay.
- Server state dùng TanStack Query. Không viết `useEffect` + `fetch`.
- Không chép server state vào zustand. zustand chỉ giữ state của giao diện (trạng thái player, bật tắt âm thanh).
- Các fetch độc lập ở server chạy song song bằng `Promise.all`, không `await` nối tiếp.
- Màn hình học của học sinh lấy JSON từ API ở phía client. SSR chỉ dùng cho trang công khai và vỏ app (lý do ở mục Hiệu năng).

**Hydration**

- Không đọc `window`, `localStorage`, `Date.now()`, `Math.random()` trong lúc render. Đọc trong `useEffect` hoặc event handler.

**React và TypeScript**

- Giá trị suy ra từ props hoặc state thì tính ngay lúc render, không dùng `useEffect` + `setState`.
- `key` của danh sách là id, không dùng index.
- Giá trị có thể bằng `0` thì render bằng ternary. `{count && <X />}` sẽ in ra số `0`.
- Không dùng `any`. Không ép kiểu bằng `as` để lấp lỗi type.
- `useMemo` và `useCallback` chỉ dùng khi đo thấy chậm hoặc cần tham chiếu ổn định.

**Bundle**

- `katex`, `function-plot`, `@dnd-kit` nạp bằng `next/dynamic` trong editor hoặc player cần chúng.
- Import thẳng file, không qua file barrel `index.ts`.
- Thư viện trong plan chưa cài: zustand (katex, function-plot, dnd-kit đã cài). Tuần nào cần thì cài lúc đó. TanStack Query và Playwright đã cài.

**i18n**

- Ngôn ngữ không nằm trên URL, để link QR `/activate?code=...` chỉ có một dạng. Không thêm segment `[locale]`. Thứ tự chọn ngôn ngữ: cookie `NEXT_LOCALE`, rồi `Accept-Language`, rồi `vi`.
- Mỗi chuỗi hiển thị thêm vào cả `web/messages/vi.json` và `web/messages/en.json`. Key lồng theo namespace, tham số dạng `{param}`.

**Giao diện**

- Màu của trung tâm đặt bằng CSS variable (ví dụ `--brand`) ở layout của trung tâm. Không ghép class Tailwind động như `bg-[${color}]`: Tailwind không sinh được class đó.
- Token giao diện ở `web/src/app/globals.css` (style "accent ladder"): một hue đậm chỉ trên dấu nhỏ, các tông nhạt của nó (`accent-soft`, `accent-track`, `accent-ink`) phủ vùng, nút chính gần đen. Thang màu tính từ `--brand` và khai báo lại ở mọi phần tử có `data-brand`, vì `var()` được tính tại nơi khai báo. Dùng class theo token (`bg-surface`, `text-muted`, `border-border`), không mã màu trong component.
- Font Be Vietnam Pro (`next/font`, có bộ chữ tiếng Việt đầy đủ và chữ số đều rộng) là font gốc (`app/layout.tsx`) cho trang chưa gắn bộ font riêng. Khu quản trị dùng Inter (Figma v3, "giọng công việc": bo 8, navy làm màu chính, nút chính navy đêm `--primary`, cam chỉ cho hành động tiêu credit). Trang công khai và app học sinh dùng Lexend/Inter và màu `site-*` theo Figma v3 (`kit.css`: nút cam có gờ, thẻ viền 2px có gờ dưới, bo 16–20px; class chung của app học sinh ở `features/student/ui/hub/styles.ts`). App học sinh hiện dùng màu Moov cho cả app như Figma; màu trung tâm chỉ ở logo, tên (chờ sếp xác nhận). Số trong bảng dùng class `num` (tabular-nums).
- Ảnh từ GCS dùng `<img>` có `width` và `height`, hoặc `next/image` với `unoptimized`. Image optimizer của Next ăn CPU của VM, và URL ký đổi mỗi giờ nên cache không trúng.
- App học sinh responsive: thiết kế cho điện thoại trước, dùng tốt trên tablet và laptop. Trên màn hình rộng, EXAM và WRITING chia 2 cột (plan mục 4.10).
- Nút bấm là `<button>`, ô nhập có `<label>`. Giao diện trẻ em có vùng bấm tối thiểu 44px.
- Mỗi nhóm route có `loading.tsx` và `error.tsx`. Lỗi 409 `OTHER_DEVICE_ACTIVE` xử lý ở một chỗ chung.

**Bảo mật**

- CSP (`web/src/shared/csp.ts`, gắn ở `proxy.ts`): nonce theo request, script không `unsafe-inline`. Thêm nguồn ngoài (ảnh, audio, iframe, `connect-src`) thì sửa ở đó và chạy e2e: vi phạm CSP hiện ở console, `learning.spec.ts` kiểm tra. Trang nào tĩnh hoá (SSG) sẽ mất script vì nonce không có: mọi trang phải render theo request. `MEDIA_ORIGIN` (mặc định `https://storage.googleapis.com`) là nguồn ảnh/audio của bucket media ở prod.

- Không dùng `dangerouslySetInnerHTML` với nội dung soạn trong Studio. Markdown render qua thư viện có sanitize. KaTeX để `trust: false`.
- Token chỉ nằm trong cookie HttpOnly. Không lưu token vào `localStorage`.
- `device_uid` do API đặt trong cookie HttpOnly (plan mục 4.6). Web không lưu nó bằng JS.

## PWA trên mobile

App học sinh là PWA, cài ra màn hình chính trên Android và iOS (plan mục 4.10). Mỗi trung tâm là một origin riêng: service worker, bộ nhớ và app đã cài đều tách theo trung tâm.

**Cài đặt**

- `manifest.webmanifest` theo trung tâm (`web/src/app/manifest.webmanifest/route.ts`: đường dẫn có dấu chấm nên `proxy.ts` không viết lại, route tự đọc host; trang Moov 404) có `short_name` tối đa 12 ký tự, `display: "standalone"`, `start_url: "/"`, `scope: "/"`, icon 192 và 512 kèm bản `maskable`. Server cắt icon từ logo trung tâm.
- iOS không lấy icon từ manifest. Thêm `apple-touch-icon` 180×180 và `appleWebApp` trong metadata của Next.
- Gợi ý cài app chỉ hiện sau khi kích hoạt mã thành công (`auth/InstallGuide`). Android dùng `beforeinstallprompt` (bắt sớm ở `pwa/PwaRuntime`, giữ ở module `pwa/pwa.ts` vì sự kiện tới trước khi màn cần nó mount). iOS không có prompt, nên hiện hướng dẫn "Chia sẻ → Thêm vào MH chính".
- Trên iOS, app đã cài và Safari có cookie riêng. Không giả định học sinh đã đăng nhập trong app chỉ vì đã đăng nhập ở Safari (plan mục 2, điểm 11 và 12).

**Bố cục**

- `viewportFit: 'cover'` đang bật, nên phần trên và dưới phải chừa `env(safe-area-inset-*)`.
- Chiều cao toàn màn hình dùng `100dvh`, không dùng `100vh`.
- Ô nhập có font tối thiểu 16px, để iOS không tự zoom.
- Không có tương tác chỉ dùng được bằng hover.
- Nút bấm có `touch-action: manipulation`. Trang học có `overscroll-behavior-y: contain`, để kéo màn hình không reload giữa bài thi.
- Kéo thả (ORDER, MATCH): phần tử kéo có `touch-action: none`. Luôn có cách thay thế bằng chạm: chạm chọn mục, rồi chạm ô đích.

**Audio**

- Không autoplay. Mỗi audio có nút Nghe, vì iOS chỉ phát âm thanh sau khi người dùng bấm.
- Bài nghe dùng thẻ `<audio>`. Web Audio chỉ dùng cho âm thanh hiệu ứng: iPhone ở chế độ im lặng tắt Web Audio nhưng vẫn phát `<audio>`.
- Audio đặt `preload="metadata"`. URL ký hết hạn thì lấy URL mới rồi phát tiếp.

**Service worker và mạng**

- `sw.js` (`web/src/app/sw.js/route.ts`, dựng tĩnh lúc build; đăng ký ở `pwa/PwaRuntime`, chỉ bản production) chỉ cache file tĩnh (`/_next/static`, `/site`, icon). CSP phải có `worker-src 'self'`. Không cache `/api/*`, không cache trang có dữ liệu học sinh: máy dùng chung trong nhà sẽ lộ dữ liệu của em khác.
- Tên cache gắn với bản build. Có bản mới thì hiện "Có bản mới, tải lại", không để học sinh kẹt ở JS cũ gọi API mới.
- Nộp bài gửi kèm `client_attempt_id` (uuid). Mạng lỗi thì giữ đáp án trên máy và gửi lại với cùng id (plan mục 4.9).
- Mất mạng thì hiện banner, không để nút bấm không phản hồi.

**Kiểm tra**

- Thử trên máy thật: iPhone (cả Safari và app đã cài) và một máy Android tầm trung. Giả lập trong DevTools không bắt được lỗi audio, safe area và cookie tách riêng của iOS.

## Hiệu năng

VM prod là e2-medium shared-core: api, web và Postgres dùng chung khoảng 1 vCPU. Mục tiêu tải và lộ trình nâng cấp ở plan mục 4.12.

- Xuất PDF, Excel lớn và gửi email hàng loạt chạy bằng job nền, giới hạn số job chạy cùng lúc, ghi file ra GCS. Không chạy trong request: hết RAM là api tắt (`ExitOnOutOfMemoryError`). Ngoại lệ duy nhất: Excel và PDF thẻ in của một lô mã (PDF tối đa 2.000 thẻ và một bản cùng lúc mỗi instance, Excel tối đa 4 bản cùng lúc; mới đo lô 1.000 mã, chưa đo lô 10.000), xem mục Code Engine và plan mục 4.12. Báo cáo lớn của tuần 6 không được dùng ngoại lệ này.
- Upload stream thẳng lên GCS, không đọc cả file vào RAM.
- XP tuần, streak, bảng xếp hạng và báo cáo đọc từ bảng cộng dồn, cập nhật lúc chấm bài. Không `SUM/GROUP BY` trên `activity_attempts` mỗi lần mở trang.
- `course_versions` không đổi sau khi xuất bản: cache trong RAM theo version id.
- URL ký GCS có hạn 1 giờ: cache khoảng 50 phút.
- Mọi lời gọi ra dịch vụ ngoài có connect timeout và read timeout (mặc định 3 giây và 10 giây).
- Không giữ state trong RAM, trừ cache dữ liệu không đổi. Rate limit, phiên và khoá lưu trong DB, để sau này chạy được 2 instance api.

## Hạ tầng

- Prod: 1 VM GCP riêng, 4 container `caddy`, `web`, `api`, `db`. Chi tiết ở `infra/README.md`.
- Không chạy deploy, không sửa DNS Cloudflare, không SSH vào VM nếu chưa được yêu cầu rõ.
- Deploy làm api ngừng vài chục giây. Chỉ deploy ngoài 17h–22h và không deploy khi trung tâm có lịch thi.
- Deploy không tạo lại container `db`. Đổi cấu hình `db` phải áp dụng tay trên VM (xem `infra/README.md`).
- Không mở thêm endpoint actuator: Caddy chuyển mọi `/api/*` ra internet.
- Không commit `.env`. Thêm biến môi trường mới thì thêm vào `infra/.env.example` và `infra/docker-compose.yml`.
- Postgres dev dùng cổng 5434, để không đụng `moovpark-backend` (5432) và `moovpark-ai-service` (5433).

## Lưu ý đang mở

- CI chưa kiểm tra `web/src/shared/api/schema.d.ts` có lệch với api không. Đổi DTO phải nhớ chạy lại `npm run gen:api`.
- Trạng thái trung tâm (`SUSPENDED`, `CLOSED`) chặn tạo lô mã (`lockActive`), sửa bài trong Studio (`lockEditable`) và kích hoạt mã mới; học sinh vẫn học tới hết hạn mã (test B10). Chưa chặn đăng nhập quản trị.
- Gỡ nội dung (B10) là thao tác phá huỷ: gỡ khoá chặn mọi trung tâm và học sinh ngay, gỡ media xoá file thật. Chỉ dùng khi có khiếu nại, bắt buộc lý do; dữ liệu lịch sử (bản xuất bản, mã, báo cáo) vẫn giữ.
- Trung tâm vừa đăng ký chưa xác minh vẫn giữ slug và ở trạng thái ACTIVE. Chưa có job dọn trung tâm chủ chưa bao giờ đặt mật khẩu. Giới hạn 5 lượt đăng ký/giờ/IP làm chậm việc chiếm slug hàng loạt.
- Chưa có văn bản Điều khoản thật: `moovapp.center.terms-version` và `moovapp.student-auth.terms-version` đang là `draft-1` (plan mục 3, luật sư duyệt trước pilot).
- E2E (`npm run e2e`) chưa chạy trong CI: cần cả api dev và DB dev. Thêm vào CI khi dựng được stack trong workflow.
- Endpoint danh sách viết trước A5 bằng `JdbcClient` (báo cáo học sinh, danh sách trung tâm, nhật ký...) chưa có test đếm câu SQL; dùng `QueryCounter` (mục Test) khi sửa tới chúng.

## Cách viết

- Comment, tài liệu và plan viết tiếng Việt, câu ngắn. Comment giải thích tại sao, và ghi mục plan liên quan nếu có (ví dụ "plan mục 4.7").
- Commit theo Conventional Commits (`feat:`, `fix:`, `docs:`, `chore:`...).

## Ngoài phạm vi

- Không sửa các repo khác trong `moovpark/` (`moovpark-backend`, `moovpark-web`...). Chỉ đọc để copy code.
- Phần AI do người khác làm riêng.
- Làm sau pilot: PayPal, chấm phần Nói bằng AI, giao diện người lớn.
