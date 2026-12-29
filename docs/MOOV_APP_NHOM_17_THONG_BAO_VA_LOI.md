# Nhóm 17: Thông báo và giao diện lỗi

Chủ dự án yêu cầu 28/12/2026. Opus lên plan và duyệt từng lát, Sonnet viết code. Nhánh `feat/notifications-errors`, worktree `.worktrees/moov-app-notify`.

## Tiến độ

| Lát | Nội dung | Trạng thái |
|---|---|---|
| E1 | web, infra: trang lỗi (404, 403, 500, trung tâm không có, hệ thống đang cập nhật) | xong 28/12 |
| E2 | web, api: khối lỗi trong màn, nút xử lý theo mã, mã hỗ trợ | xong 29/12 |
| N1 | api: hộp thư nhân sự, các nguồn sự kiện | xong 29/12 |
| N2 | web: chuông và trang thông báo ở khu trung tâm, khu Moov admin | xong 29/12 |
| N3 | api: thông báo tự soạn (trung tâm gửi học sinh, Moov gửi trung tâm) | code xong, chờ duyệt |
| N4 | web: màn soạn, hiện ở app học sinh; e2e cả nhóm | code xong, chờ duyệt |

Migration: N1 là **V184**, N3 lấy số trống kế tiếp trên `origin/main` lúc push (dự kiến **V185**); nhánh `feat/promo-invoice` lên sau và tự đổi số hai file của mình (thống nhất 29/12). Nhóm 16 cùng sửa `OrderService`, `TopupService`, `limits.ts`, `web/messages/*.json`: nhánh nào lên main sau thì merge main vào trước rồi mới chạy lại test.

## Hiện trạng (đã kiểm trong code ngày 28/12)

- Học sinh đã có hộp thư (`student_notifications`, 12 loại), chuông, thông báo đẩy. Không làm lại.
- Chủ trung tâm, giáo viên, Moov admin chỉ nhận email. Vài sự kiện không ai được báo: đơn mua khoá đã trả tiền, bài viết chờ chấm, AI soạn xong, tiền về lệch số (`payment.amount_mismatch` chỉ nằm trong nhật ký).
- 487 mã lỗi đã có câu ở 6 ngôn ngữ, CI giữ đủ. Thiếu là phần GIAO DIỆN:
  - Không có `not-found.tsx`, `global-error.tsx`: gõ sai địa chỉ hay sai tên trung tâm thì ra trang mặc định tiếng Anh của Next.
  - `proxy.ts` trả 404 và 503 rỗng: người dùng thấy trang trắng của trình duyệt.
  - Web hay api tắt lúc deploy: Caddy trả 502 rỗng.
  - 303 chỗ ở 152 file dùng `<Notice tone="error">{errorText(...)}</Notice>`: chỉ có một câu, không có nút thử lại hay nút đi xử lý.
  - Mã `HTTP_403`, `HTTP_404`, `HTTP_5xx` chưa có câu, nên lúc deploy người dùng chỉ thấy "Có lỗi xảy ra".
  - Lỗi 500 không có mã nào để người dùng báo lại và để tìm trong log.

## Không làm trong nhóm này

- Thông báo đẩy ra điện thoại cho nhân sự; email cho thông báo tự soạn; hẹn giờ gửi; đính kèm ảnh hay file.
- Cài đặt tắt từng loại thông báo.
- Toast nổi. Lỗi và kết quả hiện ngay cạnh chỗ bấm như hiện nay.

---

## E1. Trang lỗi

### Component

`web/src/shared/ui/ErrorScreen.tsx`: tranh, tiêu đề, một câu nói phải làm gì, MỘT nút chính, tối đa một link phụ, dòng nhỏ "Mã lỗi: 404". Prop `skin`: `site`, `admin`, `kid`; mỗi skin dùng token sẵn có của khu đó (`site-*`, `admin-scope`, `kid-scope` và `hub/styles.ts`), không thêm màu mới. Tranh lấy từ `public/site/mascot-*.webp` ở skin `site` và `kid`; skin `admin` dùng icon trong `shared/ui/icons.tsx`.

| Tình huống | Tiêu đề (vi) | Nút chính |
|---|---|---|
| Không có trang (404) | Không tìm thấy trang này | Về trang chủ của khu đang đứng |
| Không có trung tâm (404) | Không có trung tâm ở địa chỉ này | Tìm trung tâm (trang Moov) |
| Không có quyền (403) | Tài khoản này không mở được trang này | Đổi tài khoản |
| Lỗi khi hiện trang (500) | Trang này đang gặp lỗi | Thử lại |
| Đang cập nhật (502, 503, 504) | Hệ thống đang cập nhật | Tải lại |
| Mất mạng | Máy đang mất mạng | Thử lại |

Câu chữ nói rõ việc cần làm, không đổ lỗi cho người dùng, không từ kỹ thuật. App học sinh xưng "em" như các màn khác.

### Gắn vào đâu

- `app/not-found.tsx` (dự phòng chung), `app/t/[slug]/not-found.tsx` (không có trung tâm), `not-found.tsx` cho `(student)`, `admin`, `platform/(site)`, `platform/moov-admin`. Địa chỉ không khớp route nào chỉ rơi vào `not-found.tsx` gốc, nên mỗi khu cần một trang bắt hết `[...missing]` gọi `notFound()`.
- **Mã HTTP phải là 404 thật.** `loading.tsx` làm Next stream trước, `notFound()` lúc đó trả 200 (xem ghi chú 308 của `/pricing` trong `proxy.ts`). Nếu gặp thì đặt trang bắt hết trong route group không có `loading.tsx`. Trang công khai mà trả 200 cho địa chỉ sai là hỏng SEO.
- `app/global-error.tsx`: tự có `<html>`, `<body>`, không dùng được next-intl. Chữ 6 ngôn ngữ nằm ở `shared/errorTexts.ts`, chọn theo cookie ngôn ngữ, rồi `navigator.language`, cuối cùng tiếng Anh.
- Sáu `error.tsx` đang có và `RouteError`: đổi sang `ErrorScreen`, hiện `error.digest` làm mã hỗ trợ khi có.
- `AdminGate`, `MoovAdminGate`: ba nhánh lỗi dùng `ErrorScreen`. Giữ nguyên logic đăng nhập lại và đổi tài khoản.
- `proxy.ts`: host lạ trả 404 và api chưa trả lời trả 503 kèm một trang HTML tĩnh nhỏ (dùng `shared/errorTexts.ts`, chọn theo `Accept-Language`, không script, CSP `default-src 'none'; style-src 'unsafe-inline'`). Trang 503 có `<meta http-equiv="refresh" content="5">`, giữ `Retry-After` và `no-store`. Chỉ trả HTML khi `Accept` có `text/html`. Đường dẫn nội bộ `/t`, `/platform` giữ 404 rỗng như cũ.
- `infra/Caddyfile`: `handle_errors` cho 502, 503, 504 do CHÍNH Caddy sinh ra (không đụng phản hồi 5xx của api). Đường `/api/*` trả JSON `{"code":"HTTP_502"}`, còn lại trả HTML tĩnh viết thẳng trong Caddyfile (deploy chỉ chép ba file, không thêm file mới). Kiểm bằng `caddy validate` trong container và chạy thử với web tắt.

### Test

`web/e2e/error-pages.spec.ts`: địa chỉ sai ở bốn khu và trung tâm không có đều trả HTTP 404, có tiêu đề đúng ngôn ngữ, nút chính tới đúng chỗ; host lạ và 503 có HTML. Chụp 390px và 1440px cho từng skin để duyệt.

## E2. Lỗi trong màn

### Component

`web/src/shared/ui/ErrorNotice.tsx`, prop `error`, `onRetry?`, `skin?`:

- Câu theo mã từ `useErrorMessage` (giữ nguyên hàm này, kể cả phần `details.file` và `details.max`).
- Nút xử lý theo bảng `shared/ui/errorActions.ts`. Chỉ hiện nút khi người dùng làm được việc đó ở khu và vai trò đang đứng:

| Mã | Nút | Điều kiện |
|---|---|---|
| `NETWORK`, `HTTP_502`, `HTTP_503`, `HTTP_504`, `INTERNAL_ERROR` | Thử lại | có `onRetry` |
| `INSUFFICIENT_CREDIT`, `CODE_ISSUING_BLOCKED` | Nạp code | khu trung tâm, OWNER; TEACHER thì câu "nhờ chủ trung tâm nạp" |
| `QUOTA_EXCEEDED`, `AI_QUOTA_EXCEEDED`, `AI_COURSE_QUOTA_EXCEEDED` | Mua thêm hạn mức | khu trung tâm, OWNER |
| `PAYMENT_NOT_CONFIGURED` | Cài đặt thanh toán | khu trung tâm, OWNER |
| `UNAUTHENTICATED` | Đăng nhập lại | mọi khu, kèm đường quay lại |

- Mã hỗ trợ: chỉ hiện với lỗi hệ thống (500), không hiện với lỗi nghiệp vụ.
- Lỗi TẢI dữ liệu của cả một khối (`query.isError`) dùng `LoadError`: cùng nội dung, chiếm chỗ của khối đó và luôn có nút Thử lại. Lỗi khi BẤM một nút dùng `ErrorNotice` ngay cạnh nút.

`StudentError` (đổi máy, hết hạn học) giữ nguyên, nhánh cuối gọi `ErrorNotice`.

### Api

- `GlobalExceptionHandler.handleUnexpected`: sinh mã 8 ký tự chữ và số (bỏ ký tự dễ nhầm), ghi vào CÙNG dòng log lỗi, trả ở thuộc tính `ref`. `ApiError` ở web thêm trường `ref`. Không đưa thông tin nào khác của exception ra ngoài.
- Thêm câu `errors.HTTP_403`, `HTTP_404`, `HTTP_405`, `HTTP_429`, `HTTP_500`, `HTTP_502`, `HTTP_503`, `HTTP_504` ở 6 ngôn ngữ, và luật trong `check-error-codes.mjs` để các mã này không bị xoá nhầm.

### Thay chỗ cũ

- 303 chỗ `Notice tone="error"`: chỗ nhận lỗi của api thì đổi sang `ErrorNotice` hoặc `LoadError`; chỗ là câu kiểm tra form tại chỗ thì giữ `Notice`. Làm theo thư mục (`center-admin`, `student`, `moov-admin`, phần còn lại), mỗi thư mục một commit.
- Rà mọi `useMutation`: mutation hỏng mà màn không hiện gì thì thêm `ErrorNotice`. Lập danh sách các chỗ đã sửa trong báo cáo của lát.
- Test: `errorActions` theo khu và vai trò; e2e hết credit thấy nút nạp (OWNER) và câu nhờ chủ trung tâm (TEACHER); chặn mạng rồi bấm Thử lại thì tải được. Test api: 500 có `ref` và log có đúng mã đó.

---

## N1. Hộp thư nhân sự (api)

### Bảng `staff_notifications` (V184, module `notification`)

`id` bigint identity, `staff_user_id`, `area` (`CENTER`, `MOOV`), `center_id` (NULL khi và chỉ khi `area = 'MOOV'`), `kind` varchar(32), `params` jsonb, `dedupe_key` varchar(160), `count` int mặc định 1, `owner_only` boolean, `created_at`, `updated_at`, `read_at`.

- `UNIQUE NULLS NOT DISTINCT (staff_user_id, center_id, dedupe_key)` (prod và test đều Postgres 16).
- Chỉ mục trang thư theo `(staff_user_id, center_id, updated_at DESC, id DESC)`; chỉ mục chưa đọc `WHERE read_at IS NULL`; chỉ mục dọn theo `updated_at`.
- Không lưu chữ hiển thị, web dịch theo `kind` (trừ thông báo tự soạn, xem N3). `params` KHÔNG có tên, email, số điện thoại của học sinh hay phụ huynh.

Hai kiểu ghi:

- **Lẻ**: một sự kiện một dòng, `ON CONFLICT DO NOTHING`.
- **Gộp**: `dedupe_key = 'group:<kind>'`, `ON CONFLICT DO UPDATE`: chưa đọc thì `count + 1`, đã đọc thì `count = 1`, `read_at = NULL`, `updated_at = now()`. Một trung tâm nhận 30 bài nộp thì chuông vẫn chỉ một dòng "30 bài chờ chấm".

INSERT nhiều người nhận luôn sắp theo `staff_user_id` để hai giao dịch không khoá chéo nhau.

### Public API

- `notification.StaffInbox`: `push`, `pushGrouped`, `page`, `unread`, `markRead`. Cùng cách làm với `InAppNotifications`: MANDATORY, `ids` null là đọc hết, rỗng là không đọc gì. `InAppNotifications` không đổi.
- `staff.StaffNotices`: tìm người nhận rồi gọi `StaffInbox`. `toOwner(centerId, ...)`, `toTeam(centerId, ...)`, `toPerson(centerId, staffId, ...)`, `toMoovAdmins(...)`. Chỉ người ACTIVE, tài khoản chưa khoá. Đặt ở `staff` vì `staff` đã gọi `notification`, và mọi module nguồn đã gọi `staff`: không tạo vòng.
- Module mới `inbox`: endpoint đọc hộp thư (N1) và thông báo tự soạn (N3). Gọi `center`, `staff`, `code`, `content`, `notification`, `platform`, `shared`; không module nào gọi nó.

### Nguồn sự kiện

| Kind | Người nhận | Kiểu | Chỗ móc | Mở tới |
|---|---|---|---|---|
| `ORDER_PAID` | OWNER | lẻ `order:<id>` | `OrderService.issue`, cùng transaction; bỏ học thử | `/admin/shop` |
| `INQUIRY_NEW` | OWNER | gộp | `InquiryService`, sau INSERT | `/admin/shop/inquiries` |
| `CAPSTONE_WAITING` | cả đội | gộp | `ReviewDigestJob`, cùng lượt với thư | `/admin/capstones` |
| `CERTIFICATE_WAITING` | OWNER | gộp | `ReviewDigestJob` | `/admin/certificates` |
| `WRITING_WAITING` | cả đội | gộp | `ReviewDigestJob`, cột mới `exam_attempts.staff_notified_at` (bài cũ đặt `now()`, không báo bù) | `/admin/exam-writings` |
| `AI_JOB_DONE` | người bấm (kể cả người bấm soạn lại) | lẻ `ai-job:<id>:<giờ kết thúc>` | `StudioJobStore`, chỉ khi lượt chạy lâu hơn `notice.ai_job_min_seconds` (60); còn bài hỏng thì kèm `failedItems` | khoá học của job |
| `AI_JOB_FAILED` | người bấm | lẻ `ai-job:<id>:<giờ kết thúc>` | đường job thành FAILED, kèm `errorCode` | khoá học của job |
| `TOPUP_PAID` | OWNER | lẻ `topup:<id>` | `TopupService.confirm`, loại `CENTER_CREDIT` | `/admin/wallet` |
| `CREDIT_LOW` | OWNER | lẻ, theo dòng sổ | `LedgerService`: số dư vừa đi từ trên xuống dưới `notice.credit_low` (20) | `/admin/wallet` |
| `MIN_TOPUP_DUE`, `STORAGE_EXPIRING` | OWNER | lẻ | cạnh chỗ đang gửi thư | `/admin/wallet` |
| `CENTER_REGISTERED` | Moov admin | lẻ | `CenterRegistrationService` | trung tâm đó |
| `TOPUP_LARGE` | Moov admin | lẻ | `TopupService.confirm`, từ `notice.moov_topup_vnd` (5.000.000) | `/moov-admin/topups` |
| `PAYMENT_MISMATCH` | Moov admin | lẻ | chỗ ghi `payment.amount_mismatch` | `/moov-admin/topups` |
| `AI_FAILURES` | Moov admin | lẻ, mỗi đợt lỗi một (theo giờ của lỗi cũ nhất trong 60 phút) | job 15 phút đếm job FAILED trong 60 phút, bỏ lỗi do phía trung tâm (tài liệu không dùng được, hết credit...), từ `notice.moov_ai_failures_per_hour` (10) | `/moov-admin` |

- Mọi con số là setting (quy tắc 8): seed ở migration, luật ở `SettingValidator`, dòng ở `limits.ts`.
- Ghi thông báo KHÔNG được làm hỏng việc chính: không có người nhận thì thôi, không ném lỗi nghiệp vụ. Tiền về và phát mã vẫn chạy như trước.
- Thông báo cho giáo viên không có số tiền. Dòng của OWNER đặt `owner_only = true`; người bị hạ vai trò không đọc lại được.
- Trung tâm MOOV không có `CREDIT_LOW`, `ORDER_PAID`, `INQUIRY_NEW`.
- `InAppNotificationPurger` dọn thêm bảng này, cùng `notification.keep_days`.

### Endpoint

`GET /api/admin/notifications?unread=&page=&size=`, `GET /api/admin/notifications/unread-count`, `POST /api/admin/notifications/read {ids?}` (mở đầu bằng `CenterAccess.require(TEACHER)`), và cùng bộ ở `/api/moov-admin/notifications`. `unread-count` chỉ một câu đếm: web hỏi mỗi phút.

### Test

`StaffInboxIT`: gộp, đọc rồi gộp lại, trùng khoá, hai giao dịch gộp song song; A/B giữa hai trung tâm; một người thuộc hai trung tâm thấy hai hộp thư riêng; giáo viên không thấy dòng `owner_only`; người bị gỡ không nhận. Mỗi nguồn một test ở IT của module nguồn, gồm: IPN lặp không báo hai lần, rollback thì không còn thông báo. `ModularityTests` phải xanh.

## N2. Chuông nhân sự (web)

- `web/src/features/inbox/`: `useInbox(area)`, `InboxBell`, `InboxPanel`, `InboxScreen`, `kinds.ts` (icon, chữ, đường tới theo `kind`; loại lạ vẫn hiện một dòng chung). Một bộ dùng cho cả hai khu.
- `AppShell` thêm prop `bell`. Máy tính: ở thanh trên, trước `topRight`; bấm mở bảng 380px với 10 dòng mới nhất và "Xem tất cả". Điện thoại: ở thanh trên cạnh nút menu (KHÔNG nằm trong menu), bấm sang thẳng trang.
- Bảng: Esc và bấm ra ngoài thì đóng, trả focus về chuông, đọc được bằng bàn phím và trình đọc màn hình. Bấm một dòng: đánh dấu đã đọc rồi mở đích.
- Trang `/admin/notifications` và `/moov-admin/notifications`: lọc Tất cả hoặc Chưa đọc, đánh dấu đọc hết, phân trang, có trạng thái tải, rỗng, lỗi (`LoadError` của E2).
- Đếm chưa đọc hỏi lại mỗi phút khi tab đang mở, lỗi thì không hiện số.
- Chữ khu trung tâm đủ 6 ngôn ngữ; khu Moov admin theo quy ước hiện có của khu đó. Số badge ở menu bên giữ nguyên.

## N3. Thông báo tự soạn (api)

### Bảng `announcements` (V185, module `inbox`)

`id` uuid, `sender` (`CENTER`, `MOOV`), `center_id` (NULL khi `MOOV`), `audience` (`CENTER_STUDENTS`, `COURSE_STUDENTS`, `ALL_CENTERS`, `CENTERS`), `target_ids` jsonb, `owners_only` boolean, `title`, `body`, `title_en`, `body_en` (chỉ `MOOV`), `status` (`PENDING`, `SENDING`, `SENT`, `WITHDRAWN`), `cursor_id`, `recipients` int, `request_id`, `created_by`, `created_at`, `sent_at`, `withdrawn_at`.

### Luật

- **Trung tâm gửi học sinh.** OWNER gửi cả trung tâm hoặc một khoá; TEACHER chỉ gửi theo một khoá. Người nhận: em còn hạn học ở trung tâm đó. Khoá kho Moov thì chỉ tới em của CHÍNH trung tâm gửi.
- Tiêu đề 3 tới 80 ký tự, nội dung 3 tới 500 ký tự, xuống dòng được. Kiểm từng dòng bằng `FreeTextPolicy` (không link, email, số điện thoại): thông báo hiện cho trẻ em và mang uy tín của app. Lỗi: 400 `ANNOUNCEMENT_TITLE_INVALID`, `ANNOUNCEMENT_BODY_INVALID`, `ANNOUNCEMENT_AUDIENCE_INVALID`.
- App học sinh hiện người gửi là TÊN TRUNG TÂM, không bao giờ là tên giáo viên (plan GĐ2 mục 8, điểm 11).
- **Moov gửi trung tâm.** Tất cả hay danh sách trung tâm (tối đa 200), cho cả đội hay chỉ chủ. Viết hai bản vi và en; người dùng tiếng Việt thấy bản vi, còn lại thấy bản en. Bản của Moov được có link (người gửi là nhân viên Moov), web hiện link dạng chữ, không tự biến thành thẻ `<a>`.
- Hạn mức: `announcement.center_per_day` (5) mỗi trung tâm, `announcement.moov_per_day` (20). Quá là 429 `ANNOUNCEMENT_LIMIT`.
- Gửi lặp cùng `requestId` trả bản cũ, không gửi hai lần.
- **Thu hồi**: xoá dòng ở mọi hộp thư (theo `dedupe_key = 'announcement:<id>'`) và dòng `push_outbox` chưa gửi. Thông báo đẩy đã tới máy thì không lấy lại được, màn hình phải nói rõ. Gọi lặp không sao.
- Nhật ký: `announcement.send`, `announcement.withdraw`.

### Gửi

Request chỉ ghi dòng `PENDING`. `AnnouncementSender` (10 giây một lượt) nhận việc bằng `FOR UPDATE SKIP LOCKED`, mỗi transaction 1.000 người theo con trỏ `cursor_id`, hết người thì `SENT`. Worker chết giữa chừng thì lượt sau đi tiếp, khoá chống trùng chặn gửi hai lần. Thu hồi khoá cùng dòng nên không chạy đè lên lượt gửi.

- Học sinh: `InAppNotifications.Kind.ANNOUNCEMENT`, `params {announcementId, title, body}` (ngoại lệ duy nhất của luật "không lưu chữ hiển thị": đây là chữ người dùng viết). Thông báo đẩy hiện tiêu đề đã cắt ngắn. Thêm `StudentEnrollments.activeStudents(centerId, courseId, afterStudentId, limit)`.
- Trung tâm: `StaffNotices` với kind `ANNOUNCEMENT`.

### Endpoint

`GET/POST /api/admin/announcements`, `POST /api/admin/announcements/audience-count`, `POST /api/admin/announcements/{id}/withdraw`; cùng bộ ở `/api/moov-admin/announcements`. TEACHER chỉ thu hồi được bản mình gửi. Không có ở trung tâm MOOV (không có học sinh).

### Test

`AnnouncementIT`: từng mã lỗi, vai trò, A/B, đúng người nhận (hết hạn học thì không, khoá kho của trung tâm khác thì không), chết giữa chừng rồi chạy tiếp, thu hồi lúc đang gửi, gửi lặp `requestId`, hạn mức ngày, ngôn ngữ của bản Moov.

## N4. Màn soạn và app học sinh (web)

- `/admin/announcements` (menu "Gửi thông báo"): danh sách đã gửi (người nhận, số em, trạng thái, nút Thu hồi) và form: gửi cho ai, tiêu đề, nội dung, đếm ký tự, khung xem trước đúng như em sẽ thấy. Trước khi gửi có hộp xác nhận ghi rõ số em sẽ nhận ("Gửi cho 128 em").
- `/moov-admin/announcements`: cùng component, thêm chọn trung tâm, hai bản ngôn ngữ, "chỉ chủ trung tâm".
- App học sinh: `NotificationsScreen` thêm loại `ANNOUNCEMENT`: tên trung tâm, tiêu đề, nội dung đầy đủ, giữ xuống dòng. Chữ render dạng text, không bao giờ là HTML.
- e2e `notifications.spec.ts`: phụ huynh mua khoá và trả tiền, chủ trung tâm thấy chuông, bấm tới đơn; giáo viên gửi thông báo cho một khoá, em trong khoá thấy, em ngoài khoá không thấy; thu hồi thì mất; Moov gửi cho một trung tâm, trung tâm khác không thấy.

---

## Quy ước chung cho mọi lát

- Đọc `AGENTS.md` trước. Dùng lại component, token và cách gọi api của màn bên cạnh. Nút cao từ 44px, chạy được ở 390px.
- Chữ mới đủ 6 file `web/messages/*.json`, `npm run i18n` xanh. Setting mới: migration, `SettingValidator`, `limits.ts`, nhãn, số đếm trong `SettingsAndAuditIT`.
- Máy dev 14 GB RAM: xem `free -m` trước, KHÔNG chạy gradle và Playwright cùng lúc, không đụng dev server :3000 và tiến trình của phiên khác. Dùng cổng và DB riêng của worktree.
- Xong lát: chạy kiểm tra của phần đã sửa, báo kết quả THẬT (kể cả test đỏ hay chưa chạy), commit trên nhánh. Không push, không deploy.
- Opus duyệt xong một lát mới sang lát sau.

## Mặc định Opus đã chọn, chủ dự án đổi được

1. Giáo viên chỉ gửi thông báo theo một khoá; chủ trung tâm gửi được cả trung tâm.
2. Thông báo của trung tâm không được có link, email, số điện thoại.
3. Mỗi trung tâm tối đa 5 thông báo tự soạn mỗi ngày.
4. Ngưỡng: credit thấp 20, đơn nạp lớn 5 triệu đồng, 10 job AI lỗi mỗi giờ.
