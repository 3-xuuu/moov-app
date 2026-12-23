package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import jakarta.servlet.http.Cookie;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Nước hiện và bán của khoá (V160): mặc định theo trung tâm, đổi được, và trung tâm khác không đụng được. */
@SpringBootTest
@AutoConfigureMockMvc
class CourseCountriesIT {

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    Cookie teacherA;
    Cookie ownerB;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        jdbc.update("UPDATE centers SET billing_country = 'SG' WHERE id = ?", centerB);
        teacherA = member(fixtures, centerA, "teacher-a@example.com", "TEACHER");
        ownerB = member(fixtures, centerB, "owner-b@example.com", "OWNER");
    }

    @Test
    void aNewCourseSellsInItsCentersCountryUnlessTheTeacherSaysOtherwise() throws Exception {
        assertThat(saved(create(teacherA, "a", Map.of("title", "Mặc định")))).containsExactly("VN");
        assertThat(saved(create(ownerB, "b", Map.of("title", "Singapore")))).containsExactly("SG");
        assertThat(saved(create(teacherA, "a", Map.of("title", "Toàn cầu", "countries", Map.of("all", true))))).isNull();
        assertThat(saved(create(teacherA, "a", Map.of("title", "Hai nước", "countries", Map.of("all", false, "countries", List.of("vn", "TH", "VN"))))))
                .containsExactly("TH", "VN");
    }

    /** Ba phân hệ mới có môn riêng; môn lạ vẫn bị từ chối. */
    @Test
    void theThreeNewSubjectsAreAccepted() throws Exception {
        for (String subject : List.of("BUSINESS", "SKILLS", "SPORTS")) {
            UUID course = create(teacherA, "a", Map.of("title", subject, "subject", subject));
            assertThat(jdbc.queryForObject("SELECT subject FROM courses WHERE id = ?", String.class, course)).isEqualTo(subject);
        }
        call(post("/api/admin/courses"), teacherA, "a", Map.of("title", "X", "subject", "COOKING")).andExpect(status().isBadRequest());
    }

    @Test
    void theTeacherChangesTheCountriesAndItIsAudited() throws Exception {
        UUID course = create(teacherA, "a", Map.of("title", "English"));
        String path = "/api/admin/courses/" + course + "/countries";
        call(get(path), teacherA, "a", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.all").value(false)).andExpect(jsonPath("$.countries[0]").value("VN")).andExpect(jsonPath("$.centerCountry").value("VN"));

        call(put(path), teacherA, "a", Map.of("all", true)).andExpect(status().isOk())
                .andExpect(jsonPath("$.all").value(true)).andExpect(jsonPath("$.countries").isEmpty());
        assertThat(saved(course)).isNull();
        call(put(path), teacherA, "a", Map.of("all", false, "countries", List.of("JP", "VN"))).andExpect(status().isOk());
        assertThat(saved(course)).containsExactly("JP", "VN");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'content.course_countries' AND center_id = ?", Integer.class, centerA)).isEqualTo(2);

        for (Object invalid : List.of(Map.of("all", false), Map.of("all", false, "countries", List.of()), Map.of("all", false, "countries", List.of("ZZ")))) {
            call(put(path), teacherA, "a", invalid).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_COUNTRIES"));
        }
        call(put(path), teacherA, "a", Map.of("countries", List.of("VN"))).andExpect(status().isBadRequest());
        assertThat(saved(course)).containsExactly("JP", "VN");
    }

    @Test
    void anotherCenterCanNeitherReadNorChangeThem() throws Exception {
        UUID course = create(teacherA, "a", Map.of("title", "English"));
        String path = "/api/admin/courses/" + course + "/countries";
        call(get(path), ownerB, "b", null).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("COURSE_NOT_FOUND"));
        call(put(path), ownerB, "b", Map.of("all", true)).andExpect(status().isNotFound());
        // Nhân sự trung tâm B trên host trung tâm A: không phải thành viên.
        call(put(path), ownerB, "a", Map.of("all", true)).andExpect(status().isForbidden());
        assertThat(saved(course)).containsExactly("VN");
    }

    private Cookie member(StaffFixtures fixtures, UUID centerId, String email, String role) throws Exception {
        UUID id = fixtures.createStaff(email, "NONE");
        fixtures.addMember(centerId, id, role, "ACTIVE");
        return fixtures.login(email);
    }

    private UUID create(Cookie by, String center, Map<String, Object> body) throws Exception {
        ResultActions result = call(post("/api/admin/courses"), by, center, body).andExpect(status().isCreated());
        JsonNode course = json.readTree(result.andReturn().getResponse().getContentAsString());
        return UUID.fromString(course.get("id").asText());
    }

    private List<String> saved(UUID course) {
        return jdbc.query("SELECT sale_countries FROM courses WHERE id = ?", (rs, i) -> rs.getArray(1) == null ? null : List.of((String[]) rs.getArray(1).getArray()), course)
                .get(0);
    }

    private ResultActions call(MockHttpServletRequestBuilder request, Cookie by, String center, Object body) throws Exception {
        MockHttpServletRequestBuilder withHeaders = request.header("X-Forwarded-Host", "center-" + center + ".app.moovpark.com").header("Origin", StaffFixtures.ORIGIN).cookie(by);
        return mvc.perform(body == null ? withHeaders : withHeaders.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }
}
