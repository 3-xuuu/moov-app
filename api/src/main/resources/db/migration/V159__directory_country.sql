-- V159: danh bạ công khai lọc theo QUỐC GIA của trung tâm (centers.billing_country, V55) thay cho "khu vực" tự gõ.
-- Lý do: chữ tự gõ làm một thành phố thành nhiều dòng lọc ("HCMC", "TP. HCM"); quốc gia chọn từ danh sách lúc đăng ký nên không lệch.
-- Bật danh bạ chỉ còn đòi giới thiệu. Cột directory_region không còn ai đọc nhưng GIỮ LẠI để lùi bản được: bản cũ đọc nó
-- và không chịu được null, nên DirectoryService.update ghi mã nước khi cột còn trống. Xoá ở một lần phát hành sau.
ALTER TABLE centers DROP CONSTRAINT ck_centers_directory_complete;
ALTER TABLE centers
    ADD CONSTRAINT ck_centers_directory_complete CHECK (NOT directory_listed OR directory_description IS NOT NULL);
