-- Nhóm 11, K8: đọc to cho khoá Scratch Jr (em 5 đến 8 tuổi, phần lớn chưa biết đọc). Sau khi xuất bản khoá, một job nền dựng audio TTS (ai-service) cho từng khối chữ của bài tập, theo
-- từng ngôn ngữ của khoá. Xuất bản KHÔNG chờ và không hỏng khi dựng audio lỗi: audio điền vào sau, thiếu thì trình duyệt tự đọc bằng speechSynthesis.
--
-- Audio là một dòng media_assets thường (cùng quy tắc: loại nhận từ NỘI DUNG, trần byte, quota của trung tâm chủ khoá) nhưng đánh dấu nguồn riêng, để (1) thư viện media của giáo viên không hiện
-- chúng (file sinh tự động, không xoá tay được), (2) tra được theo nội dung chữ: source_ref = "<ngôn ngữ>:<SHA-256 base64url của chữ thuần>". Ràng buộc ux_media_assets_source (V76) cho sẵn
-- tính chất "một chữ một giọng đọc" cho mỗi trung tâm và ngôn ngữ: dựng lại cùng chữ (xuất bản lại, job thử lại) không tốn thêm một lượt TTS nào, và hai job song song không tạo hai bản.
-- RECORDED là chỗ để về sau giáo viên thu giọng thật thay cho TTS (cùng source_ref, được ưu tiên hơn TTS lúc phát); chưa có giao diện thu âm.
ALTER TABLE media_assets DROP CONSTRAINT ck_media_assets_source;
ALTER TABLE media_assets ADD CONSTRAINT ck_media_assets_source CHECK (source IN ('UPLOAD', 'MOOV', 'PIXABAY', 'TTS', 'RECORDED'));
COMMENT ON COLUMN media_assets.source IS 'UPLOAD tự tải lên, MOOV chép từ kho ảnh chung, PIXABAY tải từ Pixabay, TTS audio đọc to dựng tự động (K8), RECORDED giọng thật của giáo viên thay TTS (chưa có giao diện).';

-- Job dựng audio dùng chung bảng, worker và khoá của job AI ở Studio (kind TTS, course_id là khoá vừa xuất bản, params.versionId là bản xuất bản cần dựng). KHÁC các job còn lại:
-- không giữ chỗ "mỗi trung tâm một job" (ux_ai_studio_jobs_active), vì job TTS tự chạy sau mỗi lần xuất bản và có thể kéo dài nhiều phút; nó không được chặn giáo viên nhờ AI soạn bài, và
-- ngược lại một job soạn bài đang chạy không được làm mất lượt dựng audio của lần xuất bản. Thay vào đó mỗi khoá một job TTS đang chờ hay chạy (xuất bản liên tiếp gộp vào job đó).
ALTER TABLE ai_studio_jobs DROP CONSTRAINT ck_ai_studio_jobs_kind;
ALTER TABLE ai_studio_jobs ADD CONSTRAINT ck_ai_studio_jobs_kind CHECK (kind IN ('GENERATE', 'OUTLINE', 'COURSE', 'TRANSLATE', 'TTS'));
ALTER TABLE ai_studio_jobs ADD CONSTRAINT ck_ai_studio_jobs_tts_course CHECK (kind <> 'TTS' OR course_id IS NOT NULL);
DROP INDEX ux_ai_studio_jobs_active;
CREATE UNIQUE INDEX ux_ai_studio_jobs_active ON ai_studio_jobs (center_id) WHERE status IN ('PENDING', 'RUNNING') AND kind <> 'TTS';
CREATE UNIQUE INDEX ux_ai_studio_jobs_tts_active ON ai_studio_jobs (course_id) WHERE kind = 'TTS' AND status IN ('PENDING', 'RUNNING');
CREATE INDEX ix_ai_studio_jobs_tts_course ON ai_studio_jobs (course_id, created_at DESC) WHERE kind = 'TTS';

INSERT INTO platform_settings (key, value) VALUES
    -- Công tắc tổng của việc dựng audio đọc to (Moov trả tiền TTS). Tắt thì xuất bản vẫn chạy, em chỉ nghe giọng của máy.
    ('read_aloud.enabled', 'true'),
    -- Tự đọc khi mở bài ở khoá Scratch Jr (em còn có nút tắt trên máy mình). Tắt thì chỉ còn nút loa.
    ('read_aloud.autoplay_enabled', 'true'),
    -- Trần độ dài MỘT đoạn chữ gửi TTS (ký tự, sau khi bỏ định dạng); đoạn dài hơn bị bỏ qua và để máy tự đọc. Chữ cho em 5 đến 8 tuổi ngắn; giá trị này là trần chi phí, không phải trần nội dung.
    ('read_aloud.max_chars_per_text', '400'),
    -- Trần cả khoá: số đoạn chữ và tổng ký tự được dựng audio mỗi lần xuất bản (phần vượt bỏ qua, báo trên trạng thái).
    ('read_aloud.max_texts_per_course', '300'),
    ('read_aloud.max_chars_per_course', '30000'),
    -- Trần dung lượng MỘT file audio (byte). Ngoài ra vẫn chịu media.max_audio_bytes và quota của trung tâm.
    ('read_aloud.max_audio_bytes', '2097152'),
    -- Số job dựng audio mỗi trung tâm mỗi ngày (tính cả lần xuất bản tự chạy và nút "Dựng lại"). Hết thì job ghi FAILED/DAILY_LIMIT để giáo viên thấy, và dựng lại được hôm sau.
    ('read_aloud.jobs_per_day', '10'),
    -- Tốc độ đọc gửi TTS, theo phần trăm của tốc độ thường (trẻ nhỏ: chậm hơn một chút).
    ('read_aloud.speed_percent', '90'),
    -- Số lượt tải file audio mỗi phút mỗi IP (đường công khai /api/public/read-aloud; cả lớp chung một IP).
    ('read_aloud.reads_per_minute', '600'),
    -- Trần TỔNG ký tự gửi TTS (tính tiền) của MỘT job, cộng mọi lượt, mọi lần thử lại và mọi phần: chữ lỗi hay job chạy lại không được đốt tiền vô hạn. Hết trần thì job dừng FAILED/CHAR_BUDGET
    -- (audio đã dựng còn nguyên, máy đọc nốt phần còn lại). Mặc định gấp đôi trần cả khoá (30000) để còn chỗ cho một lượt thêm khi có bản xuất bản mới giữa chừng.
    ('read_aloud.max_chars_per_job', '60000'),
    -- Số chữ MỘT lần nhận job được dựng rồi trả job về hàng đợi (xếp sau các job khác đã chờ): job TTS lớn (tới 300 chữ, 30 giây mỗi chữ) không được giữ worker duy nhất hàng chục phút và bỏ đói
    -- việc soạn bài của mọi trung tâm.
    ('read_aloud.texts_per_run', '10');
