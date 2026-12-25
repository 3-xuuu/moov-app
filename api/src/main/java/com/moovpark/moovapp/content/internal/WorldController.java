package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.platform.ImageLimits;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.security.CurrentStaff;
import com.moovpark.moovapp.shared.web.UploadedFile;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Duration;
import java.util.List;

/** API B20: Moov admin quản lý, còn app và web chỉ đọc thế giới đang hiện. */
@RestController
class WorldController {
    private final WorldService worlds;
    private final CurrentStaff staff;

    private final ImageLimits imageLimits;

    WorldController(WorldService worlds, CurrentStaff staff, ImageLimits imageLimits) {
        this.worlds = worlds;
        this.staff = staff;
        this.imageLimits = imageLimits;
    }

    record CreateRequest(@NotBlank @Pattern(regexp = "[a-z][a-z0-9-]{1,19}") String slug, @NotBlank @Size(max = 100) String nameVi,
                         @NotBlank @Size(max = 100) String nameEn, @Size(max = 2000) String descriptionVi, @Size(max = 2000) String descriptionEn,
                         @Min(0) @Max(10000) Integer position) { }
    record UpdateRequest(@Size(max = 100) String nameVi, @Size(max = 100) String nameEn, @Size(max = 2000) String descriptionVi,
                         @Size(max = 2000) String descriptionEn, Boolean active, @Min(0) @Max(10000) Integer position) { }

    @GetMapping("/api/public/worlds")
    ResponseEntity<List<WorldService.World>> publicList() {
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofSeconds(60)).cachePublic()).body(worlds.list(true));
    }

    @GetMapping("/api/moov-admin/worlds")
    List<WorldService.World> list() { return worlds.list(false); }

    @PostMapping("/api/moov-admin/worlds")
    @ResponseStatus(HttpStatus.CREATED)
    WorldService.World create(@Valid @RequestBody CreateRequest request) {
        return worlds.create(request.slug(), request.nameVi().trim(), request.nameEn().trim(), blank(request.descriptionVi()), blank(request.descriptionEn()), request.position() == null ? 0 : request.position(), staff.requireId());
    }

    @PatchMapping("/api/moov-admin/worlds/{slug}")
    WorldService.World update(@PathVariable String slug, @Valid @RequestBody UpdateRequest request) {
        return worlds.update(slug, trim(request.nameVi()), trim(request.nameEn()), trim(request.descriptionVi()), trim(request.descriptionEn()), request.active(), request.position(), staff.requireId());
    }

    @PostMapping("/api/moov-admin/worlds/{slug}/images/{kind}")
    WorldService.World upload(@PathVariable String slug, @PathVariable String kind, HttpServletRequest request) {
        MultipartFile file = UploadedFile.require(request, "file");
        imageLimits.check(ImageLimits.Kind.WORLD, file.getSize());
        try { return worlds.replaceImage(slug, kind, file.getBytes(), staff.requireId()); }
        catch (IOException e) { throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IMAGE", "Không đọc được ảnh tải lên."); }
    }

    private static String trim(String value) { return value == null ? null : value.trim(); }
    private static String blank(String value) { return value == null ? "" : value.trim(); }
}
