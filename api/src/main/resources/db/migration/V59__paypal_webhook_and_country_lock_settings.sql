-- Hai con số của B21 từng nằm trong code (AGENTS.md, quy tắc 8): đưa vào platform_settings để Moov admin đổi được không cần deploy.
INSERT INTO platform_settings (key, value) VALUES ('payment.paypal_webhooks_per_minute', '120');
INSERT INTO platform_settings (key, value) VALUES ('topup.country_lock_grace_minutes', '60');
