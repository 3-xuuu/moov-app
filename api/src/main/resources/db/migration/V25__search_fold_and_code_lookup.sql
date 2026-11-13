-- V25: tìm danh bạ không cần gõ dấu, và tra Pass Code toàn hệ thống ở trang chủ app.moovpark.com.

-- Bỏ dấu tiếng Việt rồi hạ chữ thường: "Hà Nội", "HA NOI", "ha noi" cùng ra "ha noi". Dùng translate thay cho extension
-- unaccent (không phải bản Postgres nào cũng cài sẵn, kể cả embedded-postgres của test). Đổi cả chữ hoa có dấu trước khi
-- lower(), để không phụ thuộc LC_CTYPE của database. Đầu vào đã đưa về NFC ở DirectoryService, nên chỉ cần dạng dựng sẵn.
CREATE FUNCTION vn_fold(value text) RETURNS text
    LANGUAGE sql IMMUTABLE PARALLEL SAFE STRICT
    AS $$ SELECT lower(translate(value,
        'àáạảãâầấậẩẫăằắặẳẵèéẹẻẽêềếệểễìíịỉĩòóọỏõôồốộổỗơờớợởỡùúụủũưừứựửữỳýỵỷỹđÀÁẠẢÃÂẦẤẬẨẪĂẰẮẶẲẴÈÉẸẺẼÊỀẾỆỂỄÌÍỊỈĨÒÓỌỎÕÔỒỐỘỔỖƠỜỚỢỞỠÙÚỤỦŨƯỪỨỰỬỮỲÝỴỶỸĐ',
        'aaaaaaaaaaaaaaaaaeeeeeeeeeeeiiiiiooooooooooooooooouuuuuuuuuuuyyyyydaaaaaaaaaaaaaaaaaeeeeeeeeeeeiiiiiooooooooooooooooouuuuuuuuuuuyyyyyd')) $$;
COMMENT ON FUNCTION vn_fold(text) IS 'Bỏ dấu tiếng Việt và hạ chữ thường, cho tìm kiếm danh bạ (DirectoryService).';

INSERT INTO platform_settings (key, value) VALUES
    -- Số lượt tra Pass Code (POST /api/public/codes/lookup) mỗi phút cho một IP. Mã 16 ký tự trên 32 chữ cái (2^80 khả
    -- năng) nên không đoán được; giới hạn chỉ để chặn gọi dồn.
    ('code.lookups_per_minute', '10');
