package com.moovpark.moovapp;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

/**
 * Ranh giới module (AGENTS.md, mục API). Mỗi package con của {@code com.moovpark.moovapp} là một module.
 * Module khác chỉ được dùng package gốc của nó, không dùng {@code <module>.internal}, không phụ thuộc vòng.
 */
class ModularityTests {

    @Test
    void modulesRespectBoundaries() {
        ApplicationModules.of(MoovAppApplication.class).verify();
    }
}
