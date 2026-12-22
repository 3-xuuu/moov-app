package com.moovpark.moovapp.certificate.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.shared.crypto.TokenCodec;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.StudentFixtures;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Chứng chỉ (Nhóm 11, K6): chỉ cấp khi thi chứng chỉ đạt VÀ dự án tốt nghiệp được duyệt, tên do phụ huynh nhập (chế độ phụ huynh), mã công khai tra được ở trang xác thực mà không lộ dữ liệu
 * cá nhân, sửa tên một lần, PDF, và chủ trung tâm thu hồi (trung tâm khác không thu hồi được).
 */
@SpringBootTest
@AutoConfigureMockMvc
class CertificateIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String TEXT = "{\"type\":\"TEXT\",\"markdown\":\"Đề\"}";
    private static final String MCQ = "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"Đúng\",\"correct\":true},{\"id\":\"b\",\"text\":\"Sai\"}]}";
    private static final String DESIGN = "{\"components\":[{\"id\":\"Button1\",\"type\":\"Button\",\"parent\":null,\"props\":{\"Text\":\"Bấm\"}}]}";
    private static final String APP = "{\"prompt\":[" + TEXT + "],\"design\":" + DESIGN + ",\"blocks\":[],\"rubric\":{\"requiredComponents\":[\"Button\"],\"requiredEvents\":[],\"minBlocks\":0},"
            + "\"imageMediaIds\":[],\"audioMediaIds\":[],\"explanation\":\"x\"}";

    @Autowired
    com.moovpark.moovapp.shared.crypto.PiiCipher pii;
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    @Autowired EmailOutbox outbox;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    Cookie ownerB;
    StudentFixtures students;
    StudentFixtures.Browser anna;
    UUID course;
    UUID certLesson;
    UUID q1;
    UUID q2;
    UUID capstoneLesson;
    UUID app;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM rate_limits");
        jdbc.update("UPDATE platform_settings SET value = '100' WHERE key IN ('exam.starts_per_hour', 'certificate.verifies_per_minute')");
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        ownerA = owner(fixtures, centerA, "owner-a@example.com");
        ownerB = owner(fixtures, centerB, "owner-b@example.com");
        students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);
        course = UUID.fromString(body(staff(post(base("")), Map.of("title", "Xưởng App")).andExpect(status().isCreated())).get("id").asText());
        UUID module = UUID.fromString(body(staff(post(base("/modules")), Map.of("title", "Chặng 4")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        certLesson = lessonIn(module, "Thi chứng chỉ", "EXAM");
        q1 = activity(certLesson, "MCQ", MCQ);
        q2 = activity(certLesson, "MCQ", MCQ);
        examConfig(certLesson, "{\"sections\":[],\"scoreScale\":\"NONE\",\"role\":\"CERT\",\"rules\":{\"passScore\":70,\"maxAttempts\":5,\"waitHours\":0,\"minLessonsDone\":0,\"requiresMock\":false}}");
        capstoneLesson = lessonIn(module, "Dự án tốt nghiệp", "STANDARD");
        app = activity(capstoneLesson, "APP_BUILDER", APP);
        mvc.perform(put(base("/lessons/" + capstoneLesson + "/capstone")).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"capstone\":true}")).andExpect(status().isOk());
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
        enroll(anna, centerA);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("UPDATE platform_settings SET value = '20' WHERE key = 'exam.starts_per_hour'");
    }

    @Test
    void theCertificateNeedsAPassedExamAndAnApprovedCapstoneThenTheParentClaimsItWithTheirName() throws Exception {
        // Chưa làm gì: không đủ điều kiện.
        parentList().andExpect(jsonPath("$[0].eligible").value(false)).andExpect(jsonPath("$[0].capstoneStatus").value("NONE"));
        claim("Nguyễn Minh An", true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CERTIFICATE_NOT_ELIGIBLE"));

        // Thi trượt (0 điểm): vẫn không đủ. Thi lại đạt 100 điểm nhưng chưa có dự án tốt nghiệp được duyệt: vẫn chưa.
        takeExam(false);
        parentList().andExpect(jsonPath("$[0].eligible").value(false)).andExpect(jsonPath("$[0].bestPercent").value(0.0));
        takeExam(true);
        parentList().andExpect(jsonPath("$[0].eligible").value(false)).andExpect(jsonPath("$[0].bestPercent").value(100.0)).andExpect(jsonPath("$[0].grade").value("EXCELLENT"));
        claim("Nguyễn Minh An", true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CERTIFICATE_NOT_ELIGIBLE"));

        approveCapstone();
        parentList().andExpect(jsonPath("$[0].eligible").value(true)).andExpect(jsonPath("$[0].capstoneStatus").value("APPROVED"));

        // Cần chế độ phụ huynh; tên có liên kết hay quá ngắn bị từ chối.
        mvc.perform(get("/api/student/parent/certificates").header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("PARENT_LOCKED"));
        claim("http://xau.example Nguyễn", true).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("HOLDER_NAME_INVALID"));
        claim("A", true).andExpect(status().isBadRequest());

        JsonNode cert = body(claim("Nguyễn Minh An", true).andExpect(status().isCreated()).andExpect(jsonPath("$.grade").value("EXCELLENT")).andExpect(jsonPath("$.score").value(100))
                .andExpect(jsonPath("$.nameEditable").value(true)).andExpect(jsonPath("$.publicCode").value(org.hamcrest.Matchers.matchesPattern("MP-[A-Z0-9]{4}-[A-Z0-9]{4}-[A-Z0-9]{4}"))));
        UUID id = UUID.fromString(cert.get("id").asText());
        String code = cert.get("publicCode").asText();
        claim("Nguyễn Minh An", true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CERTIFICATE_EXISTS"));

        // Trang xác thực công khai (không đăng nhập, không host): chỉ tên, khoá, xếp loại, ngày cấp, trạng thái; không có điểm, tuổi, email, ảnh.
        mvc.perform(get("/api/public/certificates/" + code)).andExpect(status().isOk()).andExpect(header().string("X-Robots-Tag", "noindex, nofollow")).andExpect(jsonPath("$.status").value("VALID"))
                .andExpect(jsonPath("$.holderName").value("Nguyễn Minh An")).andExpect(jsonPath("$.courseTitle").value("Xưởng App")).andExpect(jsonPath("$.grade").value("EXCELLENT"))
                .andExpect(jsonPath("$.showProject").value(true)).andExpect(jsonPath("$.score").doesNotExist()).andExpect(jsonPath("$.studentId").doesNotExist()).andExpect(jsonPath("$.email").doesNotExist());
        mvc.perform(get("/api/public/certificates/" + code.toLowerCase())).andExpect(status().isOk());
        mvc.perform(get("/api/public/certificates/MP-AAAA-BBBB-CCCC")).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CERTIFICATE_NOT_FOUND"));
        mvc.perform(get("/api/public/certificates/not-a-code")).andExpect(status().isNotFound());

        // PDF: đúng loại, bắt đầu bằng %PDF, dung lượng hợp lý (font nhúng).
        byte[] pdf = mvc.perform(get("/api/student/parent/certificates/" + id + "/pdf").header("X-Forwarded-Host", host("a")).cookie(anna.cookies()).cookie(unlocked(anna))).andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF)).andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(pdf, 0, 4, java.nio.charset.StandardCharsets.US_ASCII)).isEqualTo("%PDF");
        assertThat(pdf.length).isGreaterThan(5_000);
        // Hai bản riêng, cùng mã: tên file phân biệt ngôn ngữ; không nói gì thì là bản tiếng Việt.
        for (String[] pair : new String[][]{{"?lang=en", "-en.pdf"}, {"?lang=vi", "-vi.pdf"}, {"", "-vi.pdf"}}) {
            mvc.perform(get("/api/student/parent/certificates/" + id + "/pdf" + pair[0]).header("X-Forwarded-Host", host("a")).cookie(anna.cookies()).cookie(unlocked(anna))).andExpect(status().isOk())
                    .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString(code + pair[1])));
        }

        // Sửa tên một lần; lần hai bị khoá. Bật tắt hiện dự án thì sửa được mãi.
        patch(id, "{\"holderName\":\"Nguyễn Minh Anh\"}").andExpect(status().isOk()).andExpect(jsonPath("$.holderName").value("Nguyễn Minh Anh")).andExpect(jsonPath("$.nameEditable").value(false));
        patch(id, "{\"holderName\":\"Người Khác\"}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CERTIFICATE_NAME_LOCKED"));
        patch(id, "{\"showProject\":false}").andExpect(status().isOk()).andExpect(jsonPath("$.showProject").value(false));
        mvc.perform(get("/api/public/certificates/" + code)).andExpect(jsonPath("$.holderName").value("Nguyễn Minh Anh")).andExpect(jsonPath("$.showProject").value(false));

        // Chủ trung tâm xem; trung tâm B không thấy và không thu hồi được.
        mvc.perform(get("/api/admin/certificates").header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].publicCode").value(code));
        mvc.perform(get("/api/admin/certificates").header("X-Forwarded-Host", host("b")).cookie(ownerB)).andExpect(jsonPath("$.total").value(0));
        revoke("b", ownerB, id, "Thử thu hồi").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CERTIFICATE_NOT_FOUND"));
        revoke("a", ownerA, id, "").andExpect(status().isBadRequest());
        revoke("a", ownerA, id, "Cấp nhầm cho em khác").andExpect(status().isOk()).andExpect(jsonPath("$.revokedReason").value("Cấp nhầm cho em khác"));
        revoke("a", ownerA, id, "Lần hai").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CERTIFICATE_REVOKED"));
        mvc.perform(get("/api/public/certificates/" + code)).andExpect(jsonPath("$.status").value("REVOKED")).andExpect(jsonPath("$.showProject").value(false));
        mvc.perform(get("/api/student/parent/certificates/" + id + "/pdf").header("X-Forwarded-Host", host("a")).cookie(anna.cookies()).cookie(unlocked(anna))).andExpect(status().isConflict());
        // Đã thu hồi thì không tự cấp lại.
        claim("Nguyễn Minh An", true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CERTIFICATE_EXISTS"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action LIKE 'certificate.%'", Long.class)).isEqualTo(4L);
    }

    @Test
    void theGradeFollowsTheBestScoreWithTheSettingBands() throws Exception {
        approveCapstone();
        takeExam(true);
        jdbc.update("UPDATE platform_settings SET value = '100' WHERE key = 'certificate.excellent_from'");
        parentList().andExpect(jsonPath("$[0].grade").value("EXCELLENT"));
        jdbc.update("UPDATE platform_settings SET value = '101' WHERE key = 'certificate.excellent_from'");
        parentList().andExpect(jsonPath("$[0].grade").value("GOOD"));
        jdbc.update("UPDATE platform_settings SET value = '90' WHERE key = 'certificate.excellent_from'");
    }

    @Test
    void aStudentWithoutTheCourseOrAnotherStudentsCertificateIsNotFound() throws Exception {
        approveCapstone();
        takeExam(true);
        UUID id = UUID.fromString(body(claim("Nguyễn Minh An", false).andExpect(status().isCreated())).get("id").asText());
        StudentFixtures.Browser bea = students.login("student2@example.com", null);
        mvc.perform(get("/api/student/parent/certificates/" + id + "/pdf").header("X-Forwarded-Host", host("a")).cookie(bea.cookies()).cookie(unlocked(bea))).andExpect(status().isNotFound());
        mvc.perform(MockMvcRequestBuilders.patch("/api/student/parent/certificates/" + id).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(bea.cookies()).cookie(unlocked(bea))
                .contentType(MediaType.APPLICATION_JSON).content("{\"showProject\":true}")).andExpect(status().isNotFound());
        mvc.perform(post("/api/student/parent/certificates/" + course).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(bea.cookies()).cookie(unlocked(bea))
                .contentType(MediaType.APPLICATION_JSON).content("{\"holderName\":\"Bé Bea\",\"showProject\":false,\"nameConfirmed\":true}")).andExpect(status().isNotFound());
    }

    @Test
    void theParentSeesTheChildsRealNamePrefilledAndMustConfirmIt() throws Exception {
        jdbc.update("UPDATE students SET display_name_enc = ? WHERE id = ?", pii.encrypt("students.display_name", "Trần Bảo An"), anna.studentId());
        approveCapstone();
        takeExam(true);
        parentList().andExpect(jsonPath("$[0].suggestedName").value("Trần Bảo An"));
        mvc.perform(post("/api/student/parent/certificates/" + course).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies()).cookie(unlocked(anna))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"holderName\":\"Trần Bảo An\",\"showProject\":false}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("NAME_NOT_CONFIRMED"));
        claim("Trần Bảo An", false).andExpect(status().isCreated());
        parentList().andExpect(jsonPath("$[0].suggestedName").doesNotExist());
    }

    @Test
    void theOwnerCorrectsTheNameAndTheLogNeverHoldsIt() throws Exception {
        approveCapstone();
        takeExam(true);
        UUID id = UUID.fromString(body(claim("Nguyễn Minh An", false).andExpect(status().isCreated())).get("id").asText());
        rename("b", ownerB, id, "Kẻ Lạ Mặt", "thử sửa").andExpect(status().isNotFound());
        rename("a", ownerA, id, "x@y.com", "sai").andExpect(status().isBadRequest());
        rename("a", ownerA, id, "Nguyễn Minh Ân", "").andExpect(status().isBadRequest());
        rename("a", ownerA, id, "Nguyễn Minh Ân", "phụ huynh báo sai dấu").andExpect(status().isOk()).andExpect(jsonPath("$.holderName").value("Nguyễn Minh Ân"));
        // Không tính vào lượt tự sửa của phụ huynh.
        parentList().andExpect(jsonPath("$[0].certificate.holderName").value("Nguyễn Minh Ân")).andExpect(jsonPath("$[0].certificate.nameEditable").value(true));
        assertThat(jdbc.queryForObject("SELECT payload::text FROM audit_log WHERE action = 'certificate.rename'", String.class)).contains("phụ huynh báo sai dấu").doesNotContain("Nguyễn");
        revoke("a", ownerA, id, "cấp nhầm").andExpect(status().isOk());
        rename("a", ownerA, id, "Nguyễn Minh An", "đổi lại").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CERTIFICATE_REVOKED"));
    }

    @Test
    void theTemplateIsCopiedWhenIssuedAndBelongsToOneCentre() throws Exception {
        template("a", ownerA).andExpect(status().isOk()).andExpect(jsonPath("$.hasSignature").value(false)).andExpect(jsonPath("$.showLogo").value(false));
        saveTemplate("a", ownerA, "BẰNG KHEN", "#AA0000").andExpect(status().isOk()).andExpect(jsonPath("$.titleVi").value("BẰNG KHEN")).andExpect(jsonPath("$.primaryColor").value("#aa0000"));
        saveTemplate("a", ownerA, "x", "red").andExpect(status().isBadRequest());
        upload("a", ownerA, "signature", png()).andExpect(status().isOk()).andExpect(jsonPath("$.hasSignature").value(true));
        upload("a", ownerA, "stamp", "không phải ảnh".getBytes()).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CERTIFICATE_IMAGE_INVALID"));
        upload("a", ownerA, "other", png()).andExpect(status().isNotFound());
        byte[] preview = mvc.perform(post("/api/admin/certificates/template/preview").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA)
                .contentType(MediaType.APPLICATION_JSON).content(templateBody("Xem thử", "#003366"))).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(preview, 0, 4)).isEqualTo("%PDF");

        // Trung tâm B không thấy mẫu của A, và chủ A không đụng được qua host của B.
        template("b", ownerB).andExpect(status().isOk()).andExpect(jsonPath("$.titleVi").doesNotExist()).andExpect(jsonPath("$.hasSignature").value(false));
        template("b", ownerA).andExpect(status().isForbidden());
        saveTemplate("b", ownerA, "Chiếm", "#000000").andExpect(status().isForbidden());

        approveCapstone();
        takeExam(true);
        UUID id = UUID.fromString(body(claim("Nguyễn Minh An", false).andExpect(status().isCreated())).get("id").asText());
        saveTemplate("a", ownerA, "MẪU MỚI", "#00AA00").andExpect(status().isOk());
        mvc.perform(MockMvcRequestBuilders.delete("/api/admin/certificates/template/images/signature").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA))
                .andExpect(status().isOk()).andExpect(jsonPath("$.hasSignature").value(false));
        assertThat(jdbc.queryForObject("SELECT template ->> 'titleVi' FROM certificates WHERE id = ?", String.class, id)).isEqualTo("BẰNG KHEN");
        assertThat(jdbc.queryForObject("SELECT template ->> 'signatureKey' FROM certificates WHERE id = ?", String.class, id)).startsWith("certificates/" + centerA + "/signature-");
        mvc.perform(get("/api/student/parent/certificates/" + id + "/pdf").header("X-Forwarded-Host", host("a")).cookie(anna.cookies()).cookie(unlocked(anna))).andExpect(status().isOk());
    }

    // ── Trợ giúp ──────────────────────────────────────────────────────────────

    /** Ca người test báo: đã được duyệt dự án ở khoá lập trình, khoá Toán (không có dự án) thì không được tự cấp khi chủ khoá chưa chọn "chỉ cần thi đạt". */
    @Test
    void aCourseWithoutAProjectIssuesNothingUntilItsOwnerChoosesExamOnly() throws Exception {
        approveCapstone();
        UUID coding = course;
        course = UUID.fromString(body(staff(post(base("")), Map.of("title", "Toán")).andExpect(status().isCreated())).get("id").asText());
        UUID math = course;
        UUID module = UUID.fromString(body(staff(post(base("/modules")), Map.of("title", "Chặng 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        certLesson = lessonIn(module, "Thi chứng chỉ Toán", "EXAM");
        q1 = activity(certLesson, "MCQ", MCQ);
        q2 = activity(certLesson, "MCQ", MCQ);
        examConfig(certLesson, "{\"sections\":[],\"scoreScale\":\"NONE\",\"role\":\"CERT\",\"rules\":{\"passScore\":70,\"maxAttempts\":5,\"waitHours\":0,\"minLessonsDone\":0,\"requiresMock\":false}}");

        mvc.perform(get(base("/certificate-rule")).header("X-Forwarded-Host", host("b")).cookie(ownerB)).andExpect(status().isNotFound());
        mvc.perform(put(base("/certificate-rule")).header("X-Forwarded-Host", host("b")).header("Origin", ORIGIN).cookie(ownerB).contentType(MediaType.APPLICATION_JSON).content("{\"examOnly\":true}"))
                .andExpect(status().isNotFound());

        // Chưa chọn cách nhận chứng chỉ: không xuất bản được.
        staff(post(base("/publish")), Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CERT_PROJECT_MISSING"));
        examOnly(true);
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')",
                anna.studentId(), centerA, math);
        takeExam(true);

        // Khoá đã xuất bản từ trước, chưa ai chọn: thi đạt vẫn chưa được cấp, dự án của khoá lập trình không tính sang.
        examOnly(false);
        String toan = "$[?(@.courseId == '" + math + "')]";
        parentList().andExpect(jsonPath(toan + ".eligible").value(false)).andExpect(jsonPath(toan + ".capstoneStatus").value("NOT_CONFIGURED"));
        claim("Nguyễn Minh An", true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CERTIFICATE_NOT_ELIGIBLE"));

        examOnly(true);
        parentList().andExpect(jsonPath(toan + ".eligible").value(true)).andExpect(jsonPath(toan + ".capstoneStatus").value("NOT_REQUIRED"));
        claim("Nguyễn Minh An", true).andExpect(status().isCreated()).andExpect(jsonPath("$.courseTitle").value("Toán"));

        // Khoá lập trình có dự án nhưng chưa thi: vẫn chưa được cấp.
        course = coding;
        parentList().andExpect(jsonPath("$[?(@.courseId == '" + coding + "')].eligible").value(false));
        claim("Nguyễn Minh An", true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CERTIFICATE_NOT_ELIGIBLE"));
    }

    private void examOnly(boolean value) throws Exception {
        staff(put(base("/certificate-rule")), Map.of("examOnly", value)).andExpect(status().isOk()).andExpect(jsonPath("$.examOnly").value(value));
    }

    private void takeExam(boolean right) throws Exception {
        JsonNode state = body(mvc.perform(post("/api/student/courses/" + course + "/lessons/" + certLesson + "/exam/start").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN)
                .cookie(anna.cookies())).andExpect(status().isOk()));
        UUID attempt = UUID.fromString(state.get("attemptId").asText());
        for (UUID q : List.of(q1, q2)) {
            mvc.perform(put("/api/student/exams/" + attempt + "/answers/" + q).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"answer\":{\"optionIds\":[\"" + (right ? "a" : "b") + "\"]}}")).andExpect(status().isNoContent());
        }
        mvc.perform(post("/api/student/exams/" + attempt + "/submit").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())).andExpect(status().isOk());
    }

    private void approveCapstone() throws Exception {
        mvc.perform(put("/api/student/courses/" + course + "/activities/" + app + "/project").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0,\"design\":" + DESIGN + ",\"blocks\":[]}")).andExpect(status().isOk());
        UUID id = UUID.fromString(body(mvc.perform(post("/api/student/courses/" + course + "/capstone").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"description\":\"Ứng dụng nhỏ có một nút bấm của em.\"}")).andExpect(status().isOk())).get("id").asText());
        mvc.perform(put("/api/admin/reports/capstones/" + id).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"scores\":{\"idea\":5,\"technique\":4,\"creativity\":5,\"presentation\":5},\"comment\":\"Tốt\",\"approve\":true}")).andExpect(status().isOk());
    }

    private ResultActions parentList() throws Exception {
        return mvc.perform(get("/api/student/parent/certificates").header("X-Forwarded-Host", host("a")).cookie(anna.cookies()).cookie(unlocked(anna))).andExpect(status().isOk());
    }

    private ResultActions claim(String name, boolean showProject) throws Exception {
        return mvc.perform(post("/api/student/parent/certificates/" + course).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies()).cookie(unlocked(anna))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("holderName", name, "showProject", showProject, "nameConfirmed", true))));
    }

    private ResultActions patch(UUID id, String body) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.patch("/api/student/parent/certificates/" + id).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                .cookie(unlocked(anna)).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions rename(String suffix, Cookie owner, UUID id, String name, String reason) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.patch("/api/admin/certificates/" + id + "/name").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(owner)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("holderName", name, "reason", reason))));
    }

    private ResultActions template(String suffix, Cookie owner) throws Exception {
        return mvc.perform(get("/api/admin/certificates/template").header("X-Forwarded-Host", host(suffix)).cookie(owner));
    }

    private String templateBody(String titleVi, String color) throws Exception {
        return json.writeValueAsString(Map.of("titleVi", titleVi, "primaryColor", color, "showLogo", true, "showScore", false, "signerName", "Lê Thị Hoa", "signerTitle", "Giám đốc"));
    }

    private ResultActions saveTemplate(String suffix, Cookie owner, String titleVi, String color) throws Exception {
        return mvc.perform(put("/api/admin/certificates/template").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(owner).contentType(MediaType.APPLICATION_JSON)
                .content(templateBody(titleVi, color)));
    }

    private ResultActions upload(String suffix, Cookie owner, String slot, byte[] file) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.multipart(org.springframework.http.HttpMethod.PUT, "/api/admin/certificates/template/images/" + slot)
                .file(new org.springframework.mock.web.MockMultipartFile("file", "a.png", "image/png", file)).header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(owner));
    }

    private static byte[] png() throws Exception {
        java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(200, 80, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        var g = image.createGraphics();
        g.setColor(java.awt.Color.BLUE);
        g.fillOval(10, 10, 180, 60);
        g.dispose();
        var out = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private ResultActions revoke(String suffix, Cookie owner, UUID id, String reason) throws Exception {
        return mvc.perform(post("/api/admin/certificates/" + id + "/revoke").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(owner).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("reason", reason))));
    }

    private Cookie unlocked(StudentFixtures.Browser student) {
        String token = TokenCodec.newRawToken();
        jdbc.update("INSERT INTO parent_mode_sessions (student_id, device_uid, token_hash, expires_at) VALUES (?, ?, ?, now() + interval '15 minutes')",
                student.studentId(), UUID.fromString(student.device().getValue()), TokenCodec.hash(token));
        return new Cookie("moov_pm", token);
    }

    private void examConfig(UUID lessonId, String body) throws Exception {
        mvc.perform(put(base("/lessons/" + lessonId + "/exam-config")).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
    }

    private UUID lessonIn(UUID module, String title, String kind) throws Exception {
        staff(post(base("/modules/" + module + "/lessons")), Map.of("title", title, "kind", kind)).andExpect(status().isCreated());
        // Theo tên: bài thêm vào chương đã có đề chứng chỉ không nằm cuối (đề xuống cuối).
        return jdbc.queryForObject("SELECT id FROM lessons WHERE module_id = ? AND title = ?", UUID.class, module, title);
    }

    private UUID activity(UUID lessonId, String type, String contentJson) throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("type", type);
        request.put("title", "Bài tập");
        request.put("content", json.readTree(contentJson));
        request.put("points", type.equals("MCQ") ? 1 : null);
        staff(post(base("/lessons/" + lessonId + "/activities")), request).andExpect(status().isCreated());
        return jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ? ORDER BY position DESC LIMIT 1", UUID.class, lessonId);
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private String base(String path) {
        return "/api/admin/courses" + (path.isEmpty() ? "" : "/" + course + path);
    }

    private Cookie owner(StaffFixtures fixtures, UUID center, String email) throws Exception {
        UUID id = fixtures.createStaff(email, "NONE");
        fixtures.addMember(center, id, "OWNER", "ACTIVE");
        return fixtures.login(email);
    }

    private void enroll(StudentFixtures.Browser student, UUID center) {
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')",
                student.studentId(), center, course);
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
