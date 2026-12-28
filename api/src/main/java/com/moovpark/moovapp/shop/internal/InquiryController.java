package com.moovpark.moovapp.shop.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.shared.security.CurrentStaff;
import com.moovpark.moovapp.shared.web.ClientIp;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Đăng ký tư vấn từ trang giới thiệu khoá. Phía phụ huynh: công khai, trung tâm theo SLUG trong đường dẫn (trang ở app.moovpark.com).
 * Phía trung tâm: chỉ OWNER (dữ liệu của trẻ em), trung tâm lấy từ host.
 */
@RestController
class InquiryController {

    private final InquiryService inquiries;
    private final CenterAccess access;
    private final CurrentStaff currentStaff;
    private final ClientIp clientIp;

    InquiryController(InquiryService inquiries, CenterAccess access, CurrentStaff currentStaff, ClientIp clientIp) {
        this.inquiries = inquiries;
        this.access = access;
        this.currentStaff = currentStaff;
        this.clientIp = clientIp;
    }

    record ShopInquiryRequest(@NotBlank @Size(max = 40) String courseKey, @NotBlank @Size(max = 12) String kind, @NotBlank @Size(max = 120) String parentName,
                              @Size(max = 24) String phone, @Size(max = 320) String email, @Size(max = 60) String childName, @Min(1) @Max(99) int childAge,
                              @Size(max = 8) String country, @Size(max = 8) String locale) {
    }

    record ShopInquiryStatusRequest(@NotBlank @Size(max = 12) String status) {
    }

    /** Trả 204 không kèm gì: không lộ số điện thoại, email đã gửi trước đó hay trạng thái của chúng. */
    @PostMapping("/api/public/shop/centers/{slug}/inquiries")
    ResponseEntity<Void> create(@PathVariable String slug, HttpServletRequest http, @Valid @RequestBody ShopInquiryRequest request) {
        inquiries.create(slug, new InquiryService.NewInquiry(request.courseKey(), request.kind(), request.parentName(), request.phone(),
                request.email(), request.childName(), request.childAge(), request.country(), request.locale()), clientIp.of(http));
        return ResponseEntity.status(HttpStatus.NO_CONTENT).cacheControl(CacheControl.noStore()).build();
    }

    @GetMapping("/api/admin/shop/inquiries")
    ResponseEntity<PageResponse<InquiryService.ShopInquiryView>> list(@RequestParam(required = false) String status, @RequestParam(required = false) Integer page,
                                                                  @RequestParam(required = false) Integer size) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(inquiries.list(context.centerId(), status, Paging.of(page, size)));
    }

    @PutMapping("/api/admin/shop/inquiries/{id}/status")
    ResponseEntity<Void> setStatus(@PathVariable UUID id, @Valid @RequestBody ShopInquiryStatusRequest request) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        inquiries.setStatus(context.centerId(), id, request.status(), currentStaff.requireId());
        return ResponseEntity.noContent().build();
    }
}
