-- V121: Parent Pulse AI pilot (D23 phương án B): mặc định TẮT; chỉ bật cho trung tâm test trong danh sách UUID.
INSERT INTO platform_settings (key, value) VALUES
    ('parent.pulse_ai_enabled', 'false'),
    ('parent.pulse_ai_center_ids', '""');
