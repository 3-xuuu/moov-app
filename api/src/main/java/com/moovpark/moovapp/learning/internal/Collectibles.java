package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Đồ sưu tầm trong các phòng của bản đồ (C7, V80). Mỗi thế giới có một danh mục cố định {@link #CATALOG}; mỗi phòng đã mở giấu một món, chạm đúng đồ vật thì tìm thấy. Không thưởng
 * năng lượng hay XP: chỉ là album. Api chỉ nhận món TRONG danh mục (danh sách cho phép), nên không ai ghi được khoá lạ vào bảng. Tìm lặp là không đổi gì.
 *
 * <p>Api không biết em đã mở phòng nào (bản đồ tính ở web theo tiến độ): vì món không có giá trị nào ngoài album và danh mục có hạn (mỗi thế giới {@link #PER_WORLD} món), việc tin web
 * ở điểm này không mở ra gian lận đáng kể.</p>
 */
@Service
class Collectibles {

    static final int PER_WORLD = 8;
    /** Thứ tự thế giới trong album (theo `WORLDS` của web: thứ tự hành trình, không theo chữ cái). */
    static final List<String> WORLD_ORDER = List.of("sky", "jungle", "ocean", "pyramid", "space", "robot", "ice", "castle");
    /**
     * Danh mục theo thế giới (khớp `WORLDS` của web, `shared/worlds.ts`), mỗi thế giới {@link #PER_WORLD} món. Khoá dạng {@code <thế giới>-<tên>}; tên hiển thị ở i18n `student.collectibles` của web.
     * Lâu Đài có tên riêng theo phòng; các thế giới còn lại dùng số thứ tự theo phòng (khoá `<thế giới>-1..8`, tên hiển thị ở i18n theo từng phòng của bộ ảnh).
     */
    static final Map<String, List<String>> CATALOG = catalog();

    record Found(String world, String item, java.time.Instant foundAt) {
    }

    /** @param total số món của thế giới; @param found các món em đã tìm thấy, theo thứ tự tìm */
    record Album(String world, int total, List<Found> found) {
    }

    /** @param created true nếu lần đầu tìm thấy món này */
    record FoundResult(String world, String item, boolean created, int foundCount, int total) {
    }

    private static Map<String, List<String>> catalog() {
        Map<String, List<String>> map = new LinkedHashMap<>();
        map.put("castle", List.of("castle-crown", "castle-key", "castle-book", "castle-candy", "castle-rainbow", "castle-bell", "castle-throne", "castle-star"));
        for (String world : List.of("sky", "jungle", "ocean", "pyramid", "space", "robot", "ice")) {
            List<String> items = new ArrayList<>();
            for (int i = 1; i <= PER_WORLD; i++) {
                items.add(world + "-" + i);
            }
            map.put(world, List.copyOf(items));
        }
        return Map.copyOf(map);
    }

    private final JdbcClient jdbc;

    Collectibles(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Ghi một món em tìm thấy. {@code INSERT ... ON CONFLICT DO NOTHING}: tìm lặp, hay hai lệnh song song, chỉ một dòng.
     *
     * @throws ApiException 400 {@code COLLECTIBLE_INVALID} (thế giới hay món ngoài danh mục)
     */
    @Transactional
    FoundResult find(UUID studentId, UUID centerId, String world, String item) {
        List<String> allowed = world == null ? null : CATALOG.get(world);
        if (allowed == null || item == null || !allowed.contains(item)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "COLLECTIBLE_INVALID", "Món sưu tầm không có trong danh mục.");
        }
        int inserted = jdbc.sql("""
                        INSERT INTO student_collectibles (student_id, center_id, world, item_key) VALUES (:student, :center, :world, :item)
                        ON CONFLICT DO NOTHING""")
                .param("student", studentId).param("center", centerId).param("world", world).param("item", item).update();
        int count = jdbc.sql("SELECT count(*) FROM student_collectibles WHERE student_id = :student AND center_id = :center AND world = :world")
                .param("student", studentId).param("center", centerId).param("world", world).query(Integer.class).single();
        return new FoundResult(world, item, inserted == 1, count, allowed.size());
    }

    /** Album của em ở trung tâm: mọi thế giới có catalog, kèm món đã tìm thấy. MỘT câu SELECT (không theo số thế giới). */
    @Transactional(readOnly = true)
    List<Album> albums(UUID studentId, UUID centerId) {
        Map<String, List<Found>> byWorld = new LinkedHashMap<>();
        jdbc.sql("SELECT world, item_key, found_at FROM student_collectibles WHERE student_id = :student AND center_id = :center ORDER BY found_at, item_key")
                .param("student", studentId).param("center", centerId)
                .query((rs, n) -> new Found(rs.getString("world"), rs.getString("item_key"), rs.getTimestamp("found_at").toInstant()))
                .list().forEach(found -> byWorld.computeIfAbsent(found.world(), key -> new ArrayList<>()).add(found));
        List<Album> albums = new ArrayList<>();
        for (String world : WORLD_ORDER) {
            List<String> items = CATALOG.get(world);
            // Món đã lưu mà danh mục bỏ đi thì không hiện (danh mục là nguồn sự thật).
            List<Found> found = byWorld.getOrDefault(world, List.of()).stream().filter(f -> items.contains(f.item())).toList();
            albums.add(new Album(world, items.size(), found));
        }
        return albums;
    }
}
