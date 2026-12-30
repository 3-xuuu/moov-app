-- Video tải lên thư viện media (chủ dự án yêu cầu 29/12). Trước đó video chỉ là link YouTube, Vimeo.
ALTER TABLE media_assets DROP CONSTRAINT ck_media_assets_kind;
ALTER TABLE media_assets ADD CONSTRAINT ck_media_assets_kind CHECK (kind IN ('IMAGE', 'AUDIO', 'VIDEO', 'PROJECT', 'JR_PROJECT'));
INSERT INTO platform_settings (key, value) VALUES ('media.max_video_bytes', '104857600') ON CONFLICT (key) DO NOTHING;
