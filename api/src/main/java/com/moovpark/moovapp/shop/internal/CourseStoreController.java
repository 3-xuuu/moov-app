package com.moovpark.moovapp.shop.internal;

import com.moovpark.moovapp.content.CourseSubjects;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.IsoCountries;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.ClientIp;
import com.moovpark.moovapp.shared.web.Paging;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;
import java.util.Locale;

/** Danh mục khoá công khai của trang tìm khoá: không theo host (như danh bạ), hạn mức theo IP chung với cửa hàng. */
@RestController
@RequestMapping("/api/public/shop/catalog")
class CourseStoreController {

    private static final int QUERY_MAX = 100;

    private final CourseStoreService store;
    private final RateLimiter limiter;
    private final ClientIp clientIp;
    private final PlatformSettings settings;

    CourseStoreController(CourseStoreService store, RateLimiter limiter, ClientIp clientIp, PlatformSettings settings) {
        this.store = store;
        this.limiter = limiter;
        this.clientIp = clientIp;
        this.settings = settings;
    }

    @GetMapping
    ResponseEntity<CourseStoreService.ShopStorePage> search(HttpServletRequest http,
                                                            @RequestParam(required = false) String category,
                                                            @RequestParam(required = false) String country,
                                                            @RequestParam(required = false) String q,
                                                            @RequestParam(required = false) Integer page,
                                                            @RequestParam(required = false) Integer size,
                                                            @RequestParam(required = false) String lang) {
        limit(http);
        String chosen = category == null || category.isBlank() ? null : category;
        if (chosen != null && !CourseSubjects.CATEGORIES.contains(chosen)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CATEGORY", "Phân hệ không hợp lệ.");
        }
        // Nước lạ hay sai dạng coi như chưa biết: chỉ hiện khoá bán ở mọi nước, không báo lỗi cho một lượt xem trang.
        String code = country == null ? null : country.trim().toUpperCase(Locale.ROOT);
        String text = q == null ? null : q.substring(0, Math.min(q.length(), QUERY_MAX));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(store.search(chosen, IsoCountries.valid(code) ? code : null, text, lang, Paging.of(page, size)));
    }

    @GetMapping("/links")
    ResponseEntity<List<CourseStoreService.ShopStoreLink>> links(HttpServletRequest http) {
        limit(http);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(store.links());
    }

    private void limit(HttpServletRequest http) {
        limiter.check(RateLimiter.key("shop-public:ip", clientIp.of(http)), settings.getInt("shop.public_reads_per_minute"), Duration.ofMinutes(1));
    }
}
