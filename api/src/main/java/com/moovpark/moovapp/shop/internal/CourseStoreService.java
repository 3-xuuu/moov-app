package com.moovpark.moovapp.shop.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.content.CourseCatalog;
import com.moovpark.moovapp.content.CourseSubjects;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.shared.web.Paging;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.text.Normalizer;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Trang tìm khoá học công khai (chủ dự án chốt 23/12): phân hệ, rồi khoá; trung tâm chỉ hiện ở trang khoá. Một khoá lên trang khi trung
 * tâm đang lên danh bạ, khoá đã xuất bản và còn dùng được, có gói lẻ hay Combo đang bán, và trang giới thiệu không bị tắt hay gỡ.
 *
 * <p>Cả danh sách dựng bằng một số câu SELECT cố định rồi nhớ {@link #TTL} (trang công khai, VM nhỏ), nên thay đổi của trung tâm hiện sau
 * tối đa chừng đó. Lọc theo nước, phân hệ, từ khoá và phân trang làm trên bản đã nhớ; số khoá bán được còn nhỏ (mỗi trung tâm tối đa
 * {@code shop.max_products_per_center} gói). Chặn mua sai nước không dựa vào đây: {@code OrderService} đọc dữ liệu đang lưu.
 *
 * <p>Bản nhớ chung cho mọi người xem nên giữ chữ của MỌI ngôn ngữ; ngôn ngữ chọn theo từng request ({@link CourseCatalog.Localized}), không nhớ riêng
 * theo ngôn ngữ. Thứ tự luôn theo tên gốc để phân trang không nhảy khi đổi tiếng.</p>
 */
@Service
class CourseStoreService {

    private static final Duration TTL = Duration.ofSeconds(60);
    private static final int DESCRIPTION_MAX = 200;

    /**
     * @param centerOrigin origin của app trung tâm (tên miền riêng đã xác minh nếu có), cho nút "Mua ngay": trang mua phải mở ở đúng host mà cổng thanh
     *                     toán đưa khách về, vì token xem đơn nằm ở localStorage của host đó
     * @param category     slug phân hệ; null khi môn là GENERAL
     * @param imageUrl     ảnh đầu trang giới thiệu nếu trung tâm đã tải; không có thì web dùng ảnh thế giới {@code world}
     * @param priceVnd     giá thấp nhất trong các gói mua được ở nước đang xem
     * @param priceUsdCents giá USD của chính gói đó; null khi gói chỉ bán VND hay trung tâm chưa có cổng thu USD
     */
    record ShopStoreCourse(String centerSlug, String centerOrigin, UUID courseId, String title, String description, String category, String world, Integer ageMin,
                           Integer ageMax, int lessons, String imageUrl, long priceVnd, Integer priceUsdCents) {
    }

    record ShopStoreCategory(String category, long count) {
    }

    /** @param category null khi môn là GENERAL */
    record ShopStoreLink(String centerSlug, UUID courseId, String category) {
    }

    /** @param categories đủ mọi phân hệ, kể cả phân hệ trống, đếm ở nước đang xem và không theo từ khoá hay phân hệ đang lọc */
    record ShopStorePage(List<ShopStoreCourse> items, int page, int size, long total, List<ShopStoreCategory> categories) {
    }

    private record Offer(Set<String> countries, long priceVnd, Integer priceUsdCents) {

        boolean sellsIn(String country) {
            return countries == null || (country != null && countries.contains(country));
        }
    }

    /** @param intro lời giới thiệu trung tâm viết, dùng khi khoá không có mô tả */
    private record Entry(String centerSlug, String centerOrigin, UUID courseId, CourseCatalog.Localized text, String intro, String category, String world,
                         Integer ageMin, Integer ageMax, int lessons, String imageUrl, String searchText, int sortOrder, List<Offer> offers) {

        String baseTitle() {
            return text.baseTitle();
        }
    }

    private record Snapshot(List<Entry> entries, Instant loadedAt) {
    }

    private record Landing(boolean visible, String intro, String imageUrl) {

        static final Landing DEFAULT = new Landing(true, null, null);
    }

    private final CenterLookup centers;
    private final CourseCatalog catalog;
    private final ProductService products;
    private final AppUrls urls;
    private final UsdSales usdSales;
    private final JdbcClient jdbc;
    private final AtomicReference<Snapshot> snapshot = new AtomicReference<>();

    CourseStoreService(CenterLookup centers, CourseCatalog catalog, ProductService products, AppUrls urls, UsdSales usdSales, JdbcClient jdbc) {
        this.centers = centers;
        this.catalog = catalog;
        this.products = products;
        this.urls = urls;
        this.usdSales = usdSales;
        this.jdbc = jdbc;
    }

    /**
     * @param category slug phân hệ, null là mọi phân hệ
     * @param country  nước của khách (ISO alpha-2); null là chưa biết: chỉ thấy khoá bán ở mọi nước
     * @param query    từ khoá, không cần dấu; khớp tên khoá, mô tả (bản gốc và mọi bản dịch, bất kể đang xem tiếng nào) và tên trung tâm
     * @param lang     ngôn ngữ của người xem; null hay mã lạ là chữ gốc
     */
    ShopStorePage search(String category, String country, String query, String lang, Paging paging) {
        record Hit(Entry entry, Offer offer) {
        }
        List<Hit> here = new ArrayList<>();
        for (Entry entry : snapshot().entries()) {
            entry.offers().stream().filter(o -> o.sellsIn(country)).min(cheapestIn(country))
                    .ifPresent(offer -> here.add(new Hit(entry, offer)));
        }
        Map<String, Long> counts = here.stream().filter(h -> h.entry().category() != null)
                .collect(Collectors.groupingBy(h -> h.entry().category(), Collectors.counting()));
        String needle = query == null ? "" : fold(query.strip());
        List<Hit> matched = here.stream()
                .filter(h -> category == null || category.equals(h.entry().category()))
                .filter(h -> needle.isEmpty() || h.entry().searchText().contains(needle))
                .toList();
        List<ShopStoreCourse> items = matched.stream().skip(paging.offset()).limit(paging.size())
                .map(h -> card(h.entry(), h.offer(), lang)).toList();
        return new ShopStorePage(items, paging.page(), paging.size(), matched.size(),
                CourseSubjects.CATEGORIES.stream().map(c -> new ShopStoreCategory(c, counts.getOrDefault(c, 0L))).toList());
    }

    /**
     * Gói có giá thấp nhất theo loại tiền khách ở nước đó thấy: ngoài Việt Nam thì theo USD, gói chưa có giá USD xếp sau. Cùng luật với {@code cheapestFor} ở
     * {@code web/src/shared/price.ts} (trang khoá, trang mua): đổi một nơi thì đổi cả hai, không thì thẻ khoá ghi giá của một gói mà trang mua chọn gói khác.
     */
    private static Comparator<Offer> cheapestIn(String country) {
        Comparator<Offer> byVnd = Comparator.comparingLong(Offer::priceVnd);
        return country == null || "VN".equals(country) ? byVnd
                : Comparator.comparing(Offer::priceUsdCents, Comparator.nullsLast(Comparator.<Integer>naturalOrder())).thenComparing(byVnd);
    }

    /** Mọi trang khoá đang bán, ở mọi nước, cho sitemap: hỏi theo từng nước thì sót nước không có trung tâm và phải phân trang. */
    List<ShopStoreLink> links() {
        return snapshot().entries().stream().map(e -> new ShopStoreLink(e.centerSlug(), e.courseId(), e.category())).toList();
    }

    /** Cho test: bỏ danh sách đã nhớ. */
    void evict() {
        snapshot.set(null);
    }

    private static ShopStoreCourse card(Entry e, Offer offer, String lang) {
        return new ShopStoreCourse(e.centerSlug(), e.centerOrigin(), e.courseId(), e.text().title(lang), summary(e.text().description(lang), e.intro()),
                e.category(), e.world(), e.ageMin(), e.ageMax(), e.lessons(), e.imageUrl(), offer.priceVnd(), offer.priceUsdCents());
    }

    /** Đoạn chữ trên thẻ khoá: mô tả, không có thì lời giới thiệu của trang khoá. */
    private static String summary(String description, String intro) {
        return shorten(description.isBlank() ? intro : description);
    }

    /** Mọi chữ tìm được: bản gốc và mọi bản dịch đã xuất bản, đúng như có thể hiện trên thẻ. */
    private static String searchText(CourseCatalog.Localized text, String intro, String centerName) {
        Stream<String> translated = text.translations().values().stream()
                .flatMap(t -> Stream.of(t.title(), t.description() == null ? null : shorten(t.description())));
        return fold(Stream.concat(Stream.of(text.baseTitle(), summary(text.baseDescription(), intro), centerName), translated)
                .filter(Objects::nonNull).collect(Collectors.joining(" ")));
    }

    /** Hai lượt cùng thấy hết hạn thì cùng tính lại: kết quả như nhau, không cần khoá. */
    private Snapshot snapshot() {
        Snapshot cached = snapshot.get();
        if (cached != null && cached.loadedAt().plus(TTL).isAfter(Instant.now())) {
            return cached;
        }
        Snapshot fresh = new Snapshot(load(), Instant.now());
        snapshot.set(fresh);
        return fresh;
    }

    private List<Entry> load() {
        Map<UUID, CenterLookup.ListedCenter> listed = centers.listedCenters().stream()
                .collect(Collectors.toMap(CenterLookup.ListedCenter::id, Function.identity()));
        List<ProductService.StoreProduct> active = products.activeForStore(listed.keySet());
        Set<CourseCatalog.CenterCourse> pairs = active.stream()
                .flatMap(p -> p.courseIds().stream().map(c -> new CourseCatalog.CenterCourse(p.centerId(), c)))
                .collect(Collectors.toSet());
        Map<CourseCatalog.CenterCourse, CourseCatalog.StoreCourse> courses = catalog.storeCourses(pairs);

        Set<UUID> usd = usdSales.accepting(listed.values());
        Map<CourseCatalog.CenterCourse, List<Offer>> offers = new HashMap<>();
        Map<CourseCatalog.CenterCourse, Integer> order = new HashMap<>();
        for (ProductService.StoreProduct product : active) {
            List<CourseCatalog.CenterCourse> mine = product.courseIds().stream().map(c -> new CourseCatalog.CenterCourse(product.centerId(), c)).toList();
            // Cùng luật cửa hàng của trung tâm: một khoá không dùng được nữa thì cả gói không bán.
            if (!courses.keySet().containsAll(mine)) {
                continue;
            }
            Offer offer = new Offer(product.countries() == null ? null : new HashSet<>(product.countries()), product.priceVnd(),
                    usd.contains(product.centerId()) ? product.priceUsdCents() : null);
            for (CourseCatalog.CenterCourse pair : mine) {
                offers.computeIfAbsent(pair, k -> new ArrayList<>()).add(offer);
                order.merge(pair, product.sortOrder(), Math::min);
            }
        }

        Map<CourseCatalog.CenterCourse, Landing> landings = landings(listed.keySet());
        Map<UUID, CourseCatalog.Localized> texts = catalog.localized(offers.keySet().stream().map(CourseCatalog.CenterCourse::courseId).distinct().toList());
        return offers.keySet().stream()
                .map(courses::get)
                .filter(course -> course.published() && landings.getOrDefault(course.key(), Landing.DEFAULT).visible())
                .map(course -> {
                    CenterLookup.ListedCenter center = listed.get(course.key().centerId());
                    Landing landing = landings.getOrDefault(course.key(), Landing.DEFAULT);
                    CourseCatalog.Localized text = texts.get(course.key().courseId());
                    return new Entry(center.slug(), urls.studentOrigin(center.slug(), center.customHost()), course.key().courseId(), text, landing.intro(),
                            CourseSubjects.categoryOf(course.subject()), course.world(), course.ageMin(), course.ageMax(), course.lessons(), landing.imageUrl(),
                            searchText(text, landing.intro(), center.name()), order.get(course.key()), offers.get(course.key()));
                })
                .sorted(Comparator.comparingInt(Entry::sortOrder).thenComparing(Entry::baseTitle).thenComparing(Entry::courseId))
                .toList();
    }

    /** Trang giới thiệu của các trung tâm: tắt hay bị gỡ, lời giới thiệu, ảnh đầu trang. Một câu SELECT; khoá chưa có gì thì vắng. */
    private Map<CourseCatalog.CenterCourse, Landing> landings(Collection<UUID> centerIds) {
        Map<CourseCatalog.CenterCourse, Landing> out = new HashMap<>();
        if (centerIds.isEmpty()) {
            return out;
        }
        jdbc.sql("""
                        SELECT COALESCE(l.center_id, i.center_id) AS center_id, COALESCE(l.course_id, i.course_id) AS course_id,
                               COALESCE(l.enabled AND NOT l.blocked, true) AS visible, l.intro, i.url
                          FROM (SELECT * FROM course_landings WHERE center_id IN (:centers)) l
                          FULL JOIN (SELECT * FROM course_landing_images WHERE slot = 'hero' AND center_id IN (:centers)) i
                            ON i.center_id = l.center_id AND i.course_id = l.course_id""")
                .param("centers", centerIds)
                .query((rs, n) -> out.put(new CourseCatalog.CenterCourse(rs.getObject("center_id", UUID.class), rs.getObject("course_id", UUID.class)),
                        new Landing(rs.getBoolean("visible"), rs.getString("intro"), rs.getString("url"))))
                .list();
        return out;
    }

    private static String shorten(String text) {
        if (text == null) {
            return "";
        }
        String flat = text.strip().replaceAll("\\s+", " ");
        return flat.codePointCount(0, flat.length()) <= DESCRIPTION_MAX ? flat : flat.substring(0, flat.offsetByCodePoints(0, DESCRIPTION_MAX - 1)) + "…";
    }

    /** Bỏ dấu và hoa thường, như {@code vn_fold} của danh bạ (V25). */
    private static String fold(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").replace('đ', 'd').replace('Đ', 'd').toLowerCase(Locale.ROOT);
    }
}
