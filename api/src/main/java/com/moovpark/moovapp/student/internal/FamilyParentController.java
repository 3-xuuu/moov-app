package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.shared.text.UiLanguages;
import com.moovpark.moovapp.shared.web.ClientIp;
import com.moovpark.moovapp.student.ParentMode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Hồ sơ con của gia đình ở chế độ phụ huynh (Nhóm 12, lát F): xem, thêm, sửa, khoá. Cả bốn đều đòi đã mở khoá bằng PIN ({@link ParentMode#requireUnlocked}); gia đình lấy từ HỒ SƠ ĐANG ĐĂNG NHẬP,
 * không từ id trong đường dẫn hay body, nên không đụng được hồ sơ của gia đình khác (id lạ là 404).
 */
@RestController
@RequestMapping("/api/student/parent/family")
class FamilyParentController {

    private final ParentMode parentMode;
    private final FamilyService families;
    private final ClientIp clientIp;

    private final ChildLogins logins;
    private final ChildPasswordService passwords;

    FamilyParentController(ParentMode parentMode, FamilyService families, ClientIp clientIp, ChildLogins logins, ChildPasswordService passwords) {
        this.logins = logins;
        this.passwords = passwords;
        this.parentMode = parentMode;
        this.families = families;
        this.clientIp = clientIp;
    }

    /** @param username null nếu hồ sơ chưa bật đăng nhập bằng tên (Nhóm 19) */
    record Child(UUID id, String name, String avatar, boolean owner, boolean current, String username) {
    }

    /** @param password trống nghĩa là chỉ đổi tên (hồ sơ đã bật đăng nhập bằng tên) */
    record ChildLoginRequest(@NotBlank @Size(max = 64) String username, @Size(max = 32) String password) {
    }

    record ChildRequest(@NotBlank @Size(max = 60) String name, @NotBlank @Size(max = 24) String avatar) {
    }

    record AttachRequest(@NotBlank @Size(max = 254) String email, @Pattern(regexp = UiLanguages.PATTERN) String locale) {
    }

    record AttachConfirm(@NotBlank @Size(max = 254) String email, @NotBlank @Pattern(regexp = "[0-9]{6}") String codeOwn, @NotBlank @Pattern(regexp = "[0-9]{6}") String codeOther) {
    }

    @GetMapping
    List<Child> list(HttpServletRequest http) {
        UUID me = parentMode.requireUnlocked(http);
        List<FamilyService.Child> children = families.childrenOf(me);
        Map<UUID, String> usernames = logins.usernames(children.stream().map(FamilyService.Child::id).toList());
        return children.stream().map(c -> view(c, me, usernames.get(c.id()))).toList();
    }

    @PostMapping("/children")
    @ResponseStatus(HttpStatus.CREATED)
    Child add(@Valid @RequestBody ChildRequest request, HttpServletRequest http) {
        UUID me = parentMode.requireUnlocked(http);
        return view(families.add(me, request.name(), request.avatar()), me);
    }

    /** Bước 1 gắn tài khoản có sẵn: gửi mã OTP tới email của gia đình VÀ email tài khoản kia. Luôn 202 nếu hợp lệ. */
    @PostMapping("/attach/otp")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void attachOtp(@Valid @RequestBody AttachRequest request, HttpServletRequest http) {
        UUID me = parentMode.requireUnlocked(http);
        families.requestAttach(me, request.email(), request.locale() == null ? "vi" : request.locale(), clientIp.of(http));
    }

    /** Bước 2: nhập hai mã để gắn. Trả hồ sơ vừa gắn. */
    @PostMapping("/attach")
    Child attach(@Valid @RequestBody AttachConfirm request, HttpServletRequest http) {
        UUID me = parentMode.requireUnlocked(http);
        return view(families.attach(me, request.email(), request.codeOwn(), request.codeOther(), clientIp.of(http)), me);
    }

    @PutMapping("/children/{id}")
    Child update(@PathVariable UUID id, @Valid @RequestBody ChildRequest request, HttpServletRequest http) {
        UUID me = parentMode.requireUnlocked(http);
        return view(families.update(me, id, request.name(), request.avatar()), me);
    }

    @DeleteMapping("/children/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(@PathVariable UUID id, HttpServletRequest http) {
        families.remove(parentMode.requireUnlocked(http), id);
    }

    /** Bật hay sửa đăng nhập bằng tên cho một con (Nhóm 19). */
    @PutMapping("/children/{id}/login")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setLogin(@PathVariable UUID id, @Valid @RequestBody ChildLoginRequest request, HttpServletRequest http, HttpServletResponse response) {
        passwords.setByParent(parentMode.requireUnlocked(http), id, request.username(), request.password(), clientIp.of(http), http, response);
    }

    @DeleteMapping("/children/{id}/login")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeLogin(@PathVariable UUID id, HttpServletRequest http, HttpServletResponse response) {
        passwords.disableByParent(parentMode.requireUnlocked(http), id, http, response);
    }

    private Child view(FamilyService.Child c, UUID me) {
        return view(c, me, logins.usernameOf(c.id()).orElse(null));
    }

    private static Child view(FamilyService.Child c, UUID me, String username) {
        return new Child(c.id(), c.name(), c.avatar(), c.owner(), c.id().equals(me), username);
    }
}
