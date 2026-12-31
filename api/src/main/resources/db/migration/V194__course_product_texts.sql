-- Tên và mô tả gói bán theo từng ngôn ngữ, do trung tâm tự nhập (không dịch máy). Phụ huynh xem tiếng của mình, rồi tiếng Anh, rồi chữ gốc ở course_products.
-- Đơn hàng, hoá đơn, doanh thu, sổ vẫn chụp và hiện tên gốc.
CREATE TABLE course_product_texts (
    product_id  uuid         NOT NULL,
    lang        varchar(2)   NOT NULL,
    name        varchar(120),
    description varchar(500),
    CONSTRAINT pk_course_product_texts PRIMARY KEY (product_id, lang),
    CONSTRAINT fk_course_product_texts_product FOREIGN KEY (product_id) REFERENCES course_products(id) ON DELETE CASCADE,
    CONSTRAINT ck_course_product_texts_lang CHECK (lang IN ('vi', 'en', 'zh', 'fr', 'es', 'id')),
    CONSTRAINT ck_course_product_texts_name CHECK (length(btrim(name)) > 0),
    CONSTRAINT ck_course_product_texts_description CHECK (length(btrim(description)) > 0),
    CONSTRAINT ck_course_product_texts_filled CHECK (name IS NOT NULL OR description IS NOT NULL)
);
COMMENT ON TABLE course_product_texts IS 'Tên và mô tả gói bán ở từng ngôn ngữ; ô nào trống thì phát bản tiếng Anh hay chữ gốc của gói. Không giữ dòng trống hết.';

-- Ngôn ngữ của tên và mô tả gốc, để người xem đúng ngôn ngữ đó đọc chữ gốc chứ không bị đẩy sang bản tiếng Anh. Chốt lúc đặt tên gói (tạo hay đổi tên): đọc centers.locale lúc xem thì trung
-- tâm đổi ngôn ngữ app là tên gói cũ bị hiểu sai tiếng. Có DEFAULT để api bản cũ còn tạo được gói trong lúc deploy.
ALTER TABLE course_products ADD COLUMN name_lang varchar(5) NOT NULL DEFAULT 'vi';
UPDATE course_products p SET name_lang = c.locale FROM centers c WHERE c.id = p.center_id;
COMMENT ON COLUMN course_products.name_lang IS 'Ngôn ngữ của name và description: ngôn ngữ trung tâm lúc đặt tên gói (tạo hay đổi tên), không đổi khi chỉ centers.locale đổi.';
