/**
 * Nền dùng chung cho mọi module: xác định trung tâm, xử lý lỗi, kiểm tra Origin.
 * Không có bảng DB. OPEN để module khác dùng được cả package con (AGENTS.md, mục API).
 */
@ApplicationModule(type = ApplicationModule.Type.OPEN)
package com.moovpark.moovapp.shared;

import org.springframework.modulith.ApplicationModule;
