-- V55: quốc gia thanh toán quyết định cổng nạp credit của trung tâm (B21).
-- locale chỉ là ngôn ngữ giao diện nên không dùng để suy ra thị trường thanh toán.
ALTER TABLE centers ADD COLUMN billing_country varchar(2) DEFAULT 'VN' NOT NULL;
ALTER TABLE centers ADD CONSTRAINT ck_centers_billing_country CHECK (billing_country ~ '^[A-Z]{2}$');
