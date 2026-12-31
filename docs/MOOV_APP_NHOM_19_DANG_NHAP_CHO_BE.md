# Nhóm 19: Đăng nhập cho bé không có email

Chủ dự án duyệt plan 31/12/2026. Nhánh `feat/kid-login`, worktree `.worktrees/moov-app-kid-login`.

## Tiến độ

| Lát | Nội dung | Trạng thái |
|---|---|---|
| N1 | api: V192, đăng nhập bằng tên, quên mật khẩu, phụ huynh quản lý, tạo tài khoản bằng mã thẻ, giáo viên đặt lại, thêm email bố mẹ | Xong: đã review hai lượt, test liên quan xanh |
| N2 | web: màn đăng nhập, quên mật khẩu, tạo tài khoản ở `/activate`, đổi mật khẩu tạm, thêm email bố mẹ; chữ lỗi | Xong: đã review ba lượt, e2e `kid-login` xanh ở điện thoại |
| N3 | web: khu phụ huynh, danh sách học sinh của trung tâm, dòng nhắc ở màn phát thẻ, hạn mức Moov admin | Xong: đã review, e2e liên quan xanh ở điện thoại |
| N4 | trang công khai, chính sách bảo mật (bản nháp chờ luật sư), `AGENTS.md`, plan GĐ2 | Xong; chữ pháp lý chưa được luật sư rà |

## Bối cảnh

Trước nhóm này học sinh chỉ vào bằng email và OTP (chủ dự án chốt 19/11, plan GĐ2 Lát 0). Bé không có email phải nhờ mã gửi về email bố mẹ mỗi khi vào máy mới; bé không có bố mẹ đi cùng thì không vào được.

## Đã chốt (31/12)

1. Bé đăng nhập bằng tên đăng nhập và mật khẩu 6 số.
2. App gợi ý sẵn tên đăng nhập (ví dụ `cao4827`), phụ huynh hoặc bé sửa được, có nhắc đừng dùng tên thật kèm năm sinh.
3. Phụ huynh giữ email và OTP, không có mật khẩu.
4. Quên mật khẩu: gửi mã về email bố mẹ. Không bao giờ gửi mật khẩu.
5. Bé không có bố mẹ đi cùng tự tạo tài khoản bằng mã thẻ của trung tâm.
6. Bé chưa có email bố mẹ thì giáo viên đặt lại mật khẩu.

Không làm đợt này: QR vào máy con, đăng nhập Google, SĐT hay Zalo, màn tổng quan mọi con.

## Dữ liệu (V192)

- `students`: thêm `username_enc`, `username_idx` (UNIQUE, blind index như email, ngữ cảnh `students.username`). `ck_students_contact` nới thêm `username_idx IS NOT NULL`.
- `student_logins` (khoá chính `student_id`): `password_hash` (HMAC có khoá qua `PiiCipher.otpHash`, ngữ cảnh `child-password:<student_id>`, như PIN phụ huynh; 6 số mà băm bằng BCrypt thì lộ DB là dò ra ngay), `password_set_at`, `must_change`, `created_center_id` (trung tâm nơi bé tự tạo tài khoản; trống nếu phụ huynh tạo).
- `otp_challenges.purpose`: thêm `CHILD_PASSWORD`, `PARENT_EMAIL`.
- Setting mới (không hardcode): `child_login.max_failures` 5, `child_login.lock_minutes` 15, `child_login.max_failures_per_day` 15, `child_login.ip_failures_per_quarter_hour` 30, `child_login.signup_taken_per_ip_per_hour` 30, `child_login.center_resets_per_day` 3.

## Luật chung

- Tên đăng nhập: chuẩn hoá bỏ khoảng trắng hai đầu và chữ thường, rồi `^[a-z][a-z0-9]{3,19}$`. Không chứa từ 9 chữ số liền (giống SĐT). Sai: 400 `USERNAME_INVALID`. Đã có người dùng: 409 `USERNAME_TAKEN`. Duy nhất trên cả nền tảng, vì tài khoản học sinh dùng chung mọi trung tâm.
- Mật khẩu: đúng 6 số. Dễ đoán (6 số giống nhau, dãy tăng hay giảm liền, lặp cặp hay lặp ba như 121212, 123123): 400 `PASSWORD_WEAK`. Kiểm TRƯỚC khi đụng OTP hay mã thẻ.
- Mọi lượt thử mật khẩu được đếm nguyên tử theo TÊN trước khi so, ngoài transaction; đúng thì trả lượt. Theo IP thì chỉ hỏi trước, sai mới đếm (như `ActivationService.activate`): cả lớp chung một router cùng đăng nhập đúng không được khoá nhau. Trần trùng tên theo IP cũng vậy.
- Phiên và mật khẩu đi cùng nhau: cấp phiên bằng mật khẩu, đổi mật khẩu, thêm email bố mẹ đều khoá dòng `students` rồi kiểm lại mật khẩu vừa so chưa bị đặt lại. Làm mới phiên khoá dòng `students` trước dòng token, để không phiên nào lọt khỏi lượt thu hồi và không khoá chéo.
- Bộ đếm theo TÊN áp dụng y hệt cho tên không có thật: không nơi nào phân biệt được "tên này có tài khoản" (trừ `USERNAME_TAKEN` lúc tạo). Đặt mật khẩu mới làm bộ đếm cũ hết hiệu lực (ví dụ đưa mốc `password_set_at` vào khoá đếm).
- Không ghi tên đăng nhập, mật khẩu hay mã vào log và `audit_log`.
- Vào bằng tên đăng nhập, tạo tài khoản hay đặt lại mật khẩu KHÔNG mở phiên gia đình, và thu hồi rồi xoá cookie `moov_fs` còn sót của trình duyệt (máy ở lớp có thể còn phiên của nhà khác).
- Đổi mật khẩu thu hồi mọi phiên của bé, trừ phiên đang thực hiện việc đổi (kể cả khi tab khác cùng trình duyệt làm mới đúng lúc đó). Hồ sơ đã khoá không đăng nhập được, và khoá hồ sơ là trả lại tên đăng nhập.
- `must_change`: mật khẩu mới phải khác mật khẩu tạm. Việc bắt đổi do web làm, api chỉ báo cờ.
- Tên đăng nhập hiện nguyên chỉ cho trung tâm nơi bé tự tạo tài khoản; trung tâm khác thấy dạng che.

## Hợp đồng API

`Session.student` thêm `username` (trống nếu chưa có), `mustChangePassword`, `hasParentEmail`. Tài khoản không có email và SĐT: `contact` là tên đăng nhập.

| Endpoint | Ai gọi | Vào, ra | Lỗi riêng |
|---|---|---|---|
| `POST /api/student/auth/login` | công khai | `{username, password}`, trả `Session` và cookie như `/otp/verify` | 400 `LOGIN_INVALID` (sai tên hay sai mật khẩu, cùng một lỗi), 429 `LOGIN_LOCKED`, 409 `LOGIN_RESET_REQUIRED` (quá số lần một ngày), 403 `ACCOUNT_DISABLED` (chỉ khi mật khẩu đúng) |
| `POST /api/student/auth/password/forgot` | công khai | `{username, locale}`, luôn 202 `OtpSent`, kể cả tên không có thật hay bé chưa có email | 429 `OTP_RESEND_TOO_SOON`, `RATE_LIMITED` (tính theo tên TRƯỚC khi tra, nên tên nào cũng như nhau) |
| `POST /api/student/auth/password/reset` | công khai | `{username, code, password}`, trả `Session` (vào luôn) | 400 `PASSWORD_WEAK`, `OTP_EXPIRED`, `OTP_INVALID`, 429 `OTP_TOO_MANY_ATTEMPTS` |
| `POST /api/student/auth/register` | công khai, ở host trung tâm | `{code, username, password, acceptTerms, locale}`, trả `{session, activated}` | lỗi mã như `/activate`; 409 `USERNAME_TAKEN` |
| `POST /api/student/password` | bé đã đăng nhập | `{currentPassword, password}`, 204; xoá `must_change` | 400 `LOGIN_INVALID`, `PASSWORD_WEAK`, `PASSWORD_UNCHANGED`; cùng bộ đếm với đăng nhập |
| `POST /api/student/parent-email/otp` | bé chưa có email bố mẹ | `{email, locale}`, 202 `OtpSent` | 409 `PARENT_EMAIL_EXISTS` |
| `POST /api/student/parent-email` | như trên | `{email, code, password}`, trả `Session` | 400 `LOGIN_INVALID`, `OTP_*`, 409 `FAMILY_FULL`, `PARENT_EMAIL_EXISTS` |
| `GET /api/student/parent/family` | phụ huynh (PIN) | mỗi con thêm `username` | |
| `PUT /api/student/parent/family/children/{id}/login` | phụ huynh (PIN) | `{username, password}`; `password` trống nghĩa là chỉ đổi tên (đã có đăng nhập) | 404 `PROFILE_NOT_FOUND`, 409 `USERNAME_TAKEN` |
| `DELETE /api/student/parent/family/children/{id}/login` | phụ huynh (PIN) | 204, tắt đăng nhập bằng tên, thu hồi phiên của bé (trừ phiên đang dùng) | 404 `PROFILE_NOT_FOUND` |
| `POST /api/admin/students/{id}/login/reset` | TEACHER | `{username, password}` hiện một lần, `Cache-Control: no-store`, đặt `must_change` | 404 `STUDENT_NOT_FOUND`, 409 `PARENT_EMAIL_EXISTS`, 409 `LOGIN_OTHER_CENTER`, 429 `LOGIN_RESET_TOO_OFTEN` |

Danh sách học sinh của trung tâm (`report`) thêm `canResetLogin`: bé không có email bố mẹ và `created_center_id` là trung tâm này. Số câu SELECT của trang vẫn cố định.

## Điểm dễ sai

1. **Tạo tài khoản bằng mã thẻ là MỘT transaction** với kích hoạt mã (`code` gọi API công khai mới của `student`; `student` không được phụ thuộc `code`). Mã sai, hết hạn, thiếu tick Điều khoản hay trùng tên thì không còn dòng `students` nào và mã vẫn AVAILABLE. Kiểm mã TRƯỚC khi kiểm trùng tên: người không có mã không dò được tên. Trùng tên có trần theo IP. Lượt đoán mã sai đếm theo IP như `/activate`. Cookie phiên chỉ đặt sau khi commit.
2. **OTP `CHILD_PASSWORD` gắn với đúng một bé**, không chỉ với email: hai con chung email bố mẹ, mã xin cho bé A không đặt được mật khẩu bé B. Thư ghi tên đăng nhập nào đang được đặt lại.
3. **Thêm email bố mẹ:** đòi mật khẩu của bé (máy đang mở sẵn không đủ để chiếm tài khoản) và OTP của email đó.
   - Tìm gia đình theo `students.email_idx` rồi tới `family_accounts.email_idx` (sau khi gắn tài khoản anh chị em, email của em đó chỉ còn ở `students`).
   - Có gia đình: bé vào gia đình đó, khoá dòng gia đình rồi mới đếm trần `family.max_children`.
   - Chưa có: tạo gia đình với bé là hồ sơ chủ VÀ ghi `students.email_*` cho bé. Thiếu bước này thì lần sau phụ huynh vào bằng email, `StudentAccounts.findOrCreate` sẽ tạo thêm một hồ sơ trống.
   - Xong thì trung tâm không đặt lại mật khẩu được nữa.
4. **Tài khoản không có email và SĐT là trạng thái mới.** `StudentAccounts.map` và `StudentContactDirectory.masked` đang giả định luôn có một trong hai và sẽ lỗi khi giải mã `null`. Rà mọi nơi đọc liên hệ, thư nhắc, báo cáo, xuất Excel.
5. **Phụ huynh đổi mật khẩu cho hồ sơ đang mở** không được tự đá mình ra.
6. Hai yêu cầu song song cùng một mã thẻ hay cùng một tên: đúng một bên thắng, bên thua không để lại gì.

## Web

Chung: chữ đủ 6 ngôn ngữ ngay trong lát thêm nó, giọng nói với bé ở app học sinh. Mật khẩu và mã không vào URL, `localStorage`, cache của TanStack Query hay console. Tên đăng nhập không nhớ trên máy (máy ở lớp dùng chung); chỉ nhớ lựa chọn "Bố mẹ" hay "Bé".

**N2, app học sinh**

- Đăng nhập (trang chủ và `/activate`): hai lựa chọn "Bố mẹ" (email, như cũ) và "Bé" (tên đăng nhập và 6 số). Lần đầu mở sẵn "Bố mẹ", sau đó theo lần trước. `LOGIN_RESET_REQUIRED` có nút sang quên mật khẩu.
- Quên mật khẩu: gõ tên đăng nhập, rồi mã và mật khẩu mới, xong là vào luôn. Câu ở bước mã luôn như nhau và nói cả hai đường: có email bố mẹ thì mã nằm ở hộp thư đó, chưa có thì nhờ thầy cô ở trung tâm đặt lại.
- Tạo tài khoản ở `/activate`: "Em chưa có tài khoản" (ô mã nếu link chưa có mã, tên gợi ý kèm nút đổi tên khác, 6 số, tick Điều khoản). Tên gợi ý là một từ không dấu cộng 4 số, sinh ở máy. Nhắc: đừng dùng tên thật kèm năm sinh. Xong thì hiện tên đăng nhập và mật khẩu một lần để bé chép lại, rồi màn mở khoá như kích hoạt thường.
- `mustChangePassword`: chặn mọi màn học sinh bằng màn đặt mật khẩu mới. Vừa đăng nhập thì khỏi gõ lại mật khẩu tạm; tải lại trang thì phải gõ.
- Thêm email bố mẹ: thẻ ở màn Em khi có `username` mà `hasParentEmail` là false, và ở mọi chỗ đang báo thiếu email (khu phụ huynh, nạp Kim cương, chứng chỉ).

**N3, khu phụ huynh và trung tâm**

- "Hồ sơ của các con" lên đầu khu phụ huynh. Mỗi con có phần đăng nhập: chưa bật thì tạo (tên gợi ý và 6 số), đã bật thì đổi tên, đặt lại mật khẩu, tắt.
- Phụ huynh mới vào lần đầu được dẫn qua đặt PIN rồi tạo đăng nhập cho con; bỏ qua được.
- Danh sách học sinh của trung tâm: nút đặt lại mật khẩu khi `canResetLogin`, có hỏi lại, mật khẩu tạm hiện một lần. Màn phát thẻ nhắc trung tâm cần sự đồng ý của phụ huynh cho bé dưới 16 tuổi.
- Moov admin: 6 setting `child_login.*` ở `/moov-admin/limits`; nhãn cho nhật ký `student.login_reset`.

## Test bắt buộc

- api `ChildLoginIT`: đúng, sai, tên không có thật trả y như sai; 50 lượt sai song song không vượt trần; khoá rồi đặt lại thì vào được; hồ sơ khoá; không có `moov_fs`; phiên cũ chết sau khi đổi mật khẩu, phiên đang dùng còn sống.
- Quên mật khẩu: tên lạ và bé không email cùng 202 và không có thư; mã của bé A không dùng cho bé B; PIN yếu không đốt mã.
- Tạo tài khoản: từng lỗi ở điểm 1 không để lại dòng nào; hai yêu cầu song song.
- Thêm email: cả ba nhánh ở điểm 3, trần gia đình khi chạy song song, phụ huynh vào lại bằng email không sinh hồ sơ trống.
- Giáo viên: trung tâm khác 404 hoặc `LOGIN_OTHER_CENTER`; có email bố mẹ thì 409; `audit_log` không chứa tên hay mật khẩu.
- `ModularityTests`, `FamilyIT`, `StudentAuthIT`, `ParentModeIT`, `ActivationIT` vẫn xanh.
- e2e điện thoại: phụ huynh tạo rồi bé vào ở trình duyệt khác; quên mật khẩu; tạo bằng mã thẻ; giáo viên đặt lại rồi bé đổi; thêm email bố mẹ.
