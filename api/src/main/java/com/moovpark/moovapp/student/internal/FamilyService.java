package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.crypto.PiiCipher;
import com.moovpark.moovapp.shared.crypto.TokenCodec;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.text.FreeTextPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Tài khoản gia đình (Nhóm 12, lát F): MỘT email phụ huynh, nhiều hồ sơ con. Mỗi con là một dòng {@code students} (tiến độ, XP, khoá học, thiết bị, Kim cương theo student_id nên code cũ không đổi);
 * gia đình chỉ gom hồ sơ sau một email đăng nhập (V117).
 *
 * <ul>
 *   <li>Đăng nhập OTP vào gia đình ({@link #ensureFamily}). Một con thì vào thẳng như trước; nhiều con thì chọn hồ sơ ở {@link #select} bằng phiên gia đình (cookie {@code moov_fs}).</li>
 *   <li>Đổi con: trong {@code family.pick_without_pin_minutes} phút sau OTP không cần PIN; sau đó phải nhập PIN phụ huynh của cả nhà ({@link ParentPinService#verifyFamilyPin}), nên con không tự đổi
 *   sang hồ sơ của anh chị em.</li>
 *   <li>Thêm, sửa, xoá con ở chế độ phụ huynh. Xoá là KHOÁ hồ sơ ({@code disabled_at}), không xoá dữ liệu: tiến độ, sổ Kim cương, chứng chỉ giữ nguyên. Hồ sơ chủ (giữ PIN) không xoá được.</li>
 *   <li>Tên con mã hoá AES-GCM, chỉ trả cho chính gia đình; không đi tới giáo viên, AI hay nhật ký.</li>
 * </ul>
 */
@Service
class FamilyService {

    private static final Logger log = LoggerFactory.getLogger(FamilyService.class);

    static final String NAME_CONTEXT = "students.display_name";
    /** Bộ hình đại diện chọn sẵn (không ảnh tải lên: con không đưa ảnh người thật vào hồ sơ). Web có bản sao ở {@code features/student/ui/family/avatars.ts}. */
    static final Set<String> AVATARS = Set.of("fox", "owl", "cat", "dog", "panda", "lion", "koala", "frog", "bear", "robot", "bunny", "penguin");

    record Child(UUID id, String name, String avatar, boolean owner) {
    }

    /** @param pinRequired đổi con lúc này phải nhập PIN (đã quá cửa sổ sau OTP) */
    record Profiles(List<Child> children, boolean pinRequired) {
    }

    private record Verified(UUID familyId, Instant verifiedAt) {
    }

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final PiiCipher pii;
    private final PlatformSettings settings;
    private final StudentJwt jwt;
    private final StudentSessions sessions;
    private final DeviceService devices;
    private final ParentPinService pins;
    private final StudentAccounts accounts;
    private final OtpService otp;

    private final ChildLogins logins;

    FamilyService(JdbcClient jdbc, TransactionTemplate tx, PiiCipher pii, PlatformSettings settings, StudentJwt jwt, StudentSessions sessions, DeviceService devices,
                  ParentPinService pins, StudentAccounts accounts, OtpService otp, ChildLogins logins) {
        this.logins = logins;
        this.otp = otp;
        this.jdbc = jdbc;
        this.tx = tx;
        this.pii = pii;
        this.settings = settings;
        this.jwt = jwt;
        this.sessions = sessions;
        this.devices = devices;
        this.pins = pins;
        this.accounts = accounts;
    }

    // ── Đăng nhập ─────────────────────────────────────────────────────────────

    /**
     * Gia đình của hồ sơ có email, tạo nếu chưa có (tài khoản mới sau V117; tài khoản cũ đã được V117 gom sẵn). Hai OTP cùng lúc cho một email mới chỉ ra MỘT gia đình
     * (UNIQUE theo email, {@code ON CONFLICT DO NOTHING} rồi đọc lại).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    UUID ensureFamily(UUID studentId) {
        Optional<UUID> existing = familyOf(studentId);
        if (existing.isPresent()) {
            return existing.get();
        }
        jdbc.sql("""
                        INSERT INTO family_accounts (email_enc, email_idx, locale, owner_student_id)
                        SELECT email_enc, email_idx, locale, id FROM students WHERE id = :id AND email_idx IS NOT NULL
                        ON CONFLICT (email_idx) DO NOTHING""").param("id", studentId).update();
        jdbc.sql("UPDATE students s SET family_id = f.id FROM family_accounts f WHERE s.id = :id AND s.family_id IS NULL AND f.email_idx = s.email_idx")
                .param("id", studentId).update();
        return familyOf(studentId).orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "NO_EMAIL", "Tài khoản chưa có email."));
    }

    /** Phiên gia đình mới sau OTP; token mờ, DB chỉ giữ SHA-256. Trả token thô để đặt cookie. */
    @Transactional(propagation = Propagation.MANDATORY)
    String startSession(UUID familyId) {
        String token = TokenCodec.newRawToken();
        jdbc.sql("""
                        INSERT INTO family_sessions (family_id, token_hash, expires_at)
                        VALUES (:family, :hash, now() + make_interval(days => :days))""")
                .param("family", familyId).param("hash", TokenCodec.hash(token)).param("days", settings.getInt("family.session_days")).update();
        return token;
    }

    Duration sessionTtl() {
        return Duration.ofDays(settings.getInt("family.session_days"));
    }

    @Transactional(readOnly = true)
    Profiles profiles(String rawToken) {
        Verified session = verified(rawToken);
        return new Profiles(children(session.familyId()), pinRequired(session));
    }

    /**
     * Cấp phiên học cho một hồ sơ con của gia đình đang đăng nhập.
     *
     * @param pin PIN phụ huynh; bắt buộc khi đã quá cửa sổ sau OTP
     * @throws ApiException 401 {@code FAMILY_SESSION_INVALID}; 404 {@code PROFILE_NOT_FOUND} (con của gia đình khác hay đã khoá); 403 {@code PIN_REQUIRED}; các lỗi PIN của {@link ParentPinService#verifyFamilyPin}
     */
    StudentAuthService.Login select(String rawToken, UUID childId, String pin, Optional<UUID> deviceUid, String userAgent, String clientIp) {
        Verified session = tx.execute(status -> verified(rawToken));
        boolean belongs = jdbc.sql("SELECT EXISTS (SELECT 1 FROM students WHERE id = :id AND family_id = :family AND disabled_at IS NULL)")
                .param("id", childId).param("family", session.familyId()).query(Boolean.class).single();
        if (!belongs) {
            throw new ApiException(HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "Không tìm thấy hồ sơ này.");
        }
        if (pinRequired(session)) {
            if (pin == null || pin.isBlank()) {
                throw new ApiException(HttpStatus.FORBIDDEN, "PIN_REQUIRED", "Hãy nhập PIN phụ huynh để đổi hồ sơ.");
            }
            try {
                pins.verifyFamilyPin(session.familyId(), pin, clientIp);
            } catch (ApiException e) {
                if ("PIN_INVALID".equals(e.code())) {
                    burn(rawToken);
                }
                throw e;
            }
            // PIN đúng: bỏ các lần sai đã tính cho phiên này.
            jdbc.sql("UPDATE family_sessions SET pin_failures = 0 WHERE token_hash = :hash").param("hash", TokenCodec.hash(rawToken)).update();
        }
        UUID uid = deviceUid.orElseGet(UUID::randomUUID);
        return tx.execute(status -> {
            StudentAccounts.Account account = accounts.require(childId);
            if (account.disabled()) {
                throw new ApiException(HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "Không tìm thấy hồ sơ này.");
            }
            Optional<UUID> deviceId = devices.register(childId, uid, userAgent);
            return new StudentAuthService.Login(account, jwt.issueAccessToken(childId), sessions.issueNewFamily(childId), uid, deviceId, null, null);
        });
    }

    /**
     * Một lần nhập sai PIN qua phiên này; đủ {@code parent.pin_lock_failures} lần thì thu hồi phiên (phải OTP lại). Bộ đếm PIN của cả nhà vẫn chặn đoán mò chung, còn ở đây là để một cookie cũ hay bị
     * chép không đốt hết ngân sách PIN của gia đình (khoá mọi anh chị em cho tới khi phụ huynh đặt lại PIN).
     */
    private void burn(String rawToken) {
        jdbc.sql("""
                        UPDATE family_sessions SET pin_failures = pin_failures + 1,
                               revoked_at = CASE WHEN pin_failures + 1 >= :max THEN now() ELSE revoked_at END
                         WHERE token_hash = :hash AND revoked_at IS NULL""")
                .param("max", settings.getInt("parent.pin_lock_failures")).param("hash", TokenCodec.hash(rawToken)).update();
    }

    /** "Máy riêng của con": thu hồi phiên gia đình của máy này, nên con không tự đổi sang hồ sơ khác (chỉ vào lại bằng OTP của phụ huynh). */
    @Transactional
    void leave(String rawToken) {
        jdbc.sql("UPDATE family_sessions SET revoked_at = now() WHERE token_hash = :hash AND revoked_at IS NULL").param("hash", TokenCodec.hash(rawToken)).update();
    }

    // ── Chế độ phụ huynh: quản lý hồ sơ con ───────────────────────────────────

    @Transactional(readOnly = true)
    List<Child> childrenOf(UUID studentId) {
        return familyOf(studentId).map(this::children).orElseGet(() -> List.of());
    }

    /**
     * Thêm một hồ sơ con. Khoá dòng gia đình TRƯỚC khi đếm (hai lần thêm song song không vượt trần {@code family.max_children}). Hồ sơ mới không có email hay SĐT riêng.
     *
     * @throws ApiException 400 {@code CHILD_NAME_INVALID}, {@code AVATAR_INVALID}; 409 {@code FAMILY_FULL}
     */
    @Transactional
    Child add(UUID studentId, String rawName, String avatar) {
        UUID familyId = familyOf(studentId).orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "NO_FAMILY", "Tài khoản chưa có gia đình."));
        String name = cleanName(rawName);
        String picked = cleanAvatar(avatar);
        String locale = jdbc.sql("SELECT locale FROM family_accounts WHERE id = :id FOR UPDATE").param("id", familyId).query(String.class).single();
        int max = settings.getInt("family.max_children");
        int count = jdbc.sql("SELECT count(*) FROM students WHERE family_id = :family AND disabled_at IS NULL").param("family", familyId).query(Integer.class).single();
        if (count >= max) {
            throw new ApiException(HttpStatus.CONFLICT, "FAMILY_FULL", "Mỗi gia đình tối đa " + max + " hồ sơ con.");
        }
        UUID id = jdbc.sql("INSERT INTO students (family_id, locale, display_name_enc, avatar) VALUES (:family, :locale, :name, :avatar) RETURNING id")
                .param("family", familyId).param("locale", locale).param("name", pii.encrypt(NAME_CONTEXT, name)).param("avatar", picked).query(UUID.class).single();
        return new Child(id, name, picked, false);
    }

    /** Sửa tên và hình đại diện của một hồ sơ trong gia đình (kể cả hồ sơ của chính em đang đăng nhập). */
    @Transactional
    Child update(UUID studentId, UUID childId, String rawName, String avatar) {
        UUID familyId = familyOf(studentId).orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "NO_FAMILY", "Tài khoản chưa có gia đình."));
        String name = cleanName(rawName);
        String picked = cleanAvatar(avatar);
        int updated = jdbc.sql("UPDATE students SET display_name_enc = :name, avatar = :avatar, updated_at = now() WHERE id = :id AND family_id = :family AND disabled_at IS NULL")
                .param("name", pii.encrypt(NAME_CONTEXT, name)).param("avatar", picked).param("id", childId).param("family", familyId).update();
        if (updated == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "Không tìm thấy hồ sơ này.");
        }
        boolean owner = jdbc.sql("SELECT owner_student_id = :id FROM family_accounts WHERE id = :family").param("id", childId).param("family", familyId).query(Boolean.class).single();
        return new Child(childId, name, picked, owner);
    }

    /**
     * Khoá một hồ sơ con (không xoá dữ liệu). Không khoá được hồ sơ chủ (giữ PIN của cả nhà) và hồ sơ của chính em đang đăng nhập (phụ huynh đổi sang hồ sơ khác trước).
     *
     * @throws ApiException 404 {@code PROFILE_NOT_FOUND}; 409 {@code PROFILE_PROTECTED}
     */
    @Transactional
    void remove(UUID studentId, UUID childId) {
        UUID familyId = familyOf(studentId).orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "NO_FAMILY", "Tài khoản chưa có gia đình."));
        jdbc.sql("SELECT 1 FROM family_accounts WHERE id = :id FOR UPDATE").param("id", familyId).query(Integer.class).single();
        UUID owner = jdbc.sql("SELECT owner_student_id FROM family_accounts WHERE id = :id").param("id", familyId).query(UUID.class).single();
        if (childId.equals(owner) || childId.equals(studentId)) {
            throw new ApiException(HttpStatus.CONFLICT, "PROFILE_PROTECTED", "Không khoá được hồ sơ chính của gia đình hay hồ sơ đang dùng.");
        }
        // Khoá dòng học sinh trước khi đụng dòng token, cùng thứ tự với làm mới phiên (StudentSessions.rotate). Lọc theo gia đình: id nhà khác không bị khoá.
        jdbc.sql("SELECT id FROM students WHERE id = :id AND family_id = :family FOR UPDATE").param("id", childId).param("family", familyId).query(UUID.class).optional();
        int updated = jdbc.sql("UPDATE students SET disabled_at = now(), updated_at = now() WHERE id = :id AND family_id = :family AND disabled_at IS NULL")
                .param("id", childId).param("family", familyId).update();
        if (updated == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "Không tìm thấy hồ sơ này.");
        }
        // Phiên đang mở của hồ sơ bị khoá chết ngay (không đợi hết hạn access token).
        jdbc.sql("UPDATE student_refresh_tokens SET revoked_at = now() WHERE student_id = :id AND revoked_at IS NULL").param("id", childId).update();
        jdbc.sql("UPDATE parent_mode_sessions SET revoked_at = now() WHERE student_id = :id AND revoked_at IS NULL").param("id", childId).update();
        // Hồ sơ đã khoá không đăng nhập được nữa: trả lại tên đăng nhập (Nhóm 19).
        logins.remove(childId);
    }

    // ── Gắn tài khoản có sẵn (F5) ─────────────────────────────────────────────

    /**
     * Gửi mã gắn gia đình tới CẢ HAI email: email của gia đình này và email của tài khoản muốn gắn. Không nói tài khoản kia có tồn tại hay không (cùng 202; thư tới địa chỉ lạ chỉ là một OTP có hạn
     * mức theo email và IP); việc kiểm tra điều kiện làm ở {@link #attach}, sau khi người gọi chứng minh được cả hai hộp thư.
     *
     * @throws ApiException 400 {@code ATTACH_SAME_EMAIL}; 409 {@code NO_EMAIL}
     */
    OtpService.Sent requestAttach(UUID studentId, String otherEmail, String locale, String clientIp) {
        Identifier other = Identifier.parseEmail(otherEmail).orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IDENTIFIER", "Email không hợp lệ."));
        Identifier own = accounts.emailOf(studentId).orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "NO_EMAIL", "Tài khoản chưa có email."));
        if (own.value().equals(other.value())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ATTACH_SAME_EMAIL", "Đây là email của chính gia đình này.");
        }
        OtpService.Sent sent = otp.request(OtpService.Purpose.FAMILY_ATTACH, own, locale, clientIp);
        otp.request(OtpService.Purpose.FAMILY_ATTACH, other, locale, clientIp);
        return sent;
    }

    /**
     * Gắn tài khoản có sẵn (một hồ sơ, đăng nhập bằng email riêng) vào gia đình của {@code studentId}: cần mã OTP của CẢ HAI email. Chỉ gắn, KHÔNG gộp tiến độ: hồ sơ đó giữ nguyên mọi thứ của nó,
     * chỉ đổi gia đình. Sau đó email của nó cũng đăng nhập vào gia đình này (và thấy cả các hồ sơ con khác) vì người giữ email đó đã đồng ý bằng mã OTP; PIN cũ của gia đình đó không còn dùng,
     * cả nhà dùng PIN của gia đình mới. Chỉ gắn được tài khoản còn là gia đình MỘT hồ sơ (không gộp hai gia đình nhiều con).
     *
     * @throws ApiException 400 {@code OTP_*}; 404 {@code ATTACH_NOT_POSSIBLE} (không có tài khoản, hay đã khoá); 409 {@code ALREADY_IN_FAMILY}, {@code FAMILY_HAS_CHILDREN}, {@code FAMILY_FULL}
     */
    FamilyService.Child attach(UUID studentId, String otherEmail, String codeOwn, String codeOther, String clientIp) {
        Identifier other = Identifier.parseEmail(otherEmail).orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IDENTIFIER", "Email không hợp lệ."));
        Identifier own = accounts.emailOf(studentId).orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "NO_EMAIL", "Tài khoản chưa có email."));
        otp.verify(OtpService.Purpose.FAMILY_ATTACH, own, codeOwn, clientIp);
        otp.verify(OtpService.Purpose.FAMILY_ATTACH, other, codeOther, clientIp);
        String otherIdx = accounts.index(other);
        return tx.execute(status -> {
            UUID target = familyOf(studentId).orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "NO_FAMILY", "Tài khoản chưa có gia đình."));
            UUID sibling = jdbc.sql("SELECT id FROM students WHERE email_idx = :idx AND disabled_at IS NULL").param("idx", otherIdx).query(UUID.class).optional()
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ATTACH_NOT_POSSIBLE", "Không gắn được tài khoản này."));
            UUID source = ensureFamily(sibling);
            if (source.equals(target)) {
                throw new ApiException(HttpStatus.CONFLICT, "ALREADY_IN_FAMILY", "Tài khoản này đã ở trong gia đình.");
            }
            // Khoá hai dòng gia đình theo thứ tự id (không có hai lần gắn khoá ngược nhau), rồi mới đếm.
            List<UUID> order = target.compareTo(source) < 0 ? List.of(target, source) : List.of(source, target);
            for (UUID id : order) {
                jdbc.sql("SELECT 1 FROM family_accounts WHERE id = :id FOR UPDATE").param("id", id).query(Integer.class).single();
            }
            int inSource = jdbc.sql("SELECT count(*) FROM students WHERE family_id = :f AND disabled_at IS NULL").param("f", source).query(Integer.class).single();
            if (inSource != 1) {
                throw new ApiException(HttpStatus.CONFLICT, "FAMILY_HAS_CHILDREN", "Tài khoản này đã có nhiều hồ sơ con nên không gắn được.");
            }
            int max = settings.getInt("family.max_children");
            int count = jdbc.sql("SELECT count(*) FROM students WHERE family_id = :f AND disabled_at IS NULL").param("f", target).query(Integer.class).single();
            if (count >= max) {
                throw new ApiException(HttpStatus.CONFLICT, "FAMILY_FULL", "Mỗi gia đình tối đa " + max + " hồ sơ con.");
            }
            jdbc.sql("UPDATE students SET family_id = :target, updated_at = now() WHERE id = :id").param("target", target).param("id", sibling).update();
            jdbc.sql("DELETE FROM family_sessions WHERE family_id = :f").param("f", source).update();
            jdbc.sql("DELETE FROM family_accounts WHERE id = :f").param("f", source).update();
            // Phiên phụ huynh của hồ sơ vừa gắn hết hiệu lực: nó phải mở khoá lại bằng PIN của gia đình mới.
            jdbc.sql("UPDATE parent_mode_sessions SET revoked_at = now() WHERE student_id = :id AND revoked_at IS NULL").param("id", sibling).update();
            return childOf(sibling);
        });
    }

    private Child childOf(UUID id) {
        return jdbc.sql("""
                        SELECT s.id, s.display_name_enc, s.avatar, (s.id = f.owner_student_id) AS owner
                          FROM students s JOIN family_accounts f ON f.id = s.family_id WHERE s.id = :id""")
                .param("id", id).query((rs, i) -> new Child(id, decrypt(id, rs.getBytes("display_name_enc")), rs.getString("avatar"), rs.getBoolean("owner"))).single();
    }

    // ── Giúp việc ─────────────────────────────────────────────────────────────

    Optional<UUID> familyOf(UUID studentId) {
        return jdbc.sql("SELECT family_id FROM students WHERE id = :id").param("id", studentId).query((rs, i) -> Optional.ofNullable(rs.getObject("family_id", UUID.class))).optional()
                .flatMap(x -> x);
    }

    private List<Child> children(UUID familyId) {
        return jdbc.sql("""
                        SELECT s.id, s.display_name_enc, s.avatar, (s.id = f.owner_student_id) AS owner
                          FROM students s JOIN family_accounts f ON f.id = s.family_id
                         WHERE s.family_id = :family AND s.disabled_at IS NULL
                         ORDER BY s.created_at, s.id""")
                .param("family", familyId)
                .query((rs, i) -> new Child(rs.getObject("id", UUID.class), decrypt(rs.getObject("id", UUID.class), rs.getBytes("display_name_enc")), rs.getString("avatar"), rs.getBoolean("owner")))
                .list();
    }

    private String decrypt(UUID id, byte[] enc) {
        if (enc == null) {
            return null;
        }
        try {
            return pii.decrypt(NAME_CONTEXT, enc);
        } catch (RuntimeException e) {
            // Tên hỏng (sai khoá sau khi khôi phục DB) không làm hỏng cả danh sách: hồ sơ đó hiện không tên. Không ghi nguyên nhân (có thể chứa dữ liệu).
            log.warn("Không giải mã được tên hồ sơ {}, bỏ qua", id);
            return null;
        }
    }

    private Verified verified(String rawToken) {
        return jdbc.sql("""
                        SELECT family_id, verified_at FROM family_sessions
                         WHERE token_hash = :hash AND revoked_at IS NULL AND expires_at > now()""")
                .param("hash", TokenCodec.hash(rawToken))
                .query((rs, i) -> new Verified(rs.getObject("family_id", UUID.class), rs.getObject("verified_at", OffsetDateTime.class).toInstant())).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "FAMILY_SESSION_INVALID", "Hãy đăng nhập lại bằng email."));
    }

    private boolean pinRequired(Verified session) {
        return session.verifiedAt().plus(Duration.ofMinutes(settings.getInt("family.pick_without_pin_minutes"))).isBefore(Instant.now());
    }

    private static String cleanName(String raw) {
        String name = FreeTextPolicy.accept(raw, 2, 30);
        if (name == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "CHILD_NAME_INVALID", "Tên con từ 2 đến 30 ký tự, không có đường dẫn hay số điện thoại.");
        }
        return name;
    }

    private static String cleanAvatar(String avatar) {
        if (avatar == null || !AVATARS.contains(avatar)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "AVATAR_INVALID", "Hình đại diện không hợp lệ.");
        }
        return avatar;
    }
}
