package com.moovpark.moovapp.platform.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.shared.security.CurrentStaff;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Setting của Moov. Quyền MOOV_ADMIN do SecurityConfig quy định cho cả {@code /api/moov-admin/**}. */
@RestController
@RequestMapping("/api/moov-admin/settings")
class SettingsAdminController {

    private final SettingsAdminService settings;
    private final CurrentStaff currentStaff;

    SettingsAdminController(SettingsAdminService settings, CurrentStaff currentStaff) {
        this.settings = settings;
        this.currentStaff = currentStaff;
    }

    record UpdateSettingRequest(@NotNull JsonNode value) {
    }

    @GetMapping
    List<SettingsAdminService.Setting> list() {
        return settings.list();
    }

    @PutMapping("/{key:.+}")
    SettingsAdminService.Setting update(@PathVariable String key, @Valid @RequestBody UpdateSettingRequest request) {
        return settings.update(key, request.value(), currentStaff.requireId());
    }
}
