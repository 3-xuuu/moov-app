package com.moovpark.moovapp.shared;

import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Endpoint giả chỉ có ở test, để {@link SharedWebIT} chạy các nhánh lỗi qua stack thật.
 * Phải là class riêng: Spring Boot không quét class lồng trong class test.
 */
@RestController
@RequestMapping("/api/test")
class ProbeController {

    private final CurrentTenant tenant;

    ProbeController(CurrentTenant tenant) {
        this.tenant = tenant;
    }

    @GetMapping("/tenant")
    String tenant() {
        return tenant.requireCenterSlug();
    }

    @GetMapping("/conflict")
    void conflict() {
        throw new ApiException(HttpStatus.CONFLICT, "OTHER_DEVICE_ACTIVE", "Máy khác đang học.");
    }

    @GetMapping("/boom")
    void boomGet() {
        throw new IllegalStateException("secret-detail");
    }

    @PostMapping("/boom")
    void boomPost() {
        throw new IllegalStateException("secret-detail");
    }

    @PostMapping("/validate")
    void validate(@Valid @RequestBody Body body) {
    }

    record Body(@NotBlank String name) {
    }
}
