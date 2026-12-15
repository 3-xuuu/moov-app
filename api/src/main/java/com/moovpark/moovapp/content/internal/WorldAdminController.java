package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.content.internal.world.WorldArtProcessor;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.UploadedFile;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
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
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * Soạn thế giới riêng của trung tâm (Nhóm 9, W3). TEACHER làm được hết (giáo viên là người soạn bài, như Studio); trung tâm lấy từ host. Phía học sinh đọc ở
 * {@code learning.CenterWorldController}. Tên lớp khác tên bên học sinh vì Spring đặt tên bean theo tên đơn giản của lớp.
 */
@RestController
@RequestMapping("/api/admin/worlds")
class WorldAdminController {

    private static final String UPLOADS_PER_HOUR = "world.uploads_per_hour";

    private final CenterAccess access;
    private final WorldAdminService service;
    private final RateLimiter limiter;
    private final PlatformSettings settings;

    WorldAdminController(CenterAccess access, WorldAdminService service, RateLimiter limiter, PlatformSettings settings) {
        this.access = access;
        this.service = service;
        this.limiter = limiter;
        this.settings = settings;
    }

    record WorldCreateRequest(@NotBlank @Size(max = 20) String baseWorld, @NotBlank @Size(max = 200) String name, @jakarta.validation.constraints.Pattern(regexp = "rooms|trail") String kind, @jakarta.validation.constraints.Pattern(regexp = "v|h") String dir) {
    }

    /**
     * @param version {@code draftVersion} client đang giữ
     * @param name    null là giữ tên
     * @param scene   cảnh ở dạng tham chiếu; server dựng lại từ các trường đã kiểm
     */
    record WorldDraftRequest(@NotNull @Min(1) Integer version, @Size(max = 200) String name, @NotNull JsonNode scene) {
    }

    @GetMapping("/templates")
    List<WorldAdminService.WorldTemplate> templates() {
        access.require(CenterRole.TEACHER);
        return service.templates();
    }

    @GetMapping
    List<WorldAdminService.WorldSummary> list() {
        return service.list(access.require(CenterRole.TEACHER).centerId());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    WorldAdminService.WorldDetail create(@Valid @RequestBody WorldCreateRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return service.create(context.centerId(), context.staffId(), request.baseWorld(), request.name(), "trail".equals(request.kind()), "h".equals(request.dir()));
    }

    @PostMapping("/{id}/duplicate")
    @ResponseStatus(HttpStatus.CREATED)
    WorldAdminService.WorldDetail duplicate(@PathVariable UUID id) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return service.duplicate(context.centerId(), context.staffId(), id);
    }

    @GetMapping("/{id}")
    WorldAdminService.WorldDetail get(@PathVariable UUID id) {
        return service.get(access.require(CenterRole.TEACHER).centerId(), id);
    }

    @PutMapping("/{id}/draft")
    WorldAdminService.WorldDetail saveDraft(@PathVariable UUID id, @Valid @RequestBody WorldDraftRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return service.saveDraft(context.centerId(), id, request.version(), request.name(), request.scene());
    }

    @PostMapping("/{id}/publish")
    WorldAdminService.WorldDetail publish(@PathVariable UUID id) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return service.publish(context.centerId(), context.staffId(), id);
    }

    /** Lưu trữ (không xoá hẳn). 409 {@code WORLD_IN_USE} khi còn khoá dùng. */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void archive(@PathVariable UUID id) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        service.archive(context.centerId(), context.staffId(), id);
    }

    @GetMapping("/assets")
    List<WorldAdminService.WorldAsset> assets(@org.springframework.web.bind.annotation.RequestParam(required = false) @Pattern(regexp = "ROOM|STICKER|TILE") String kind) {
        return service.assets(access.require(CenterRole.TEACHER).centerId(), kind);
    }

    /**
     * Tải ảnh phòng ({@code room}) hay đồ vật ({@code sticker}). Luật multipart của AGENTS.md: không khai {@code @RequestParam}, lấy file SAU quyền và hạn mức, đo kích thước trước khi {@code getBytes}.
     * Caddy cho phép thân tới 5 MB ở đường dẫn này (ảnh phòng tối đa 4 MB).
     */
    @PostMapping("/assets/{kind}")
    @ResponseStatus(HttpStatus.CREATED)
    WorldAdminService.WorldAsset upload(@PathVariable String kind, HttpServletRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        String assetKind = switch (kind) {
            case "room" -> "ROOM";
            case "sticker" -> "STICKER";
            case "tile" -> "TILE";
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Loại ảnh phải là room, sticker hoặc tile.");
        };
        limiter.check(RateLimiter.key("world-asset:center", context.centerId().toString()), settings.getInt(UPLOADS_PER_HOUR), Duration.ofHours(1));
        MultipartFile file = UploadedFile.require(request, "file");
        int max = switch (assetKind) {
            case "ROOM" -> WorldArtProcessor.ROOM_MAX_BYTES;
            case "TILE" -> WorldArtProcessor.TILE_MAX_BYTES;
            default -> WorldArtProcessor.STICKER_MAX_BYTES;
        };
        if (file.getSize() > max) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "IMAGE_TOO_LARGE", "Ảnh tối đa " + max / (1024 * 1024) + " MB.");
        }
        try {
            // Hướng của ảnh tile đọc tay từ query (`?dir=h`): endpoint multipart không được khai @RequestParam (xem AGENTS.md).
            boolean horizontal = "TILE".equals(assetKind) && request.getQueryString() != null && java.util.Arrays.asList(request.getQueryString().split("&")).contains("dir=h");
            return service.upload(context.centerId(), context.staffId(), assetKind, file.getBytes(), horizontal);
        } catch (IOException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IMAGE", "Không đọc được ảnh tải lên.");
        }
    }
}
