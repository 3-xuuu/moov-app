package com.moovpark.moovapp.shared;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Bật {@code @Scheduled} cho cả app (worker email, dọn rate_limits). */
@Configuration
@EnableScheduling
class SchedulingConfig {
}
