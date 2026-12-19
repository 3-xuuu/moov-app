-- V138: Parent Pulse AI bật cho mọi trung tâm (chủ dự án chốt 19/12). Bỏ danh sách UUID trung tâm test của V121; còn cần `ai.enabled` bật và cổng AI sẵn sàng.
UPDATE platform_settings SET value = 'true', updated_at = now() WHERE key = 'parent.pulse_ai_enabled';
DELETE FROM platform_settings WHERE key = 'parent.pulse_ai_center_ids';
