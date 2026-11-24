-- V54: siết hạn mức sinh bài AI ở Studio (B19). Moov trả tiền AI (Alibaba Qwen) nên mặc định chặt, nới sau khi đo chi phí thật (usage_daily của ai-service).
-- Thêm file mới thay vì sửa V53 vì V53 đã nằm trên main. Mỗi trung tâm tối đa 5 job/ngày, mỗi job tối đa 5 bài = 25 bài/ngày/trung tâm. Chỉnh được ở Moov admin, không cần deploy.
UPDATE platform_settings SET value = '5' WHERE key = 'ai.studio_jobs_per_day';
UPDATE platform_settings SET value = '5' WHERE key = 'ai.studio_max_items';
