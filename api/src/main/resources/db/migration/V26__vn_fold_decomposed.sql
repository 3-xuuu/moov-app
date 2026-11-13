-- V26: vn_fold (V25) chỉ đổi chữ có dấu dựng sẵn (NFC). Tên trung tâm lưu nguyên như người dùng gõ (Unikey "Unicode tổ hợp",
-- dán từ macOS) có thể ở dạng tổ hợp (NFD: chữ gốc + dấu rời U+0300 đến U+036F), nên tìm không dấu không ra. Bỏ luôn các dấu
-- rời trước khi đổi chữ dựng sẵn. Dấu móc của ơ, ư (U+031B) nằm trong khoảng đó nên cũng được bỏ.
CREATE OR REPLACE FUNCTION vn_fold(value text) RETURNS text
    LANGUAGE sql IMMUTABLE PARALLEL SAFE STRICT
    AS $$ SELECT lower(translate(regexp_replace(value, '[' || chr(768) || '-' || chr(879) || ']', '', 'g'),
        'àáạảãâầấậẩẫăằắặẳẵèéẹẻẽêềếệểễìíịỉĩòóọỏõôồốộổỗơờớợởỡùúụủũưừứựửữỳýỵỷỹđÀÁẠẢÃÂẦẤẬẨẪĂẰẮẶẲẴÈÉẸẺẼÊỀẾỆỂỄÌÍỊỈĨÒÓỌỎÕÔỒỐỘỔỖƠỜỚỢỞỠÙÚỤỦŨƯỪỨỰỬỮỲÝỴỶỸĐ',
        'aaaaaaaaaaaaaaaaaeeeeeeeeeeeiiiiiooooooooooooooooouuuuuuuuuuuyyyyydaaaaaaaaaaaaaaaaaeeeeeeeeeeeiiiiiooooooooooooooooouuuuuuuuuuuyyyyyd')) $$;
