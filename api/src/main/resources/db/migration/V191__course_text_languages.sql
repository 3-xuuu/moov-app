-- Chữ khoá ở thêm zh, fr, es, id (B29 lát L7): ai-service dịch được từ 29/12. Ngôn ngữ DẠY của khoá (courses, course_templates) vẫn chỉ en, vi.
ALTER TABLE courses DROP CONSTRAINT ck_courses_extra_languages, ADD CONSTRAINT ck_courses_extra_languages CHECK (extra_languages <@ ARRAY['vi', 'en', 'zh', 'fr', 'es', 'id']::text[]);
ALTER TABLE course_texts DROP CONSTRAINT ck_course_texts_lang, ADD CONSTRAINT ck_course_texts_lang CHECK (lang IN ('vi', 'en', 'zh', 'fr', 'es', 'id'));
ALTER TABLE module_texts DROP CONSTRAINT ck_module_texts_lang, ADD CONSTRAINT ck_module_texts_lang CHECK (lang IN ('vi', 'en', 'zh', 'fr', 'es', 'id'));
ALTER TABLE lesson_texts DROP CONSTRAINT ck_lesson_texts_lang, ADD CONSTRAINT ck_lesson_texts_lang CHECK (lang IN ('vi', 'en', 'zh', 'fr', 'es', 'id'));
ALTER TABLE activity_texts DROP CONSTRAINT ck_activity_texts_lang, ADD CONSTRAINT ck_activity_texts_lang CHECK (lang IN ('vi', 'en', 'zh', 'fr', 'es', 'id'));
ALTER TABLE enrollments DROP CONSTRAINT ck_enrollments_language,
    ADD CONSTRAINT ck_enrollments_language CHECK (language IS NULL OR language IN ('vi', 'en', 'zh', 'fr', 'es', 'id'));
ALTER TABLE exam_attempts DROP CONSTRAINT ck_exam_attempts_language,
    ADD CONSTRAINT ck_exam_attempts_language CHECK (language IS NULL OR language IN ('vi', 'en', 'zh', 'fr', 'es', 'id'));
