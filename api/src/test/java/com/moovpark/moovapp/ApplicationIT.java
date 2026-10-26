package com.moovpark.moovapp;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ApplicationIT {

    @Autowired
    TestRestTemplate rest;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void healthIsUpUnderApiPrefix() {
        ResponseEntity<String> res = rest.getForEntity("/api/health", String.class);

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(res.getBody()).contains("\"status\":\"UP\"");
    }

    @Test
    void v1SeedsDefaultSettings() {
        assertThat(setting("device.max_active")).isEqualTo("2");
        assertThat(setting("device.self_remove_per_year")).isEqualTo("3");
        assertThat(setting("storage.quota_bytes")).isEqualTo("2147483648");
        assertThat(setting("min_topup")).contains("\"credits\": 0").contains("\"grace_days\": 30");
    }

    @Test
    void slugMustBeAValidSubdomainLabel() {
        insertCenter("anh-ngu-bee");

        assertThatThrownBy(() -> insertCenter("AnhNgu")).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertCenter("a.b")).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertCenter("-bee")).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertCenter("anh-ngu-bee")).isInstanceOf(DataIntegrityViolationException.class);
    }

    private String setting(String key) {
        return jdbc.queryForObject("SELECT value::text FROM platform_settings WHERE key = ?", String.class, key);
    }

    private void insertCenter(String slug) {
        jdbc.update("INSERT INTO centers (slug, name) VALUES (?, ?)", slug, "Test " + slug);
    }
}
