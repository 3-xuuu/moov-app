package com.moovpark.moovapp.shop.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import jakarta.servlet.http.Cookie;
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

import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockMultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Trang giới thiệu khoá (phần tự dựng): chặng và tên bài từ bản xuất bản mới nhất, không có bài thi; khoá chưa xuất bản và trung tâm khác là 404. */
@SpringBootTest
@AutoConfigureMockMvc
class CourseLandingIT {

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    final ObjectMapper json = new ObjectMapper();

    UUID course;
    Cookie owner;
    static final String HOST = "center-a.app.moovpark.com";
    UUID staffId;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM rate_limits");
        StaffFixtures staff = new StaffFixtures(mvc, jdbc, encoder);
        UUID center = staff.createCenter("center-a");
        staff.createCenter("center-b");
        staffId = staff.createStaff("owner-a@example.com", "NONE");
        staff.addMember(center, staffId, "OWNER", "ACTIVE");
        owner = staff.login("owner-a@example.com");
        String body = mvc.perform(post("/api/admin/courses").header("X-Forwarded-Host", "center-a.app.moovpark.com").header("Origin", StaffFixtures.ORIGIN).cookie(owner)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("title", "Scratch"))))
                .andReturn().getResponse().getContentAsString();
        course = UUID.fromString(json.readTree(body).get("id").asText());
        jdbc.update("UPDATE courses SET published_at = now(), age_min = 8, age_max = 12 WHERE id = ?", course);
        String snapshot = """
                {"modules":[{"id":"00000000-0000-0000-0000-0000000000a1","title":"Chặng 1","lessons":[
                {"id":"00000000-0000-0000-0000-0000000000b1","title":"Tên nhảy múa","kind":"STANDARD"},{"id":"00000000-0000-0000-0000-0000000000b2","title":"Thi thử","kind":"EXAM"},
                {"id":"00000000-0000-0000-0000-0000000000b3","title":"Thi chứng chỉ","kind":"EXAM","examRole":"CERT"},{"id":"00000000-0000-0000-0000-0000000000b4","title":"Dự án tốt nghiệp","kind":"STANDARD","capstone":true}]},
                {"id":"00000000-0000-0000-0000-0000000000a2","title":"Chỉ có bài thi","lessons":[{"id":"00000000-0000-0000-0000-0000000000b5","title":"Thi","kind":"EXAM"}]}]}""";
        jdbc.update("INSERT INTO course_versions (center_id, course_id, version, snapshot, published_by) VALUES (?, ?, 1, CAST(? AS jsonb), ?)", center, course, snapshot, staffId);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void theLandingListsLessonsWithoutExamsAndFlagsCertificateAndCapstone() throws Exception {
        mvc.perform(get("/api/public/shop/centers/center-a/courses/" + course + "/landing").header("X-Forwarded-Host", "app.moovpark.com"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Scratch")).andExpect(jsonPath("$.ageMin").value(8))
                .andExpect(jsonPath("$.hasCertificate").value(true)).andExpect(jsonPath("$.hasCapstone").value(true))
                .andExpect(jsonPath("$.chapters.length()").value(1)).andExpect(jsonPath("$.chapters[0].lessons.length()").value(1))
                .andExpect(jsonPath("$.chapters[0].lessons[0]").value("Tên nhảy múa"))
                // Phần giới thiệu (trang phụ huynh): mọi chặng, kể cả bài thi, kèm vai trò đề thi và cờ dự án tốt nghiệp.
                .andExpect(jsonPath("$.intro.stages.length()").value(2)).andExpect(jsonPath("$.intro.stages[0].lessons.length()").value(4))
                .andExpect(jsonPath("$.intro.stages[0].lessons[2].examRole").value("CERT")).andExpect(jsonPath("$.intro.stages[0].lessons[3].capstone").value(true))
                .andExpect(jsonPath("$.intro.overview.stats.lessonsTotal").value(5));
    }

    @Test
    void anUnreadableSnapshotDoesNotBreakTheLanding() throws Exception {
        jdbc.update("UPDATE course_versions SET snapshot = '{\"modules\":[{\"title\":\"Không có id\",\"lessons\":[{\"title\":\"A\",\"kind\":\"STANDARD\"}]}]}'::jsonb WHERE course_id = ?", course);
        mvc.perform(get("/api/public/shop/centers/center-a/courses/" + course + "/landing").header("X-Forwarded-Host", "app.moovpark.com"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Scratch")).andExpect(jsonPath("$.intro").doesNotExist());
    }

    @Test
    void anUnpublishedCourseOrAnotherCenterIs404() throws Exception {
        mvc.perform(get("/api/public/shop/centers/center-b/courses/" + course + "/landing").header("X-Forwarded-Host", "app.moovpark.com")).andExpect(status().isNotFound());
        jdbc.update("UPDATE courses SET published_at = NULL WHERE id = ?", course);
        mvc.perform(get("/api/public/shop/centers/center-a/courses/" + course + "/landing").header("X-Forwarded-Host", "app.moovpark.com")).andExpect(status().isNotFound());
    }

    private org.springframework.test.web.servlet.ResultActions overview(String language, Object description) throws Exception {
        Map<String, Object> body = new java.util.HashMap<>();
        body.put("description", description);
        return mvc.perform(put("/api/admin/courses/" + course + "/overview").param("language", language).header("X-Forwarded-Host", HOST).header("Origin", StaffFixtures.ORIGIN).cookie(owner)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private org.springframework.test.web.servlet.ResultActions publicPage(String lang) throws Exception {
        return mvc.perform(get("/api/public/shop/centers/center-a/courses/" + course + "/landing").param("lang", lang).header("X-Forwarded-Host", "app.moovpark.com")).andExpect(status().isOk());
    }

    @Test
    void theDescriptionIsEditedPerLanguageAndThePublicPageFollowsTheReaderLanguage() throws Exception {
        jdbc.update("UPDATE courses SET teaching_language = 'vi', extra_languages = '{en}' WHERE id = ?", course);
        jdbc.update("UPDATE course_versions SET snapshot = jsonb_set(snapshot, '{languages}', '[\"vi\",\"en\"]') WHERE course_id = ?", course);
        overview("vi", "  Mô tả gốc  ").andExpect(status().isOk()).andExpect(jsonPath("$.description").value("Mô tả gốc"));
        // Chưa dịch thì trang tiếng Anh hiện mô tả gốc.
        publicPage("en").andExpect(jsonPath("$.intro.language").value("en")).andExpect(jsonPath("$.description").value("Mô tả gốc"));
        overview("en", "English description").andExpect(status().isOk())
                .andExpect(jsonPath("$.description").value("English description")).andExpect(jsonPath("$.baseDescription").value("Mô tả gốc"));
        publicPage("en").andExpect(jsonPath("$.description").value("English description"));
        publicPage("vi").andExpect(jsonPath("$.description").value("Mô tả gốc"));
        // Không gửi mô tả thì giữ nguyên; gửi trống là xoá bản dịch.
        overview("en", null).andExpect(jsonPath("$.description").value("English description"));
        overview("en", " ").andExpect(jsonPath("$.description").doesNotExist());
        publicPage("en").andExpect(jsonPath("$.description").value("Mô tả gốc"));
        overview("vi", "x".repeat(2001)).andExpect(status().isBadRequest());
    }

    /** Tên khoá đọc sống từ course_texts; tên chặng, bài lấy bản dịch trong bản xuất bản, xét riêng từng ô: tiếng người xem, tiếng Anh, chữ gốc. */
    @Test
    void theTitleAndTheChaptersFollowTheReaderLanguage() throws Exception {
        jdbc.update("UPDATE courses SET teaching_language = 'vi', extra_languages = '{en,fr}' WHERE id = ?", course);
        jdbc.update("""
                UPDATE course_versions SET snapshot = jsonb_set(jsonb_set(jsonb_set(snapshot, '{languages}', '["vi","en","fr"]'),
                       '{modules,0,texts}', '{"en":{"title":"Stage one"},"fr":{"title":"Étape un"}}'),
                       '{modules,0,lessons,0,texts}', '{"en":{"title":"Dancing sprite"}}') WHERE course_id = ?""", course);
        jdbc.update("INSERT INTO course_texts (course_id, lang, title) VALUES (?, 'en', 'Scratch for kids')", course);
        publicPage("en").andExpect(jsonPath("$.title").value("Scratch for kids")).andExpect(jsonPath("$.chapters[0].title").value("Stage one"))
                .andExpect(jsonPath("$.chapters[0].lessons[0]").value("Dancing sprite"));
        publicPage("fr").andExpect(jsonPath("$.title").value("Scratch for kids")).andExpect(jsonPath("$.chapters[0].title").value("Étape un"))
                .andExpect(jsonPath("$.chapters[0].lessons[0]").value("Dancing sprite"));
        // Trang khoá trên web đọc intro (không đọc chapters): khoá mới dịch dở sang tiếng Pháp thì ô thiếu phải là tiếng Anh, không phải tiếng Việt.
        jdbc.update("INSERT INTO course_modules (center_id, course_id, title, position, theme, outcome) SELECT center_id, id, 'Chặng 1', 1, 'Chủ đề', 'Kết quả' FROM courses WHERE id = ?", course);
        jdbc.update("INSERT INTO module_texts (module_id, lang, theme, outcome) SELECT id, 'en', 'Theme', 'Outcome' FROM course_modules WHERE course_id = ?", course);
        jdbc.update("INSERT INTO module_texts (module_id, lang, theme) SELECT id, 'fr', 'Thème' FROM course_modules WHERE course_id = ?", course);
        jdbc.update("UPDATE courses SET overview = '{\"skills\":[{\"title\":\"Kỹ năng\",\"body\":\"\"}]}' WHERE id = ?", course);
        jdbc.update("UPDATE course_texts SET overview = '{\"skills\":[{\"title\":\"Skill\",\"body\":\"\"}]}' WHERE course_id = ? AND lang = 'en'", course);
        publicPage("fr").andExpect(jsonPath("$.intro.language").value("fr")).andExpect(jsonPath("$.intro.stages[0].title").value("Étape un"))
                .andExpect(jsonPath("$.intro.stages[0].lessons[0].title").value("Dancing sprite")).andExpect(jsonPath("$.intro.overview.stages[0].theme").value("Thème"))
                .andExpect(jsonPath("$.intro.overview.stages[0].outcome").value("Outcome")).andExpect(jsonPath("$.intro.overview.skills[0].title").value("Skill"));
        publicPage("vi").andExpect(jsonPath("$.intro.overview.stages[0].theme").value("Chủ đề")).andExpect(jsonPath("$.intro.overview.skills[0].title").value("Kỹ năng"));
        for (String base : new String[]{"vi", "de"}) {
            publicPage(base).andExpect(jsonPath("$.title").value("Scratch")).andExpect(jsonPath("$.chapters[0].title").value("Chặng 1"))
                    .andExpect(jsonPath("$.chapters[0].lessons[0]").value("Tên nhảy múa"));
        }
        // Gỡ tiếng Anh ở Studio mà chưa xuất bản lại: tên khoá vẫn tiếng Anh như chương và bài.
        jdbc.update("UPDATE course_versions SET snapshot = jsonb_set(snapshot, '{texts}', '{\"en\":{\"title\":\"Scratch for kids\"}}') WHERE course_id = ?", course);
        jdbc.update("DELETE FROM course_texts WHERE course_id = ? AND lang = 'en'", course);
        jdbc.update("UPDATE courses SET extra_languages = '{fr}' WHERE id = ?", course);
        publicPage("en").andExpect(jsonPath("$.title").value("Scratch for kids")).andExpect(jsonPath("$.chapters[0].title").value("Stage one"));
    }

    private org.springframework.test.web.servlet.ResultActions save(String body) throws Exception {
        return mvc.perform(put("/api/admin/shop/landings/" + course).header("X-Forwarded-Host", HOST).header("Origin", StaffFixtures.ORIGIN).cookie(owner)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private byte[] png(int w, int h) throws Exception {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    @Test
    void theOwnerAddsTheirOwnContentAndItShowsOnThePublicPage() throws Exception {
        save("""
                {"intro":"Khoá học cho bé thích làm game","phone":"+84 912 345 678","zaloUrl":"https://zalo.me/0912345678","graderName":"Cô Lan","graderBio":"Giáo viên tin học lâu năm",
                 "testimonials":[{"quote":"Con em rất thích học và tự làm được game","author":"Mẹ bé An"}]}""").andExpect(status().isOk()).andExpect(jsonPath("$.content.intro").value("Khoá học cho bé thích làm game"));
        mvc.perform(multipart(HttpMethod.PUT, "/api/admin/shop/landings/" + course + "/images/hero").file(new MockMultipartFile("file", "a.png", "image/png", png(800, 500)))
                .header("X-Forwarded-Host", HOST).header("Origin", StaffFixtures.ORIGIN).cookie(owner)).andExpect(status().isOk()).andExpect(jsonPath("$.content.images.hero").isNotEmpty());
        mvc.perform(get("/api/public/shop/centers/center-a/courses/" + course + "/landing").header("X-Forwarded-Host", "app.moovpark.com"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.custom.graderName").value("Cô Lan")).andExpect(jsonPath("$.custom.testimonials[0].author").value("Mẹ bé An"))
                .andExpect(jsonPath("$.custom.images.hero").isNotEmpty());
    }

    @Test
    void textWithAContactImagesThatAreNotImagesAndBadSlotsAreRejected() throws Exception {
        save("{\"intro\":\"Gọi ngay 0912345678 để được giảm giá\"}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("LANDING_TEXT_INVALID"));
        save("{\"zaloUrl\":\"https://evil.example/x\"}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ZALO_INVALID"));
        mvc.perform(multipart(HttpMethod.PUT, "/api/admin/shop/landings/" + course + "/images/hero").file(new MockMultipartFile("file", "a.png", "image/png", "not an image".getBytes()))
                .header("X-Forwarded-Host", HOST).header("Origin", StaffFixtures.ORIGIN).cookie(owner)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_IMAGE"));
        mvc.perform(multipart(HttpMethod.PUT, "/api/admin/shop/landings/" + course + "/images/evil").file(new MockMultipartFile("file", "a.png", "image/png", png(400, 400)))
                .header("X-Forwarded-Host", HOST).header("Origin", StaffFixtures.ORIGIN).cookie(owner)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SLOT_INVALID"));
    }

    @Test
    void turningThePageOffOrBlockingItMakesThePublicPage404() throws Exception {
        save("{\"enabled\":false}").andExpect(status().isOk());
        mvc.perform(get("/api/public/shop/centers/center-a/courses/" + course + "/landing").header("X-Forwarded-Host", "app.moovpark.com")).andExpect(status().isNotFound());
        save("{\"enabled\":true}").andExpect(status().isOk());
        jdbc.update("UPDATE course_landings SET blocked = true WHERE course_id = ?", course);
        mvc.perform(get("/api/public/shop/centers/center-a/courses/" + course + "/landing").header("X-Forwarded-Host", "app.moovpark.com")).andExpect(status().isNotFound());
    }

    @Test
    void anotherCenterCannotReadOrEditTheLanding() throws Exception {
        mvc.perform(get("/api/admin/shop/landings/" + course).header("X-Forwarded-Host", "center-b.app.moovpark.com").cookie(owner)).andExpect(status().isForbidden());
    }
}
