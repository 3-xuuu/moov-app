-- V91 (Nhóm 10, G1): Phòng trưng bày. Học sinh gửi MỘT dự án đã lưu (Xưởng App, Sân khấu Khối, Sân khấu Bé) của một bài lên phòng trưng bày CỦA TRUNG TÂM mình; giáo viên duyệt thì các bạn cùng trung tâm mới thấy
-- và chạy thử được. Bạn chỉ thả cảm xúc (emoji trong một danh sách cố định) hoặc báo cáo, không có bình luận. Module `workshop`.
-- Dữ liệu của trẻ em: mục trưng bày là BẢN CHỤP lúc gửi (em sửa dự án tiếp thì mục không đổi cho tới khi em gửi lại), người xem chỉ thấy biệt danh, không có tên thật, id hay liên hệ nào; công tắc nền tảng
-- `showcase.enabled` mặc định TẮT (nút dừng khẩn: tắt thì không còn mục nào được phát cho học sinh).
CREATE TABLE showcase_items (
    id             uuid         DEFAULT gen_random_uuid() NOT NULL,
    center_id      uuid         NOT NULL,
    student_id     uuid         NOT NULL,
    kind           varchar(5)   NOT NULL,
    course_id      uuid         NOT NULL,
    activity_id    uuid         NOT NULL,
    title          varchar(40)  NOT NULL,
    status         varchar(8)   DEFAULT 'PENDING' NOT NULL,
    hidden_reason  varchar(8),
    -- Bản chụp loại APP (cùng hình dạng và giới hạn với app_publications): thiết kế, khối và media của bài mà dự án dùng.
    design         jsonb,
    blocks         jsonb,
    asset_ids      uuid[]       DEFAULT '{}' NOT NULL,
    -- Bản chụp loại STAGE và JR: bản sao file ở bucket RIÊNG TƯ (key mới mỗi lần gửi, không dùng chung với file dự án của em) và `facts` do Sb3Inspector hay JrInspector đọc lúc gửi.
    file_key       varchar(200),
    size_bytes     bigint,
    facts          jsonb,
    -- Số lần em đã gửi bài này (gửi lại thì thay bản chụp và tăng số này).
    source_version integer      DEFAULT 1 NOT NULL,
    approved_by    uuid,
    approved_at    timestamptz,
    -- Hai bộ đếm này do trigger bên dưới giữ khớp với số dòng ở showcase_reactions và showcase_reports (cùng transaction, mọi đường xoá), không phải code ứng dụng tự cộng trừ.
    like_count     integer      DEFAULT 0 NOT NULL,
    report_count   integer      DEFAULT 0 NOT NULL,
    created_at     timestamptz  DEFAULT now() NOT NULL,
    updated_at     timestamptz  DEFAULT now() NOT NULL,
    CONSTRAINT pk_showcase_items PRIMARY KEY (id),
    -- Mỗi (học sinh, trung tâm, bài tập) tối đa MỘT mục: gửi lại là thay bản chụp.
    CONSTRAINT ux_showcase_items_project UNIQUE (student_id, center_id, activity_id),
    CONSTRAINT ux_showcase_items_key UNIQUE (file_key),
    -- Xoá học sinh hay trung tâm thì mục đi theo (file đi theo nhờ trigger bên dưới).
    CONSTRAINT fk_showcase_items_student FOREIGN KEY (student_id) REFERENCES students(id) ON DELETE CASCADE,
    CONSTRAINT fk_showcase_items_center FOREIGN KEY (center_id) REFERENCES centers(id) ON DELETE CASCADE,
    -- Giáo viên đã duyệt rời trung tâm thì mục vẫn đó, chỉ mất tên người duyệt (nhật ký audit_log vẫn giữ).
    CONSTRAINT fk_showcase_items_approver FOREIGN KEY (approved_by) REFERENCES staff_users(id) ON DELETE SET NULL,
    CONSTRAINT ck_showcase_items_kind CHECK (kind IN ('STAGE', 'APP', 'JR')),
    CONSTRAINT ck_showcase_items_status CHECK (status IN ('PENDING', 'APPROVED', 'HIDDEN')),
    CONSTRAINT ck_showcase_items_hidden_reason CHECK (hidden_reason IS NULL OR hidden_reason IN ('REPORTED', 'TEACHER')),
    -- Có lý do ẩn khi và chỉ khi đang HIDDEN: bị bạn báo cáo đủ số (REPORTED) hay giáo viên ẩn (TEACHER).
    CONSTRAINT ck_showcase_items_hidden CHECK ((status = 'HIDDEN') = (hidden_reason IS NOT NULL)),
    CONSTRAINT ck_showcase_items_title CHECK (length(btrim(title)) >= 1),
    -- APP giữ thiết kế và khối trong dòng, STAGE và JR giữ file ở bucket: một mục không bao giờ có cả hai hay thiếu cả hai.
    CONSTRAINT ck_showcase_items_payload CHECK (
        (kind = 'APP' AND design IS NOT NULL AND blocks IS NOT NULL AND file_key IS NULL AND size_bytes IS NULL AND facts IS NULL)
        OR (kind IN ('STAGE', 'JR') AND file_key IS NOT NULL AND size_bytes > 0 AND facts IS NOT NULL AND design IS NULL AND blocks IS NULL AND cardinality(asset_ids) = 0)),
    -- 20 là hằng của schema (cùng số với app_publications và AppPublicationService.MAX_ASSETS): đổi thì thêm migration.
    CONSTRAINT ck_showcase_items_assets CHECK (cardinality(asset_ids) <= 20),
    CONSTRAINT ck_showcase_items_source_version CHECK (source_version >= 1),
    CONSTRAINT ck_showcase_items_like_count CHECK (like_count >= 0),
    CONSTRAINT ck_showcase_items_report_count CHECK (report_count >= 0)
);

-- Phòng trưng bày của một trung tâm: mục đã duyệt mới nhất trước (có thể lọc theo loại), và hàng chờ duyệt của giáo viên (cùng khoá, theo trạng thái).
CREATE INDEX ix_showcase_items_list ON showcase_items (center_id, status, created_at DESC, id);
CREATE INDEX ix_showcase_items_student ON showcase_items (student_id, center_id);

COMMENT ON TABLE showcase_items IS 'Mục trong phòng trưng bày của một trung tâm: bản chụp dự án đã lưu của em (APP, STAGE, JR), giáo viên duyệt mới hiện cho bạn. Chỉ biệt danh ra ngoài.';

-- Cảm xúc của bạn cho một mục: MỖI em tối đa MỘT cảm xúc cho mỗi mục (đổi hay bỏ được). Lưu KHOÁ (LIKE, LOVE, WOW, CLAP, STAR), không lưu emoji: web đổi hình mà không đụng dữ liệu.
CREATE TABLE showcase_reactions (
    item_id    uuid        NOT NULL,
    student_id uuid        NOT NULL,
    emoji      varchar(8)  NOT NULL,
    created_at timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT pk_showcase_reactions PRIMARY KEY (item_id, student_id),
    CONSTRAINT fk_showcase_reactions_item FOREIGN KEY (item_id) REFERENCES showcase_items(id) ON DELETE CASCADE,
    CONSTRAINT fk_showcase_reactions_student FOREIGN KEY (student_id) REFERENCES students(id) ON DELETE CASCADE,
    CONSTRAINT ck_showcase_reactions_emoji CHECK (emoji IN ('LIKE', 'LOVE', 'WOW', 'CLAP', 'STAR'))
);

COMMENT ON TABLE showcase_reactions IS 'Cảm xúc của bạn cho một mục trưng bày: một em một cảm xúc cho mỗi mục (khoá trong danh sách cố định). showcase_items.like_count là số dòng ở đây.';

-- Báo cáo của bạn: MỖI em báo cáo một mục tối đa MỘT lần (lý do: OTHER khác, CONTACT có liên hệ, UNKIND không hay, COPY chép của bạn). Đủ `showcase.report_hide_threshold` em khác nhau thì mục tự ẩn
-- (REPORTED) chờ giáo viên xem. Em báo cáo không bao giờ được lộ cho chủ mục: không có endpoint nào trả danh sách người báo cáo.
CREATE TABLE showcase_reports (
    item_id    uuid        NOT NULL,
    student_id uuid        NOT NULL,
    reason     varchar(8)  NOT NULL,
    created_at timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT pk_showcase_reports PRIMARY KEY (item_id, student_id),
    CONSTRAINT fk_showcase_reports_item FOREIGN KEY (item_id) REFERENCES showcase_items(id) ON DELETE CASCADE,
    CONSTRAINT fk_showcase_reports_student FOREIGN KEY (student_id) REFERENCES students(id) ON DELETE CASCADE,
    CONSTRAINT ck_showcase_reports_reason CHECK (reason IN ('OTHER', 'CONTACT', 'UNKIND', 'COPY'))
);

COMMENT ON TABLE showcase_reports IS 'Báo cáo của bạn cho một mục trưng bày: một em một lần cho mỗi mục. showcase_items.report_count là số dòng ở đây (số em khác nhau).';

-- Bộ đếm cảm xúc và báo cáo: trigger giữ khớp trong CÙNG transaction với dòng thêm hay xoá, nên đường xoá nào (em bỏ cảm xúc, gửi lại bài xoá hết, xoá em khác dây chuyền) cũng không làm số lệch.
-- Đổi emoji (UPDATE) không đổi số. Khi chính mục bị xoá (CASCADE) thì UPDATE không còn dòng nào để sửa, vô hại.
CREATE FUNCTION showcase_reactions_count() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'INSERT' THEN
        UPDATE showcase_items SET like_count = like_count + 1 WHERE id = NEW.item_id;
        RETURN NEW;
    END IF;
    UPDATE showcase_items SET like_count = GREATEST(like_count - 1, 0) WHERE id = OLD.item_id;
    RETURN OLD;
END;
$$;

CREATE TRIGGER trg_showcase_reactions_count AFTER INSERT OR DELETE ON showcase_reactions FOR EACH ROW EXECUTE FUNCTION showcase_reactions_count();

CREATE FUNCTION showcase_reports_count() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'INSERT' THEN
        UPDATE showcase_items SET report_count = report_count + 1 WHERE id = NEW.item_id;
        RETURN NEW;
    END IF;
    UPDATE showcase_items SET report_count = GREATEST(report_count - 1, 0) WHERE id = OLD.item_id;
    RETURN OLD;
END;
$$;

CREATE TRIGGER trg_showcase_reports_count AFTER INSERT OR DELETE ON showcase_reports FOR EACH ROW EXECUTE FUNCTION showcase_reports_count();

-- Mục bị xoá (em, giáo viên, học sinh hay trung tâm bị xoá, dọn dữ liệu theo hạn lưu giữ): bản sao file là dữ liệu do trẻ em tạo, phải đi theo. Cùng cách với stage_projects (V88) và jr_projects (V90): trigger chạy cả với
-- ON DELETE CASCADE và đặt key vào stage_file_trash (bảng dọn dùng chung, chỉ là danh sách key) với hạn `now()`; StageFileJanitor xoá file khi key không còn dòng nào ở stage_projects, jr_projects LẪN showcase_items giữ.
-- Chỉ DELETE: UPDATE đổi file (gửi lại) thì service tự đặt file cũ vào danh sách.
CREATE FUNCTION showcase_items_trash_file() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.file_key IS NOT NULL THEN
        INSERT INTO stage_file_trash (storage_key, delete_after) VALUES (OLD.file_key, now()) ON CONFLICT (storage_key) DO UPDATE SET delete_after = LEAST(stage_file_trash.delete_after, now());
    END IF;
    RETURN OLD;
END;
$$;

CREATE TRIGGER trg_showcase_items_trash_file BEFORE DELETE ON showcase_items FOR EACH ROW EXECUTE FUNCTION showcase_items_trash_file();

-- Công tắc `showcase.enabled` mặc định TẮT (dữ liệu của trẻ em, Moov bật khi chủ dự án đồng ý): tắt thì mọi endpoint phòng trưng bày của học sinh trả 403 SHOWCASE_OFF và mục đã duyệt không còn được phát;
-- giáo viên vẫn xem hàng chờ, ẩn và xoá được. Giới hạn: số mục của một em, số lần gửi mỗi giờ, số lần thả cảm xúc mỗi phút, số lần báo cáo mỗi giờ, số em báo cáo để mục tự ẩn, cỡ trang tối đa.
INSERT INTO platform_settings (key, value) VALUES
    ('showcase.enabled', 'false'),
    ('showcase.max_items_per_student', '10'),
    ('showcase.submits_per_hour', '10'),
    ('showcase.reactions_per_minute', '60'),
    ('showcase.reports_per_hour', '20'),
    ('showcase.report_hide_threshold', '3'),
    ('showcase.page_size_max', '50');
