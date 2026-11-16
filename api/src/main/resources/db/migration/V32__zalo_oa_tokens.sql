-- Token Zalo OA để gửi OTP qua ZNS (module student, plan mục 4.5). Một dòng duy nhất (id = 1).
-- Refresh token của Zalo dùng MỘT lần và xoay vòng: mỗi lần làm mới nhận cặp token mới, refresh token cũ chết. Vì vậy cặp
-- token sống ở DB, không ở RAM hay biến môi trường (ZALO_OA_REFRESH_TOKEN chỉ khởi tạo chuỗi), và chỉ một instance làm mới
-- mỗi lúc: instance nào đặt được lease (lease_id, lease_until) thì gọi Zalo, ngoài transaction.
-- Token mã hoá AES-GCM (PiiCipher, AAD là tên cột): lộ token là gửi được tin mang tên Moov tới bất kỳ SĐT nào. Hash SHA-256
-- để so mà không giải mã: chỉ làm hết hạn đúng token bị ZNS từ chối, biết instance khác đã xoay token hay chưa.
CREATE TABLE zalo_oa_tokens (
    id                 smallint    NOT NULL,
    access_token_enc   bytea,
    access_token_hash  bytea,
    access_expires_at  timestamptz,
    refresh_token_enc  bytea       NOT NULL,
    refresh_token_hash bytea       NOT NULL,
    -- Hash của ZALO_OA_REFRESH_TOKEN đã khởi tạo chuỗi hiện tại. Lúc khởi động mà biến này đổi thì bắt đầu chuỗi mới:
    -- cách nối lại khi chuỗi gãy là đặt token mới rồi khởi động lại, không sửa DB bằng tay.
    seed_hash          bytea       NOT NULL,
    -- Zalo đã từ chối refresh token hiện tại (chuỗi gãy): báo lỗi ngay, không gọi Zalo lại tới khi có token mới.
    refused_at         timestamptz,
    lease_id           uuid,
    lease_until        timestamptz,
    updated_at         timestamptz DEFAULT now() NOT NULL,
    CONSTRAINT pk_zalo_oa_tokens PRIMARY KEY (id),
    CONSTRAINT ck_zalo_oa_tokens_single CHECK (id = 1)
);

COMMENT ON TABLE zalo_oa_tokens IS 'Cặp token Zalo OA (mã hoá) cho ZNS. Refresh token dùng một lần: chỉ ZaloTokens ghi, dưới lease.';
