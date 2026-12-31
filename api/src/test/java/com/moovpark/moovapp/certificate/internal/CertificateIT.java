package com.moovpark.moovapp.certificate.internal;

import com.moovpark.moovapp.testsupport.CourseTranslations;
import com.moovpark.moovapp.testsupport.StaffNoticeRows;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.shared.crypto.TokenCodec;
import com.moovpark.moovapp.testsupport.QueryCounter;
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
    @Autowired ReviewDigestJob digest;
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
    void theCertificateNeedsAPassedExamAndAnApprovedCapstoneThenTheOwnerIssuesWhatTheParentAsked() throws Exception {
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

        JsonNode cert = issue("Nguyễn Minh An", true);
        assertThat(cert.get("grade").asText()).isEqualTo("EXCELLENT");
        assertThat(cert.get("score").asInt()).isEqualTo(100);
        assertThat(cert.get("nameEditable").asBoolean()).isTrue();
        assertThat(cert.get("publicCode").asText()).matches("MP-[A-Z0-9]{4}-[A-Z0-9]{4}-[A-Z0-9]{4}");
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
        // Yêu cầu, cấp, sửa tên, bật tắt dự án, thu hồi.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action LIKE 'certificate.%'", Long.class)).isEqualTo(5L);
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
        UUID id = UUID.fromString(issue("Nguyễn Minh An", false).get("id").asText());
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
        UUID id = UUID.fromString(issue("Nguyễn Minh An", false).get("id").asText());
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
        UUID id = UUID.fromString(issue("Nguyễn Minh An", false).get("id").asText());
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
        assertThat(issue("Nguyễn Minh An", true).get("courseTitle").asText()).isEqualTo("Toán");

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

    private UUID submission;

    private void approveCapstone() throws Exception {
        saveAndSubmitCapstone();
        gradeCapstone();
    }

    private void saveAndSubmitCapstone() throws Exception {
        mvc.perform(put("/api/student/courses/" + course + "/activities/" + app + "/project").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0,\"design\":" + DESIGN + ",\"blocks\":[]}")).andExpect(status().isOk());
        submission = UUID.fromString(body(mvc.perform(post("/api/student/courses/" + course + "/capstone").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"description\":\"Ứng dụng nhỏ có một nút bấm của em.\"}")).andExpect(status().isOk())).get("id").asText());
    }

    private void gradeCapstone() throws Exception {
        mvc.perform(put("/api/admin/reports/capstones/" + submission).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"scores\":{\"idea\":5,\"technique\":4,\"creativity\":5,\"presentation\":5},\"comment\":\"Tốt\",\"approve\":true}")).andExpect(status().isOk());
    }

    private ResultActions parentList() throws Exception {
        return mvc.perform(get("/api/student/parent/certificates").header("X-Forwarded-Host", host("a")).cookie(anna.cookies()).cookie(unlocked(anna))).andExpect(status().isOk());
    }

    private ResultActions claim(String name, boolean showProject) throws Exception {
        return mvc.perform(post("/api/student/parent/certificates/" + course).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies()).cookie(unlocked(anna))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("holderName", name, "showProject", showProject, "nameConfirmed", true))));
    }

    /** Trọn đường cấp: phụ huynh gửi yêu cầu, chủ trung tâm duyệt; trả chứng chỉ như phụ huynh thấy. */
    private JsonNode issue(String name, boolean showProject) throws Exception {
        UUID request = UUID.fromString(body(claim(name, showProject).andExpect(status().isCreated())).get("id").asText());
        approve("a", ownerA, request, name).andExpect(status().isOk());
        return body(parentList()).get(0).get("certificate");
    }

    private ResultActions approve(String suffix, Cookie owner, UUID request, String name) throws Exception {
        return mvc.perform(post("/api/admin/certificates/requests/" + request + "/approve").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(owner)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("holderName", name))));
    }

    private ResultActions sendBack(String suffix, Cookie owner, UUID request, String reason) throws Exception {
        return mvc.perform(post("/api/admin/certificates/requests/" + request + "/return").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(owner)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("reason", reason))));
    }

    private ResultActions requests(String suffix, Cookie owner) throws Exception {
        return mvc.perform(get("/api/admin/certificates/requests").header("X-Forwarded-Host", host(suffix)).cookie(owner));
    }

    @Test
    void theOwnerSeesEverythingNeededToDecideAndMayReturnTheRequest() throws Exception {
        approveCapstone();
        takeExam(true);
        UUID request = UUID.fromString(body(claim("Minh An", false).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING"))).get("id").asText());
        // Chưa cấp gì cả: không có chứng chỉ, phụ huynh thấy đang chờ.
        parentList().andExpect(jsonPath("$[0].certificate").doesNotExist()).andExpect(jsonPath("$[0].request.status").value("PENDING"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM certificates", Long.class)).isZero();
        requests("a", ownerA).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].holderName").value("Minh An"))
                .andExpect(jsonPath("$.items[0].courseTitle").value("Xưởng App")).andExpect(jsonPath("$.items[0].eligible").value(true)).andExpect(jsonPath("$.items[0].examScore").value(100))
                .andExpect(jsonPath("$.items[0].capstoneStatus").value("APPROVED")).andExpect(jsonPath("$.items[0].capstoneId").exists()).andExpect(jsonPath("$.items[0].grade").value("EXCELLENT"));

        // Trung tâm khác không thấy, không duyệt, không trả lại được. Giáo viên không phải chủ cũng không.
        requests("b", ownerB).andExpect(jsonPath("$.total").value(0));
        approve("b", ownerB, request, "Minh An").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CERTIFICATE_REQUEST_NOT_FOUND"));
        sendBack("b", ownerB, request, "Thử").andExpect(status().isNotFound());
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        UUID teacherId = fixtures.createStaff("teacher-a@example.com", "NONE");
        fixtures.addMember(centerA, teacherId, "TEACHER", "ACTIVE");
        Cookie teacher = fixtures.login("teacher-a@example.com");
        requests("a", teacher).andExpect(status().isForbidden());
        approve("a", teacher, request, "Minh An").andExpect(status().isForbidden());

        // Trả lại phải có lý do; phụ huynh đọc được, sửa tên rồi gửi lại.
        sendBack("a", ownerA, request, " ").andExpect(status().isBadRequest());
        sendBack("a", ownerA, request, "Tên còn thiếu họ.").andExpect(status().isNoContent());
        parentList().andExpect(jsonPath("$[0].request.status").value("RETURNED")).andExpect(jsonPath("$[0].request.reason").value("Tên còn thiếu họ."));
        requests("a", ownerA).andExpect(jsonPath("$.total").value(0));
        approve("a", ownerA, request, "Minh An").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CERTIFICATE_REQUEST_DECIDED"));
        claim("Nguyễn Minh An", false).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING")).andExpect(jsonPath("$.reason").doesNotExist());

        // Phụ huynh đổi tên sau khi người duyệt mở trang: duyệt theo tên cũ bị từ chối.
        claim("Nguyễn Minh Anh", false).andExpect(status().isCreated());
        approve("a", ownerA, request, "Nguyễn Minh An").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CERTIFICATE_REQUEST_CHANGED"));

        // Dự án bị chấm lại thành trả về sau khi gửi: không cấp.
        jdbc.update("UPDATE capstone_submissions SET status = 'REVISION' WHERE student_id = ?", anna.studentId());
        requests("a", ownerA).andExpect(jsonPath("$.items[0].eligible").value(false)).andExpect(jsonPath("$.items[0].capstoneStatus").value("REVISION"));
        approve("a", ownerA, request, "Nguyễn Minh Anh").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CERTIFICATE_NOT_ELIGIBLE"));
        jdbc.update("UPDATE capstone_submissions SET status = 'APPROVED' WHERE student_id = ?", anna.studentId());
        approve("a", ownerA, request, "Nguyễn Minh Anh").andExpect(status().isOk()).andExpect(jsonPath("$.holderName").value("Nguyễn Minh Anh"));
        approve("a", ownerA, request, "Nguyễn Minh Anh").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CERTIFICATE_REQUEST_DECIDED"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM certificates", Long.class)).isEqualTo(1L);
    }

    @Test
    void bothSidesAreToldAsTheProjectAndCertificateMoveAlong() throws Exception {
        // Chủ trung tâm và một giáo viên nhận thư gộp; học sinh có email tài khoản, phụ huynh chưa đặt email riêng.
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        fixtures.addMember(centerA, fixtures.createStaff("teacher-a@example.com", "NONE"), "TEACHER", "ACTIVE");
        jdbc.update("DELETE FROM email_outbox");

        takeExam(true);
        saveAndSubmitCapstone();
        assertThat(kinds()).containsExactly("CAPSTONE_SUBMITTED");
        // Một thư cho chủ, một cho giáo viên; chạy lại không gửi nữa.
        assertThat(digest.runOnce()).isEqualTo(2);
        assertThat(digest.runOnce()).isZero();
        assertThat(mails("center-review-waiting")).isEqualTo(2);
        assertThat(StaffNoticeRows.of(jdbc, "CAPSTONE_WAITING")).hasSize(2).allSatisfy(row -> assertThat(row).containsEntry("count", 1).containsEntry("owner_only", false));
        assertThat(StaffNoticeRows.recipients(jdbc, "CAPSTONE_WAITING")).containsExactly("owner-a@example.com", "teacher-a@example.com");
        assertThat(StaffNoticeRows.of(jdbc, "CERTIFICATE_WAITING")).isEmpty();

        gradeCapstone();
        // Duyệt dự án xong là đủ điều kiện (thi đã đạt): báo cả hai việc, mỗi việc một thư cho gia đình.
        assertThat(kinds()).containsExactly("CAPSTONE_SUBMITTED", "CAPSTONE_APPROVED", "CERTIFICATE_ELIGIBLE");
        assertThat(mails("family-progress")).isEqualTo(2);

        jdbc.update("DELETE FROM email_outbox");
        UUID request = UUID.fromString(body(claim("Nguyễn Minh An", false).andExpect(status().isCreated())).get("id").asText());
        // Yêu cầu cấp chỉ báo chủ trung tâm.
        assertThat(digest.runOnce()).isEqualTo(1);
        assertThat(StaffNoticeRows.of(jdbc, "CERTIFICATE_WAITING")).singleElement()
                .satisfies(row -> assertThat(row).containsEntry("email", "owner-a@example.com").containsEntry("count", 1).containsEntry("owner_only", true));
        sendBack("a", ownerA, request, "Ghi đủ họ tên.").andExpect(status().isNoContent());
        claim("Nguyễn Minh An", false).andExpect(status().isCreated());
        approve("a", ownerA, request, "Nguyễn Minh An").andExpect(status().isOk());
        UUID certificate = jdbc.queryForObject("SELECT id FROM certificates", UUID.class);
        revoke("a", ownerA, certificate, "Cấp nhầm").andExpect(status().isOk());
        assertThat(kinds()).containsExactly("CAPSTONE_SUBMITTED", "CAPSTONE_APPROVED", "CERTIFICATE_ELIGIBLE", "CERTIFICATE_RETURNED", "CERTIFICATE_ISSUED", "CERTIFICATE_REVOKED");
        assertThat(mails("family-progress")).isEqualTo(3);
        // Thư không mang tên bé hay lý do.
        assertThat(jdbc.queryForList("SELECT payload::text FROM email_outbox WHERE template = 'family-progress'", String.class)).noneMatch(p -> p.contains("Minh An") || p.contains("Ghi đủ"));
    }

    @Test
    void familyNoticesUseEachReadersLanguageButTheCertificateKeepsTheOriginalName() throws Exception {
        CourseTranslations.publish(jdbc, course, Map.of("fr", "Atelier d'applis", "en", "App workshop"));
        // Con dùng app tiếng Pháp, phụ huynh đặt email riêng tiếng Anh: chuông và thư khác ngôn ngữ.
        jdbc.update("UPDATE students SET locale = 'fr' WHERE id = ?", anna.studentId());
        mvc.perform(put("/api/student/parent/contact").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies()).cookie(unlocked(anna))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("email", "parent@example.com", "locale", "en")))).andExpect(status().isOk());
        jdbc.update("DELETE FROM email_outbox");

        takeExam(true);
        saveAndSubmitCapstone();
        gradeCapstone();
        UUID request = UUID.fromString(body(claim("Nguyễn Minh An", false).andExpect(status().isCreated())).get("id").asText());
        approve("a", ownerA, request, "Nguyễn Minh An").andExpect(status().isOk());

        assertThat(jdbc.queryForList("SELECT DISTINCT params ->> 'courseTitle' FROM student_notifications WHERE student_id = ? AND kind LIKE 'CAPSTONE_%'", String.class, anna.studentId())).containsExactly("Atelier d'applis");
        assertThat(jdbc.queryForList("SELECT DISTINCT params ->> 'courseTitle' FROM student_notifications WHERE student_id = ? AND kind LIKE 'CERTIFICATE_%'", String.class, anna.studentId())).containsExactly("Xưởng App");
        assertThat(jdbc.queryForList("SELECT concat_ws('|', payload ->> 'kind', locale, payload ->> 'courseTitle') FROM email_outbox WHERE template = 'family-progress'", String.class))
                .containsExactlyInAnyOrder("CAPSTONE_APPROVED|en|App workshop", "CERTIFICATE_ELIGIBLE|en|Xưởng App", "CERTIFICATE_ISSUED|en|Xưởng App");
        // Chứng chỉ giữ tên gốc (chủ dự án chốt).
        String code = jdbc.queryForObject("SELECT public_code FROM certificates", String.class);
        mvc.perform(get("/api/public/certificates/" + code)).andExpect(jsonPath("$.courseTitle").value("Xưởng App"));
    }

    @Test
    void writingAnswersWaitingForATeacherRingTheTeamOnce() throws Exception {
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        fixtures.addMember(centerA, fixtures.createStaff("teacher-a@example.com", "NONE"), "TEACHER", "ACTIVE");
        UUID module = jdbc.queryForObject("SELECT module_id FROM lessons WHERE id = ?", UUID.class, certLesson);
        UUID lesson = lessonIn(module, "Viết thư", "EXAM");
        UUID writing = activity(lesson, "WRITING", "{\"prompt\":[" + TEXT + "]}");
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
        JsonNode state = body(mvc.perform(post("/api/student/courses/" + course + "/lessons/" + lesson + "/exam/start").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN)
                .cookie(anna.cookies())).andExpect(status().isOk()));
        UUID attempt = UUID.fromString(state.get("attemptId").asText());
        mvc.perform(put("/api/student/exams/" + attempt + "/answers/" + writing).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"answer\":{\"text\":\"Dear Sir.\"}}")).andExpect(status().isNoContent());
        digest.runOnce();
        assertThat(StaffNoticeRows.of(jdbc, "WRITING_WAITING")).as("đang làm bài thì chưa báo").isEmpty();

        mvc.perform(post("/api/student/exams/" + attempt + "/submit").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())).andExpect(status().isOk());
        jdbc.update("DELETE FROM email_outbox");
        assertThat(digest.runOnce()).as("bài viết không gửi email").isZero();
        digest.runOnce();
        assertThat(StaffNoticeRows.of(jdbc, "WRITING_WAITING")).hasSize(2).allSatisfy(row -> assertThat(row).containsEntry("count", 1).containsEntry("owner_only", false));
        assertThat(StaffNoticeRows.recipients(jdbc, "WRITING_WAITING")).containsExactly("owner-a@example.com", "teacher-a@example.com");
        assertThat(mails("center-review-waiting")).isZero();
    }

    @Test
    void theWaitingListCostsTheSameNumberOfQueriesForAnyNumberOfRequests() throws Exception {
        request(anna);
        requests("a", ownerA).andExpect(status().isOk()); // nạp bộ nhớ đệm trước để hai lần đếm giống điều kiện
        int one = QueryCounter.count(() -> requests("a", ownerA).andExpect(status().isOk()));
        for (int n = 2; n <= 4; n++) {
            StudentFixtures.Browser other = students.login("student" + n + "@example.com", null);
            enroll(other, centerA);
            request(other);
        }
        assertThat(QueryCounter.count(() -> requests("a", ownerA).andExpect(jsonPath("$.total").value(4)).andExpect(jsonPath("$.items.length()").value(4)))).isEqualTo(one);
    }

    @Test
    void anApprovedRequestIsNeverPulledBackIntoTheQueue() throws Exception {
        approveCapstone();
        takeExam(true);
        // Lượt duyệt commit xen giữa lúc kiểm "chưa có chứng chỉ" và lúc ghi yêu cầu: dựng lại bằng một dòng đã duyệt mà chưa thấy chứng chỉ.
        request(anna);
        jdbc.update("UPDATE certificate_requests SET status = 'APPROVED', decided_at = now()");
        claim("Nguyễn Minh An", false).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CERTIFICATE_EXISTS"));
        assertThat(jdbc.queryForObject("SELECT status FROM certificate_requests", String.class)).isEqualTo("APPROVED");
    }

    private void request(StudentFixtures.Browser student) {
        jdbc.update("INSERT INTO certificate_requests (student_id, center_id, course_id, holder_name, show_project) VALUES (?, ?, ?, 'Bé Thử', false)", student.studentId(), centerA, course);
    }

    private List<String> kinds() {
        return jdbc.queryForList("SELECT kind FROM student_notifications WHERE student_id = ? ORDER BY id", String.class, anna.studentId());
    }

    private long mails(String template) {
        return jdbc.queryForObject("SELECT count(*) FROM email_outbox WHERE template = ?", Long.class, template);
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
