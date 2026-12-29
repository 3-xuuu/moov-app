package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.shared.text.UiLanguages;
import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.shared.web.UploadedFile;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Thư viện media (plan mục 4.8). Giáo viên là người soạn bài nên TEACHER làm được cả upload và xoá.
 * Trung tâm luôn lấy từ host; id file trong đường dẫn thuộc trung tâm khác thì trả 404.
 */
@RestController
@RequestMapping("/api/admin/media")
class MediaController {

    private final CenterAccess access;
    private final MediaService media;
    private final RateLimiter limiter;
    private final PlatformSettings settings;

    /** @param shared true là chia sẻ vào kho ảnh chung; tên và thẻ để tìm (chỉ có nghĩa khi chia sẻ) */
    record ShareRequest(@NotNull Boolean shared, @Size(max = 120) String title, @Size(max = 10) List<@Size(max = 30) String> tags) {
    }

    MediaController(CenterAccess access, MediaService media, RateLimiter limiter, PlatformSettings settings) {
        this.access = access;
        this.media = media;
        this.limiter = limiter;
        this.settings = settings;
    }

    @GetMapping("/usage")
    MediaService.Usage usage() {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return media.usage(context.centerId());
    }

    /** @param kind {@code IMAGE}, {@code AUDIO}, {@code PROJECT} (dự án mẫu Sân khấu Khối) hoặc {@code JR_PROJECT} (Sân khấu Bé); bỏ trống là ảnh và audio. @param q tìm theo tên file (không phân biệt hoa thường và dấu) */
    @GetMapping
    PageResponse<MediaService.MediaView> list(@RequestParam(required = false) String kind, @RequestParam(required = false) String q, @RequestParam(required = false) Integer page,
                                              @RequestParam(required = false) Integer size) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        if (kind != null && !MediaSniffer.IMAGE.equals(kind) && !MediaSniffer.AUDIO.equals(kind) && !MediaSniffer.VIDEO.equals(kind) && !MediaSniffer.PROJECT.equals(kind)
                && !MediaSniffer.JR_PROJECT.equals(kind)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "kind phải là IMAGE, AUDIO, VIDEO, PROJECT hoặc JR_PROJECT.");
        }
        // Cắt khoảng trắng TRƯỚC khi đo (store cũng cắt), đếm theo code point: chữ Việt dạng tổ hợp không tốn hai ký tự.
        String term = q == null ? null : q.trim();
        if (term != null && term.codePointCount(0, term.length()) > 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "q tối đa 100 ký tự.");
        }
        return media.list(context.centerId(), kind, term, Paging.of(page, size));
    }

    /**
     * Quyền và hạn mức kiểm tra TRƯỚC khi lấy file ({@link UploadedFile}): multipart phân tích lười, nên request bị từ chối
     * không làm VM ghi file ra đĩa. File lớn hơn giới hạn multipart (20MB) bị Spring chặn lúc lấy file (413 {@code HTTP_413});
     * {@link MediaService} kiểm tra từng loại. Hạn mức (setting {@code media.uploads_per_hour}) tính cả lượt bị từ chối.
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    MediaService.MediaView upload(HttpServletRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        limiter.check(RateLimiter.key("media:center", context.centerId().toString()), settings.getInt("media.uploads_per_hour"), Duration.ofHours(1));
        MultipartFile file = UploadedFile.require(request, "file");
        try (InputStream stream = file.getInputStream()) {
            return media.upload(context.centerId(), context.staffId(), file.getOriginalFilename(), file.getSize(), stream);
        } catch (IOException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MEDIA_UNREADABLE", "Không đọc được file tải lên.");
        }
    }

    /**
     * Dự án mẫu {@code .sb3} của bài Sân khấu Khối (S1). Cùng luật multipart như {@link #upload}; hạn mức riêng {@code stage.starter_uploads_per_hour} vì mỗi lượt đọc hết file vào bộ
     * nhớ và giải nén để kiểm. Caddy cho phép tới 11MB ở đường dẫn này ({@code @stage_upload}).
     */
    @PostMapping("/projects")
    @ResponseStatus(HttpStatus.CREATED)
    MediaService.MediaView uploadProject(HttpServletRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        limiter.check(RateLimiter.key("stage:starter", context.centerId().toString()), settings.getInt("stage.starter_uploads_per_hour"), Duration.ofHours(1));
        MultipartFile file = UploadedFile.require(request, "file");
        try (InputStream stream = file.getInputStream()) {
            return media.uploadProject(context.centerId(), context.staffId(), file.getOriginalFilename(), file.getSize(), stream);
        } catch (IOException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MEDIA_UNREADABLE", "Không đọc được file tải lên.");
        }
    }

    /**
     * Dự án mẫu của bài Sân khấu Bé (J1), file "moov-jr v1". Cùng luật multipart như {@link #uploadProject}; hạn mức riêng {@code jr.starter_uploads_per_hour}. Caddy cho phép tới 11MB ở
     * đường dẫn này ({@code @jr_upload}).
     */
    @PostMapping("/jr-projects")
    @ResponseStatus(HttpStatus.CREATED)
    MediaService.MediaView uploadJrProject(HttpServletRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        limiter.check(RateLimiter.key("jr:starter", context.centerId().toString()), settings.getInt("jr.starter_uploads_per_hour"), Duration.ofHours(1));
        MultipartFile file = UploadedFile.require(request, "file");
        try (InputStream stream = file.getInputStream()) {
            return media.uploadJrProject(context.centerId(), context.staffId(), file.getOriginalFilename(), file.getSize(), stream);
        } catch (IOException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MEDIA_UNREADABLE", "Không đọc được file tải lên.");
        }
    }

    // ── Kho ảnh chung của Moov và Pixabay (C3) ────────────────────────────────

    /** Kho ảnh chung: ảnh Moov đã chia sẻ, tìm theo tên và thẻ. */
    @GetMapping("/shared")
    PageResponse<MediaService.SharedView> shared(@RequestParam(required = false) String q, @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return media.listShared(context.centerId(), cleanQuery(q), Paging.of(page, size));
    }

    /** Chép ảnh vào thư viện của trung tâm. 201 khi mới nhập; 200 khi đã nhập từ trước (trả ảnh cũ). Tính vào hạn mức tải lên mỗi giờ (trừ khi đã nhập từ trước). */
    @PostMapping("/shared/{sharedId}/import")
    ResponseEntity<MediaService.MediaView> importShared(@PathVariable UUID sharedId) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        // Ảnh đã nhập thì trả ảnh cũ, không ghi file: không tính vào hạn mức tải lên.
        if (!media.alreadyImported(context.centerId(), "MOOV", sharedId.toString())) {
            limitUploads(context);
        }
        return imported(media.importShared(context.centerId(), context.staffId(), sharedId));
    }

    /** Chỉ chủ trung tâm MOOV chia sẻ ảnh của mình vào kho ảnh chung (service kiểm tra trung tâm MOOV). */
    @PutMapping("/{mediaId}/shared")
    MediaService.MediaView share(@PathVariable UUID mediaId, @Valid @RequestBody ShareRequest request) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        List<String> tags = new ArrayList<>();
        for (String tag : request.tags() == null ? List.<String>of() : request.tags()) {
            String clean = tag == null ? "" : tag.replaceAll("[\\p{Cntrl}\\p{Cf}]", "").strip();
            if (!clean.isEmpty() && !tags.contains(clean)) {
                tags.add(clean);
            }
        }
        String title = request.title() == null ? null : request.title().replaceAll("[\\p{Cntrl}\\p{Cf}]", "").strip();
        return media.setShared(context.centerId(), context.staffId(), mediaId, request.shared(), title == null || title.isEmpty() ? null : title, tags);
    }

    /**
     * Tìm ảnh Pixabay (proxy; khoá chỉ ở server). {@code q} rỗng là ảnh phổ biến. {@code lang} là ngôn ngữ giao diện ({@code UiLanguages}, mặc định vi); Pixabay hiểu cả sáu.
     * Hạn mức tìm mỗi giờ mỗi trung tâm (setting {@code media.stock_searches_per_hour}). Không có khoá: 503 {@code STOCK_OFF}.
     */
    @GetMapping("/stock")
    MediaService.StockPage stock(@RequestParam(required = false) String q, @RequestParam(required = false) String lang, @RequestParam(required = false) Integer page) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        String term = cleanQuery(q);
        String language = UiLanguages.normalize(lang);
        int pageNo = page == null || page < 1 ? 1 : Math.min(page, 20);
        media.requireStock();
        limiter.check(RateLimiter.key("media-stock:center", context.centerId().toString()), settings.getInt("media.stock_searches_per_hour"), Duration.ofHours(1));
        return media.stockSearch(context.centerId(), term == null ? "" : term, language, pageNo);
    }

    /** Server tra ảnh theo id rồi tải về: người dùng không đưa URL. 201 khi mới nhập; 200 khi đã nhập (ảnh cũ). Tính vào hạn mức tải lên mỗi giờ (trừ khi đã nhập từ trước). */
    @PostMapping("/stock/{stockId}/import")
    ResponseEntity<MediaService.MediaView> importStock(@PathVariable long stockId) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        if (stockId <= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Mã ảnh không hợp lệ.");
        }
        media.requireStock();
        if (!media.alreadyImported(context.centerId(), "PIXABAY", Long.toString(stockId))) {
            limitUploads(context);
        }
        return imported(media.importStock(context.centerId(), context.staffId(), stockId));
    }

    private void limitUploads(CenterAccess.Context context) {
        limiter.check(RateLimiter.key("media:center", context.centerId().toString()), settings.getInt("media.uploads_per_hour"), Duration.ofHours(1));
    }

    private static ResponseEntity<MediaService.MediaView> imported(MediaService.Imported result) {
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.media());
    }

    /** Cắt khoảng trắng TRƯỚC khi đo, đếm theo code point; rỗng là null. */
    private static String cleanQuery(String q) {
        String term = q == null ? null : q.trim();
        if (term != null && term.codePointCount(0, term.length()) > 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "q tối đa 100 ký tự.");
        }
        return term == null || term.isEmpty() ? null : term;
    }

    /**
     * Tải file dự án mẫu ({@code .sb3} hay "moov-jr v1") của trung tâm (J3: Studio mở lại dự án mẫu Sân khấu Bé để sửa). Chỉ dự án, chỉ của trung tâm theo host; không thì cùng 404.
     * Header như file dự án của em ({@code workshop.StageFiles}): octet-stream, {@code nosniff}, {@code sandbox}, không cache, tên tải do server đặt.
     */
    @GetMapping("/{mediaId}/file")
    void projectFile(@PathVariable UUID mediaId, HttpServletResponse response) throws IOException {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        MediaService.ProjectFile file = media.openProject(context.centerId(), mediaId);
        try (InputStream stream = file.stream()) {
            response.setContentType("application/octet-stream");
            response.setContentLengthLong(file.sizeBytes());
            response.setHeader("X-Content-Type-Options", "nosniff");
            response.setHeader("Content-Security-Policy", "sandbox; default-src 'none'");
            response.setHeader("Cache-Control", "private, no-store");
            response.setHeader("Content-Disposition", "attachment; filename=\"" + ("JR_PROJECT".equals(file.kind()) ? "project.json" : "project.sb3") + "\"");
            stream.transferTo(response.getOutputStream());
        }
    }

    @DeleteMapping("/{mediaId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID mediaId) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        media.delete(context.centerId(), context.staffId(), mediaId);
    }
}
