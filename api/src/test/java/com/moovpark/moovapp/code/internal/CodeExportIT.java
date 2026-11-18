package com.moovpark.moovapp.code.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.ReaderException;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import jakarta.servlet.http.Cookie;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.util.HtmlUtils;

import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Xuất Excel và PDF thẻ QR của một lô mã (Câu 14): nội dung, QR quét được, quyền, trung tâm A không xuất được lô của B. */
@SpringBootTest
@AutoConfigureMockMvc
class CodeExportIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    /**
     * Reader zxing đọc ảnh raster khử răng cưa, mà mỗi ô QR rộng một số pixel lẻ: đo trên 2.500 thẻ với mã ngẫu nhiên, mỗi
     * mức DPI trượt khoảng 0,2% thẻ (ChecksumException hay NotFoundException), tuỳ mã. File PDF vẫn đúng. Thẻ nào trượt thì
     * thử lại ở DPI khác; đo được 0/2.500 thẻ trượt cả sáu mức.
     */
    private static final int[] DPIS = {200, 240, 280, 320, 360, 400};

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    final ObjectMapper json = new ObjectMapper();

    StaffFixtures fixtures;
    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    Cookie teacherA;
    Cookie ownerB;
    UUID courseA;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        ownerA = member(centerA, "owner-a@example.com", "OWNER");
        teacherA = member(centerA, "teacher-a@example.com", "TEACHER");
        ownerB = member(centerB, "owner-b@example.com", "OWNER");
        courseA = createCourse("Cambridge Starters");
        jdbc.update("UPDATE centers SET credit_balance = 5000 WHERE id = ?", centerA);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    // ── Excel ─────────────────────────────────────────────────────────────────

    @Test
    void excelListsEveryCodeWithItsStatusAndLinkAndIsLogged() throws Exception {
        UUID batch = createBatch(3, 12, "ACTIVATION", "Lớp 3A");
        jdbc.update("UPDATE activation_codes SET status = 'ACTIVATED', activated_at = now() WHERE batch_id = ? AND seq = 2", batch);
        List<String> codes = jdbc.queryForList("SELECT code FROM activation_codes WHERE batch_id = ? ORDER BY seq", String.class, batch);

        MvcResult result = export(teacherA, "a", batch, "export.xlsx").andExpect(status().isOk()).andReturn();

        assertThat(result.getResponse().getContentType()).isEqualTo("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        assertThat(result.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(result.getResponse().getHeader("Content-Disposition"))
                .contains("attachment").contains("ma-kich-hoat-center-a-" + batch.toString().substring(0, 8) + ".xlsx");
        String xml = unzipAll(result.getResponse().getContentAsByteArray());
        for (String code : codes) {
            assertThat(xml).contains(display(code)).contains("/activate?code=" + display(code));
        }
        assertThat(xml).contains("Cambridge Starters").contains("Lớp 3A").contains("ACTIVATED").contains("AVAILABLE");

        assertThat(jdbc.queryForMap("SELECT actor_id, center_id, payload->>'format' AS format, payload->>'codes' AS codes FROM audit_log WHERE action = 'code.export'"))
                .containsEntry("center_id", centerA).containsEntry("format", "xlsx").containsEntry("codes", "3");
    }

    @Test
    void userTextThatLooksLikeAFormulaIsNeverWrittenAsAFormula() throws Exception {
        jdbc.update("UPDATE courses SET title = '=HYPERLINK(\"http://evil\",\"x\")' WHERE id = ?", courseA);
        UUID batch = createBatch(1, 12, "ACTIVATION", "=1+1");

        String xml = unzipAll(export(ownerA, "a", batch, "export.xlsx").andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());

        assertThat(xml).contains("=1+1").doesNotContain("<f>").doesNotContain("<f ");
    }

    // ── PDF ───────────────────────────────────────────────────────────────────

    // ── Tuỳ chọn thẻ in (Figma V5-09) ─────────────────────────────────────────

    /** PDF với tuỳ chọn (tham số query); tham số đi bằng `param` để dấu cách và tiếng Việt không phải tự mã hoá. */
    private byte[] pdf(Cookie by, UUID batch, String... keyValues) throws Exception {
        var request = get("/api/admin/code-batches/" + batch + "/cards.pdf").header("X-Forwarded-Host", host("a")).cookie(by);
        for (int i = 0; i < keyValues.length; i += 2) {
            request = request.param(keyValues[i], keyValues[i + 1]);
        }
        return mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
    }

    @Test
    void thePrintOptionsChangeTheLanguageTheInstructionAndTheFooter() throws Exception {
        UUID batch = createBatch(12, 12, "ACTIVATION", null);

        try (PDDocument pdf = Loader.loadPDF(pdf(ownerA, batch))) {
            String text = new PDFTextStripper().getText(pdf).replace("\n", " ");
            assertThat(text).contains("Mã kích hoạt").contains("Quét QR · đăng nhập · bấm Kích hoạt").contains("Trang 1/2").contains("Trang 2/2").contains("moovpark.com");
        }
        try (PDDocument pdf = Loader.loadPDF(pdf(ownerA, batch, "lang", "en", "instruction", "Scan, then tap Activate"))) {
            String text = new PDFTextStripper().getText(pdf).replace("\n", " ");
            assertThat(text).contains("Activation code").contains("Valid for 12 months from activation").contains("Scan, then tap Activate")
                    .contains("Page 1/2").contains("Batch #").doesNotContain("Mã kích hoạt").doesNotContain("Quét QR · đăng nhập");
        }
        // Dòng hướng dẫn chỉ toàn khoảng trắng coi như trống: in câu mặc định.
        try (PDDocument pdf = Loader.loadPDF(pdf(ownerA, batch, "instruction", "   "))) {
            assertThat(new PDFTextStripper().getText(pdf)).contains("Quét QR · đăng nhập · bấm Kích hoạt");
        }
        // Dòng hướng dẫn dài hơn mức cho phép, hay ngôn ngữ lạ: từ chối, không in.
        mvc.perform(get("/api/admin/code-batches/" + batch + "/cards.pdf").param("instruction", "x".repeat(81)).header("X-Forwarded-Host", host("a")).cookie(ownerA))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mvc.perform(get("/api/admin/code-batches/" + batch + "/cards.pdf").param("lang", "fr").header("X-Forwarded-Host", host("a")).cookie(ownerA))
                .andExpect(status().isBadRequest());
        // Lượt bị từ chối vì tham số không tốn hạn mức xuất của trung tâm.
        for (int i = 0; i < 40; i++) {
            mvc.perform(get("/api/admin/code-batches/" + batch + "/cards.pdf").param("lang", "fr").header("X-Forwarded-Host", host("a")).cookie(ownerA))
                    .andExpect(status().isBadRequest());
        }
        pdf(ownerA, batch);
    }

    @Test
    void theWorldPictureAndTheCutLinesAreOptional() throws Exception {
        UUID batch = createBatch(3, 12, "ACTIVATION", null);
        jdbc.update("UPDATE courses SET world = 'sky' WHERE id = ?", courseA);

        // Mặc định: bản cũ (có đường cắt, không ảnh).
        try (PDDocument pdf = Loader.loadPDF(pdf(ownerA, batch))) {
            assertThat(images(pdf)).isZero();
            assertThat(contentOf(pdf)).contains("] 0 d");
        }
        try (PDDocument pdf = Loader.loadPDF(pdf(ownerA, batch, "world", "true", "cutLines", "false"))) {
            assertThat(images(pdf)).isEqualTo(1);
            assertThat(contentOf(pdf)).doesNotContain("] 0 d");
            // Ảnh thêm vào góc thẻ không làm mất QR: cả 3 mã vẫn quét được.
            assertThat(decodeQrCodes(pdf, 0, 3)).hasSize(3);
        }
        // Tên khoá dài vừa một thẻ nhưng không vừa chỗ chừa cho ảnh: cắt "..." để không chạy đè lên ảnh.
        jdbc.update("UPDATE courses SET title = 'Cambridge Movers Advanced Course (Preparation)' WHERE id = ?", courseA);
        try (PDDocument pdf = Loader.loadPDF(pdf(ownerA, batch, "world", "true"))) {
            assertThat(new PDFTextStripper().getText(pdf)).contains("...").doesNotContain("Preparation)");
        }
        try (PDDocument pdf = Loader.loadPDF(pdf(ownerA, batch))) {
            assertThat(new PDFTextStripper().getText(pdf)).contains("Preparation)");
        }
        // Khoá chưa chọn thế giới: bật ảnh cũng không lỗi, chỉ không có ảnh để in.
        jdbc.update("UPDATE courses SET world = NULL WHERE id = ?", courseA);
        try (PDDocument pdf = Loader.loadPDF(pdf(ownerA, batch, "world", "true"))) {
            assertThat(images(pdf)).isZero();
        }
    }

    /** Số ảnh (XObject) trên trang đầu: một ảnh thế giới dùng chung cho mọi thẻ, nên là 1 dù có nhiều thẻ. */
    private static int images(PDDocument pdf) {
        int count = 0;
        for (var name : pdf.getPage(0).getResources().getXObjectNames()) {
            count++;
        }
        return count;
    }

    private static String contentOf(PDDocument pdf) throws Exception {
        try (var in = pdf.getPage(0).getContents()) {
            return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.ISO_8859_1);
        }
    }

    // ── PDF ───────────────────────────────────────────────────────────────────

    @Test
    void pdfHasTenCardsPerPageAndEveryQrDecodesToTheActivationLink() throws Exception {
        UUID batch = createBatch(12, 12, "ACTIVATION", null);
        List<String> codes = jdbc.queryForList("SELECT code FROM activation_codes WHERE batch_id = ? ORDER BY seq", String.class, batch);

        MvcResult result = export(teacherA, "a", batch, "cards.pdf").andExpect(status().isOk()).andReturn();

        assertThat(result.getResponse().getContentType()).isEqualTo("application/pdf");
        assertThat(result.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
        try (PDDocument pdf = Loader.loadPDF(result.getResponse().getContentAsByteArray())) {
            assertThat(pdf.getNumberOfPages()).isEqualTo(2);
            String text = new PDFTextStripper().getText(pdf);
            assertThat(text).contains("Center center-a").contains("Cambridge Starters").contains("Hạn dùng 12 tháng kể từ khi kích hoạt");

            Set<String> decoded = new HashSet<>();
            for (int page = 0; page < pdf.getNumberOfPages(); page++) {
                int cards = Math.min(10, 12 - page * 10);
                decoded.addAll(decodeQrCodes(pdf, page, cards));
            }
            assertThat(decoded).hasSize(12);
            for (String code : codes) {
                assertThat(decoded).anyMatch(url -> url.endsWith("/activate?code=" + display(code)) && url.startsWith("http") && url.contains("center-a."));
                assertThat(text.replace("\n", " ")).contains(display(code).substring(0, 9)).contains(display(code).substring(10));
            }
        }
        assertThat(jdbc.queryForObject("SELECT payload->>'format' FROM audit_log WHERE action = 'code.export'", String.class)).isEqualTo("pdf");
    }

    @Test
    void pdfPrintsOnlyCodesThatCanStillBeUsed() throws Exception {
        UUID batch = createBatch(4, 6, "ACTIVATION", null);
        jdbc.update("UPDATE activation_codes SET status = 'ACTIVATED', activated_at = now() WHERE batch_id = ? AND seq = 1", batch);
        jdbc.update("UPDATE activation_codes SET status = 'CANCELLED', cancelled_at = now() WHERE batch_id = ? AND seq = 2", batch);
        List<String> usable = jdbc.queryForList("SELECT code FROM activation_codes WHERE batch_id = ? AND status = 'AVAILABLE' ORDER BY seq", String.class, batch);

        byte[] bytes = export(ownerA, "a", batch, "cards.pdf").andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();

        try (PDDocument pdf = Loader.loadPDF(bytes)) {
            Set<String> decoded = new HashSet<>(decodeQrCodes(pdf, 0, 2));
            assertThat(decoded).hasSize(2);
            assertThat(decoded).allMatch(url -> usable.stream().anyMatch(c -> url.endsWith(display(c))));
        }

        jdbc.update("UPDATE activation_codes SET status = 'CANCELLED', cancelled_at = now() WHERE batch_id = ? AND status = 'AVAILABLE'", batch);
        export(ownerA, "a", batch, "cards.pdf").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NO_CODES_TO_PRINT"));
    }

    @Test
    void aBatchCountedFromIssueDateShowsItsEndDateOnTheCardInTheCenterTimezone() throws Exception {
        UUID batch = createBatch(1, 3, "ISSUE", null);
        // 2027-01-31 18:00 UTC là 01/02/2027 01:00 ở Asia/Ho_Chi_Minh.
        jdbc.update("UPDATE code_batches SET expires_at = '2027-01-31T18:00:00Z' WHERE id = ?", batch);

        byte[] bytes = export(ownerA, "a", batch, "cards.pdf").andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();

        try (PDDocument pdf = Loader.loadPDF(bytes)) {
            assertThat(new PDFTextStripper().getText(pdf).replace("\n", " ")).contains("đến hết ngày 01/02/2027");
        }
    }

    @Test
    void theTypedFallbackLinkIsNeverTruncatedEvenForTheLongestSlug() throws Exception {
        UUID batch = createBatch(1, 12, "ACTIVATION", null);
        String slug = "a" + "b".repeat(38) + "c";
        jdbc.update("UPDATE centers SET slug = ? WHERE id = ?", slug, centerA);

        byte[] bytes = mvc.perform(get("/api/admin/code-batches/" + batch + "/cards.pdf").header("X-Forwarded-Host", slug + ".app.moovpark.com").cookie(ownerA))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();

        try (PDDocument pdf = Loader.loadPDF(bytes)) {
            assertThat(new PDFTextStripper().getText(pdf).replace("\n", " ")).contains(slug + ".app.moovpark.com/activate");
        }
    }

    @Test
    void namesWithEmojiNewlinesOrHugeLengthDoNotBreakThePdf() throws Exception {
        jdbc.update("UPDATE centers SET name = ? WHERE id = ?", "Trung tâm 😀 漢字\nDòng hai " + "rất dài ".repeat(20), centerA);
        jdbc.update("UPDATE courses SET title = ? WHERE id = ?", "Khoá\t\"học\" 🎉 " + "x".repeat(150), courseA);
        UUID batch = createBatch(2, 12, "ACTIVATION", null);

        byte[] bytes = export(ownerA, "a", batch, "cards.pdf").andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();

        try (PDDocument pdf = Loader.loadPDF(bytes)) {
            assertThat(pdf.getNumberOfPages()).isEqualTo(1);
            assertThat(decodeQrCodes(pdf, 0, 2)).hasSize(2);
        }
    }

    // ── Quyền và trung tâm khác ───────────────────────────────────────────────

    @Test
    void centerBCannotExportCenterAsBatchAndAnonymousCannotExportAtAll() throws Exception {
        UUID batch = createBatch(2, 12, "ACTIVATION", null);

        for (String file : List.of("export.xlsx", "cards.pdf")) {
            // Trên host của B, dùng id lô của A: như không tồn tại.
            export(ownerB, "b", batch, file).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CODE_BATCH_NOT_FOUND"));
            // Trên host của A: B không phải thành viên.
            export(ownerB, "a", batch, file).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_A_MEMBER"));
            mvc.perform(get("/api/admin/code-batches/" + batch + "/" + file).header("X-Forwarded-Host", host("a")))
                    .andExpect(status().isUnauthorized());
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'code.export'", Long.class)).isZero();
    }

    @Test
    void exportsAreRateLimitedPerCenter() throws Exception {
        UUID batch = createBatch(1, 12, "ACTIVATION", null);

        for (int i = 0; i < 30; i++) {
            export(ownerA, "a", batch, "export.xlsx").andExpect(status().isOk());
        }
        export(ownerA, "a", batch, "export.xlsx").andExpect(status().isTooManyRequests());
        export(ownerA, "a", batch, "cards.pdf").andExpect(status().isTooManyRequests());
        // Trung tâm khác có bộ đếm riêng.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'code.export'", Long.class)).isEqualTo(30);
    }

    // ── Tiện ích ──────────────────────────────────────────────────────────────

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private static String display(String code) {
        return CodeFormat.display(code);
    }

    private Cookie member(UUID centerId, String email, String role) throws Exception {
        UUID id = fixtures.createStaff(email, "NONE");
        fixtures.addMember(centerId, id, role, "ACTIVE");
        return fixtures.login(email);
    }

    private UUID createCourse(String title) throws Exception {
        MvcResult r = mvc.perform(post("/api/admin/courses").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("title", title))))
                .andExpect(status().isCreated()).andReturn();
        return UUID.fromString(json.readTree(r.getResponse().getContentAsString()).get("id").asText());
    }

    private UUID createBatch(int quantity, int months, String validityFrom, String label) throws Exception {
        Map<String, Object> request = new java.util.HashMap<>();
        request.put("courseId", courseA);
        request.put("quantity", quantity);
        request.put("durationMonths", months);
        request.put("validityFrom", validityFrom);
        request.put("label", label);
        request.put("requestId", UUID.randomUUID());
        MvcResult r = mvc.perform(post("/api/admin/code-batches").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request)))
                .andExpect(status().isCreated()).andReturn();
        JsonNode body = json.readTree(r.getResponse().getContentAsString());
        return UUID.fromString(body.get("id").asText());
    }

    private ResultActions export(Cookie by, String hostSuffix, UUID batch, String file) throws Exception {
        return mvc.perform(get("/api/admin/code-batches/" + batch + "/" + file).header("X-Forwarded-Host", host(hostSuffix)).cookie(by));
    }

    /** Gộp mọi file XML trong .xlsx (là một file zip) thành một chuỗi để tìm nội dung. */
    private static String unzipAll(byte[] xlsx) throws Exception {
        // fastexcel ghi zip kiểu streaming (kích thước nằm sau dữ liệu): ZipInputStream từ chối, ZipFile đọc được.
        Path file = Files.createTempFile("export", ".xlsx");
        try {
            Files.write(file, xlsx);
            StringBuilder all = new StringBuilder();
            try (ZipFile zip = new ZipFile(file.toFile())) {
                for (ZipEntry entry : java.util.Collections.list(zip.entries())) {
                    try (InputStream in = zip.getInputStream(entry)) {
                        all.append(new String(in.readAllBytes(), StandardCharsets.UTF_8));
                    }
                }
            }
            // fastexcel viết chữ ngoài ASCII dạng &#x1edb;.
            return HtmlUtils.htmlUnescape(all.toString());
        } finally {
            Files.delete(file);
        }
    }

    /**
     * Cắt từng thẻ (lưới 2 x 5, lề 10 mm, như CodeExportWriter) rồi giải mã QR riêng từng thẻ, thử lại ở DPI khác khi reader
     * trượt (xem {@link #DPIS}). Quét cả trang một lượt bằng multi-reader còn hay bỏ sót hơn.
     *
     * @param cards số thẻ có trên trang này, theo thứ tự trái sang phải, trên xuống dưới
     */
    private static List<String> decodeQrCodes(PDDocument pdf, int pageIndex, int cards) throws Exception {
        PDFRenderer renderer = new PDFRenderer(pdf);
        // Chỉ dựng lại trang ở DPI khác khi có thẻ trượt, nên trường hợp thường chỉ tốn một lần dựng.
        BufferedImage[] pages = new BufferedImage[DPIS.length];
        List<String> texts = new java.util.ArrayList<>();
        for (int i = 0; i < cards; i++) {
            String text = null;
            ReaderException last = null;
            for (int d = 0; d < DPIS.length && text == null; d++) {
                if (pages[d] == null) {
                    pages[d] = renderer.renderImageWithDPI(pageIndex, DPIS[d]);
                }
                try {
                    text = decodeCard(pages[d], DPIS[d], i);
                } catch (ReaderException e) {
                    last = e;
                }
            }
            if (text == null) {
                throw new AssertionError("Thẻ thứ " + i + " không đọc được ở mọi mức DPI " + java.util.Arrays.toString(DPIS), last);
            }
            texts.add(text);
        }
        return texts;
    }

    private static String decodeCard(BufferedImage page, int dpi, int index) throws ReaderException {
        double px = dpi / 72.0;
        double margin = 28.35 * px;
        double cardW = page.getWidth() / 2.0 - margin;
        double cardH = (page.getHeight() - 2 * margin) / 5;
        int x = (int) (margin + (index % 2) * cardW);
        int y = (int) (margin + (index / 2) * cardH);
        BufferedImage card = page.getSubimage(x, y, (int) cardW, (int) cardH);
        int[] pixels = card.getRGB(0, 0, card.getWidth(), card.getHeight(), null, 0, card.getWidth());
        BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(card.getWidth(), card.getHeight(), pixels)));
        return new QRCodeReader().decode(bitmap, Map.of(DecodeHintType.TRY_HARDER, Boolean.TRUE)).getText();
    }
}
