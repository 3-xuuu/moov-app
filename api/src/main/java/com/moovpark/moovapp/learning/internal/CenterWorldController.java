package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.content.CenterWorlds;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.student.CurrentStudent;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Cảnh thế giới riêng của trung tâm cho bản đồ phòng của học sinh (Nhóm 9, W1). Chỉ cần đăng nhập, KHÔNG qua cổng "máy đang học" (xem bản đồ chưa phải là đang học). Trung tâm lấy từ HOST:
 * thế giới của trung tâm khác, chưa xuất bản hay đã lưu trữ đều là cùng một 404, nên không dò được id. App học so {@code version} (ở {@code CourseState.customWorld}) rồi mới tải lại.
 */
@RestController
@RequestMapping("/api/student/worlds")
class CenterWorldController {

    private final CurrentStudent student;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final CenterWorlds worlds;

    CenterWorldController(CurrentStudent student, CurrentTenant tenant, CenterLookup centers, CenterWorlds worlds) {
        this.student = student;
        this.tenant = tenant;
        this.centers = centers;
        this.worlds = worlds;
    }

    /** @param scene cảnh đã đổi ảnh ra đường dẫn: {@code rooms[{id, name?, art?{src, srcSm}, sky[3], objects[{id, src, x, y, w, motion, collectible?}], slots[[x, y]], chest[x, y]}]} */
    record WorldView(UUID id, int version, String name, String baseWorld, com.fasterxml.jackson.databind.JsonNode scene) {
    }

    /** If-None-Match theo RFC 9110: danh sách ngăn cách bằng dấu phẩy, tiền tố {@code W/} (so yếu) và {@code *}; proxy hay trình duyệt có thể gửi bất kỳ dạng nào. */
    static boolean matches(String ifNoneMatch, String etag) {
        if (ifNoneMatch == null || ifNoneMatch.isBlank()) {
            return false;
        }
        for (String candidate : ifNoneMatch.split(",")) {
            String c = candidate.strip();
            if (c.equals("*") || (c.startsWith("W/") ? c.substring(2) : c).equals(etag)) {
                return true;
            }
        }
        return false;
    }

    @GetMapping("/{id}")
    ResponseEntity<WorldView> get(@PathVariable UUID id, @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
        student.requireId();
        UUID centerId = centers.findBySlug(tenant.requireCenterSlug())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm.")).id();
        CenterWorlds.Summary summary = worlds.published(centerId, id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "WORLD_NOT_FOUND", "Không tìm thấy thế giới."));
        // Luôn hỏi lại nhưng có ETag theo (id, version): khi thế giới được xuất bản lại, trình duyệt không bao giờ đưa bản cũ ra sau khi trạng thái khoá đã báo version mới (cache theo thời gian
        // làm app ghi "đã có version mới" cho cảnh cũ). Bản không đổi thì 304, không tải lại cảnh.
        String etag = "\"" + summary.id() + "-" + summary.version() + "\"";
        if (matches(ifNoneMatch, etag)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(etag).cacheControl(CacheControl.noCache().cachePrivate()).build();
        }
        CenterWorlds.View view = worlds.view(centerId, id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "WORLD_NOT_FOUND", "Không tìm thấy thế giới."));
        // Phản hồi mang ETag của bản vừa đọc (`view.version()`), không phải bản đọc trước đó: xuất bản chen giữa hai câu SELECT thì ETag vẫn khớp nội dung.
        return ResponseEntity.ok().eTag("\"" + view.id() + "-" + view.version() + "\"").cacheControl(CacheControl.noCache().cachePrivate())
                .body(new WorldView(view.id(), view.version(), view.name(), view.baseWorld(), view.scene()));
    }
}
