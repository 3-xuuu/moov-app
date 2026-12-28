package com.moovpark.moovapp.center.internal;

import com.moovpark.moovapp.shared.text.UiLanguages;
import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.staff.CenterRole;
import com.moovpark.moovapp.staff.StaffMembers;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.Locale;
import java.util.UUID;

/**
 * Trang quản trị của trung tâm: tư cách của người đang đăng nhập, và chủ trung tâm quản lý giáo viên.
 * Trung tâm luôn lấy từ host ({@link CenterAccess}), không có center id trong đường dẫn hay body.
 */
@RestController
@RequestMapping("/api/admin")
class CenterTeamController {

    // Mời gửi email tới địa chỉ do người dùng nhập, mà ai cũng đăng ký trung tâm được: giới hạn chặt để một trung tâm
    // không thành máy gửi thư rác (theo trung tâm), và để không dồn thư vào một hộp thư (theo người nhận).

    private final CenterAccess access;
    private final StaffMembers members;
    private final RateLimiter limiter;
    private final PlatformSettings settings;
    private final CenterLookup centers;

    CenterTeamController(CenterAccess access, StaffMembers members, RateLimiter limiter, PlatformSettings settings, CenterLookup centers) {
        this.centers = centers;
        this.settings = settings;
        this.access = access;
        this.members = members;
        this.limiter = limiter;
    }

    /**
     * @param centerKind    {@code CENTER} hoặc {@code MOOV}: giao diện ẩn "Kho Moov" và hiện "Đưa vào kho" cho trung tâm MOOV
     * @param centerCountry nước thanh toán của trung tâm: nước bán mặc định của khoá mới (V160)
     */
    record AdminMe(String centerSlug, String centerName, CenterRole role, String centerKind, String centerCountry) {
    }

    record InviteTeacherRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(max = 120) String fullName,
            @Pattern(regexp = UiLanguages.PATTERN) String locale) {

        InviteTeacherRequest {
            email = email == null ? null : email.trim();
        }
    }

    /** Mọi thành viên đang hoạt động. Giao diện dùng để biết hiện chức năng nào. */
    @GetMapping("/me")
    AdminMe me() {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return new AdminMe(context.slug(), context.name(), context.role(), context.kind(), centers.billingCountry(context.centerId()).orElse(null));
    }

    @GetMapping("/members")
    PageResponse<StaffMembers.Member> list(@RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        return members.list(context.centerId(), Paging.of(page, size));
    }

    @PostMapping("/members")
    @ResponseStatus(HttpStatus.CREATED)
    StaffMembers.Member invite(@Valid @RequestBody InviteTeacherRequest request) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        // Tên người được mời hiện trong email gửi từ địa chỉ của Moov: kiểm trước các bộ đếm (lượt bị từ chối vì tên không tốn hạn mức).
        String fullName = CenterNamePolicy.requirePerson(request.fullName());
        limiter.check(RateLimiter.key("invite:center", context.centerId().toString()), settings.getInt("center.invites_per_center_per_hour"), Duration.ofHours(1));
        limiter.check(RateLimiter.key("invite:email", request.email().toLowerCase(Locale.ROOT)), settings.getInt("center.invites_per_recipient_per_day"), Duration.ofDays(1));
        return members.invite(context.centerId(), context.slug(), context.name(), context.staffId(),
                new StaffMembers.Invitation(request.email(), fullName, request.locale() == null ? "vi" : request.locale()));
    }

    @DeleteMapping("/members/{staffUserId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(@PathVariable UUID staffUserId) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        members.remove(context.centerId(), staffUserId, context.staffId());
    }
}
