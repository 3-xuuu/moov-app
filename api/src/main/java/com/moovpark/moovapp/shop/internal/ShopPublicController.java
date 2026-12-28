package com.moovpark.moovapp.shop.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.content.CourseCatalog;
import com.moovpark.moovapp.content.CourseSubjects;
import com.moovpark.moovapp.content.CourseOverviews;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.invoice.InvoiceDetails;
import com.moovpark.moovapp.invoice.InvoiceRequests;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.promo.PromoCodes;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.shared.web.ClientIp;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * Cửa hàng khoá, phía phụ huynh (không đăng nhập). Trung tâm lấy từ HOST ({@link CurrentTenant}), không bao giờ từ body hay đường dẫn.
 * Mọi lời gọi có hạn mức theo IP; tạo đơn có thêm hạn mức theo người mua. Phản hồi {@code no-store}: có mã kích hoạt.
 */
@RestController
@RequestMapping("/api/public/shop")
class ShopPublicController {

    private static final Logger LOG = LoggerFactory.getLogger(ShopPublicController.class);

    private final ProductService products;
    private final OrderService orders;
    private final CourseCatalog catalog;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final ClientIp clientIp;
    private final RateLimiter limiter;
    private final PlatformSettings settings;
    private final LandingService landingContent;
    private final PublishedCourses published;
    private final CourseOverviews overviews;
    private final UsdSales usdSales;
    private final PromoCodes promos;
    private final InvoiceRequests invoices;

    ShopPublicController(ProductService products, OrderService orders, CourseCatalog catalog, CurrentTenant tenant, CenterLookup centers, ClientIp clientIp,
                         RateLimiter limiter, PlatformSettings settings, LandingService landingContent, PublishedCourses published, CourseOverviews overviews,
                         UsdSales usdSales, PromoCodes promos, InvoiceRequests invoices) {
        this.promos = promos;
        this.invoices = invoices;
        this.published = published;
        this.overviews = overviews;
        this.usdSales = usdSales;
        this.products = products;
        this.orders = orders;
        this.catalog = catalog;
        this.tenant = tenant;
        this.centers = centers;
        this.clientIp = clientIp;
        this.limiter = limiter;
        this.settings = settings;
        this.landingContent = landingContent;
    }

    /** Thông tin công khai của một khoá trong sản phẩm (trang giới thiệu cho phụ huynh); không có dữ liệu học sinh. */
    record ShopPublicCourse(UUID id, String title, String description, String world, Integer ageMin, Integer ageMax, Integer durationWeeks,
                            int modules, int lessons, int activities) {
    }

    /**
     * Sản phẩm phụ huynh thấy: không có SKU nội bộ, thứ tự bán, trạng thái.
     *
     * @param countries nước mua được gói (V160); null là mọi nước
     */
    record ShopPublicProduct(UUID id, String kind, String name, String description, int durationMonths, long priceVnd, Long listPriceVnd,
                         Integer priceUsdCents, List<String> courses, boolean aiBuddyIncluded, Integer aiBuddyDailyCap,
                         List<ShopPublicCourse> courseDetails, List<String> countries) {
    }

    /** @param promoCode học thử miễn phí nên gửi mã là 400 {@code PROMO_NOT_APPLICABLE} */
    record ShopTrialRequest(@NotNull UUID productId, @NotBlank @Size(max = 254) String email, @Size(max = 60) String childName, @Size(max = 5) String locale,
                            boolean acceptTerms, @NotNull UUID requestId, @Size(max = 2) String country, @Size(max = 40) String promoCode) {
    }

    record ShopCreateOrderRequest(@NotNull UUID productId, @NotBlank @Size(max = 254) String email, @Size(max = 60) String childName,
                              @Size(max = 5) String locale, @NotBlank @Size(max = 12) String provider, boolean acceptTerms, @NotNull UUID requestId,
                              @Size(max = 2) String country, @Size(max = 40) String promoCode, InvoiceDetails invoice) {
    }

    record PromoShopQuoteRequest(@NotNull UUID productId, @NotBlank @Size(max = 12) String provider, @NotBlank @Size(max = 40) String code) {
    }

    @GetMapping("/products")
    ResponseEntity<List<ShopPublicProduct>> products(HttpServletRequest http) {
        limit(http);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(publicProducts(center()));
    }

    /**
     * Sản phẩm công khai của một trung tâm theo slug, cho trang giới thiệu trung tâm ở app.moovpark.com (không theo Host, không cần đăng nhập).
     * Chỉ trung tâm ACTIVE; cùng dữ liệu với {@link #products} của app trung tâm.
     */
    @GetMapping("/centers/{slug}/products")
    ResponseEntity<List<ShopPublicProduct>> centerProducts(@PathVariable String slug, HttpServletRequest http) {
        limit(http);
        CenterLookup.CenterRef center = centers.findBySlug(slug).filter(CenterLookup.CenterRef::active)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không tìm thấy trung tâm."));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(publicProducts(center));
    }

    record ShopLandingChapter(String title, List<String> lessons) {
    }

    /**
     * Trang giới thiệu một khoá cho phụ huynh: phần tự dựng từ khoá (chặng, bài, tuổi) cộng các gói đang bán có khoá này.
     *
     * @param countries nước khoá được hiện và bán (V160); null là mọi nước
     * @param category  slug phân hệ của khoá; null với khoá môn tổng hợp
     */
    record ShopCourseLanding(UUID id, String title, String description, String world, Integer ageMin, Integer ageMax, Integer durationWeeks,
                             int lessons, boolean hasCertificate, boolean hasCapstone, List<ShopLandingChapter> chapters, List<ShopPublicProduct> products,
                             LandingService.ShopLandingContent custom, ShopCourseIntro intro, List<String> countries,
                             String category) {
    }

    record ShopIntroLesson(UUID id, String title, String kind, String examRole, boolean capstone) {
    }

    record ShopIntroStage(UUID id, String title, List<ShopIntroLesson> lessons) {
    }

    /** Giới thiệu khoá dùng chung với trang giới thiệu trong app (cùng {@link CourseOverviews.IntroOverview}); null nếu khoá chưa xuất bản. */
    record ShopCourseIntro(String language, List<String> languages, List<ShopIntroStage> stages, CourseOverviews.IntroOverview overview) {
    }

    @GetMapping("/centers/{slug}/courses/{courseId}/landing")
    ResponseEntity<ShopCourseLanding> courseLanding(@PathVariable String slug, @PathVariable UUID courseId, @RequestParam(required = false) String lang, HttpServletRequest http) {
        limit(http);
        CenterLookup.CenterRef center = centers.findBySlug(slug).filter(CenterLookup.CenterRef::active)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không tìm thấy trung tâm."));
        CourseCatalog.Landing landing = catalog.landing(center.id(), courseId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học."));
        // Trung tâm tắt trang, hay Moov admin gỡ: như không có khoá.
        if (!landingContent.visible(center.id(), courseId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học.");
        }
        CourseCatalog.PublicCourse c = landing.course();
        List<ShopPublicProduct> mine = publicProducts(center).stream().filter(p -> p.courseDetails().stream().anyMatch(d -> courseId.equals(d.id()))).toList();
        ShopCourseIntro intro = intro(center.id(), courseId, lang);
        // Trang đang xem ngôn ngữ thêm thì mô tả theo bản dịch; chưa dịch thì giữ mô tả gốc.
        String description = intro == null ? c.description() : overviews.translatedDescription(courseId, intro.language()).orElse(c.description());
        // Tên khoá cũng theo bản dịch đã xuất bản; đang xem ngôn ngữ gốc thì giữ tên hiện tại của khoá.
        String title = intro == null || intro.languages().isEmpty() || intro.language().equals(intro.languages().get(0)) ? c.title()
                : published.outline(center.id(), courseId, intro.language()).map(PublishedCourses.Outline::title).orElse(c.title());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new ShopCourseLanding(c.id(), title, description, c.world(), c.ageMin(), c.ageMax(),
                c.durationWeeks(), c.lessons(), landing.hasCertificate(), landing.hasCapstone(),
                landing.chapters().stream().map(ch -> new ShopLandingChapter(ch.title(), ch.lessons())).toList(), mine, landingContent.content(center.id(), courseId),
                intro, catalog.saleCountries(List.of(courseId)).get(courseId), category(center.id(), courseId)));
    }

    private String category(UUID centerId, UUID courseId) {
        CourseCatalog.CenterCourse key = new CourseCatalog.CenterCourse(centerId, courseId);
        CourseCatalog.StoreCourse course = catalog.storeCourses(List.of(key)).get(key);
        return course == null ? null : CourseSubjects.categoryOf(course.subject());
    }

    /** Phần giới thiệu là phụ: bản xuất bản đọc không được (dữ liệu cũ) thì landing vẫn trả, chỉ thiếu {@code intro} (trang phụ huynh ẩn trang chi tiết). */
    private ShopCourseIntro intro(UUID centerId, UUID courseId, String lang) {
        try {
            return buildIntro(centerId, courseId, lang);
        } catch (RuntimeException e) {
            LOG.warn("Không dựng được phần giới thiệu của khoá {}", courseId, e);
            return null;
        }
    }

    private ShopCourseIntro buildIntro(UUID centerId, UUID courseId, String lang) {
        String chosen = lang == null ? null : PublishedCourses.choose(published.languagesOf(centerId, courseId), PublishedCourses.preferredFor(lang));
        return published.outline(centerId, courseId, chosen).map(outline -> new ShopCourseIntro(
                outline.language(), outline.languages(),
                outline.modules().stream().map(m -> new ShopIntroStage(m.id(), m.title(), m.lessons().stream().map(l -> new ShopIntroLesson(l.id(), l.title(), l.kind(),
                        l.examConfig() == null ? null : l.examConfig().role(), l.capstone())).toList())).toList(),
                overviews.overview(outline, outline.language()))).orElse(null);
    }

    private List<ShopPublicProduct> publicProducts(CenterLookup.CenterRef center) {
        List<ProductService.ShopProductView> buyable = products.listBuyable(center.id());
        List<UUID> courseIds = buyable.stream().flatMap(p -> p.courses().stream()).map(ProductService.ShopCourseRef::id).distinct().toList();
        var details = catalog.publicDetails(center.id(), courseIds);
        boolean usd = usdSales.accepts(center.id());
        return buyable.stream().map(p -> new ShopPublicProduct(p.id(), p.kind(), p.name(), p.description(), p.durationMonths(), p.priceVnd(), p.listPriceVnd(),
                usd ? p.priceUsdCents() : null, p.courses().stream().map(ProductService.ShopCourseRef::title).toList(), false, null,
                p.courses().stream().map(c -> {
                    var d = details.get(c.id());
                    return d == null
                            ? new ShopPublicCourse(c.id(), c.title(), null, null, null, null, null, 0, 0, 0)
                            : new ShopPublicCourse(d.id(), d.title(), d.description(), d.world(), d.ageMin(), d.ageMax(), d.durationWeeks(), d.modules(), d.lessons(), d.activities());
                }).toList(), p.countries())).toList();
    }

    /** Cách thanh toán đang dùng được ở trung tâm này; rỗng thì trang mua báo cửa hàng chưa mở. */
    @GetMapping("/payment-methods")
    ResponseEntity<List<String>> paymentMethods(HttpServletRequest http) {
        limit(http);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(orders.paymentMethods(center()));
    }

    /** Trung tâm có nhận yêu cầu xuất hoá đơn không, để trang mua hiện hay ẩn phần hoá đơn. */
    @GetMapping("/invoice-options")
    ResponseEntity<InvoiceRequests.InvoiceOptions> invoiceOptions(HttpServletRequest http) {
        limit(http);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(invoices.options(center().id(), InvoiceRequests.SELLER_CENTER));
    }

    /** Giá sau khi áp mã, để trang mua hiện trước khi đặt đơn. Đơn tạo ra kiểm lại mã từ đầu. */
    @PostMapping("/promo-quote")
    ResponseEntity<PromoCodes.PromoQuote> promoQuote(HttpServletRequest http, @Valid @RequestBody PromoShopQuoteRequest request) {
        limit(http);
        promos.checkLimit("ip", clientIp.of(http));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(orders.promoQuote(tenant.requireCenterSlug(), request.productId(), request.provider(), request.code()));
    }

    @PostMapping("/orders")
    ResponseEntity<OrderService.ShopOrderCreated> create(HttpServletRequest http, @Valid @RequestBody ShopCreateOrderRequest request) {
        limit(http);
        OrderService.ShopOrderCreated created = orders.create(tenant.requireCenterSlug(),
                new OrderService.NewOrder(request.productId(), request.email(), request.childName(), request.locale(), request.provider(),
                        request.acceptTerms(), request.requestId(), request.country(), request.promoCode(), request.invoice()),
                clientIp.of(http));
        return ResponseEntity.status(created.created() ? HttpStatus.CREATED : HttpStatus.OK).cacheControl(CacheControl.noStore()).body(created);
    }

    /** Đăng ký học thử miễn phí: không thanh toán, mã gửi ngay vào email (K4b). */
    @PostMapping("/trials")
    ResponseEntity<OrderService.ShopOrderCreated> trial(HttpServletRequest http, @Valid @RequestBody ShopTrialRequest request) {
        limit(http);
        OrderService.ShopOrderCreated created = orders.createTrial(tenant.requireCenterSlug(),
                new OrderService.NewOrder(request.productId(), request.email(), request.childName(), request.locale(), "FREE", request.acceptTerms(), request.requestId(),
                        request.country(), request.promoCode(), null),
                clientIp.of(http));
        return ResponseEntity.status(created.created() ? HttpStatus.CREATED : HttpStatus.OK).cacheControl(CacheControl.noStore()).body(created);
    }

    /** Token của trình duyệt đã tạo đơn ở header (không ở URL: URL vào log và lịch sử trình duyệt). */
    @GetMapping("/orders/{id}")
    ResponseEntity<OrderService.ShopPublicOrder> order(HttpServletRequest http, @PathVariable UUID id,
                                                   @RequestHeader(value = "X-Order-Token", required = false) String token) {
        limit(http);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(orders.publicView(tenant.requireCenterSlug(), id, token));
    }

    /** Người mua tự huỷ đơn chưa trả của mình (trả lại lượt mã giảm giá đang giữ). */
    @PostMapping("/orders/{id}/cancel")
    ResponseEntity<OrderService.ShopPublicOrder> cancel(HttpServletRequest http, @PathVariable UUID id,
                                                        @RequestHeader(value = "X-Order-Token", required = false) String token) {
        limit(http);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(orders.cancelByBuyer(tenant.requireCenterSlug(), id, token));
    }

    /** Xin (hay sửa) hoá đơn do trung tâm xuất. Không trả lại thông tin đã điền. */
    @PutMapping("/orders/{id}/invoice")
    ResponseEntity<InvoiceRequests.InvoiceSummary> saveInvoice(HttpServletRequest http, @PathVariable UUID id,
                                                              @RequestHeader(value = "X-Order-Token", required = false) String token,
                                                              @RequestBody InvoiceDetails request) {
        limit(http);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(orders.saveInvoice(tenant.requireCenterSlug(), id, token, request));
    }

    /** Rút yêu cầu hoá đơn của đơn còn chờ trả; không có yêu cầu nào cũng 204. */
    @DeleteMapping("/orders/{id}/invoice")
    ResponseEntity<Void> withdrawInvoice(HttpServletRequest http, @PathVariable UUID id,
                                         @RequestHeader(value = "X-Order-Token", required = false) String token) {
        limit(http);
        orders.withdrawInvoice(tenant.requireCenterSlug(), id, token);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private CenterLookup.CenterRef center() {
        return centers.findBySlug(tenant.requireCenterSlug())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm."));
    }

    private void limit(HttpServletRequest http) {
        limiter.check(RateLimiter.key("shop-public:ip", clientIp.of(http)), settings.getInt("shop.public_reads_per_minute"), Duration.ofMinutes(1));
    }
}
