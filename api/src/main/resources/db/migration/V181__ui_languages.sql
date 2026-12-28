-- B29, U21: giao diện thêm tiếng Trung (zh, giản thể), Pháp, Tây Ban Nha, Indonesia. Danh sách trùng với shared.text.UiLanguages.
-- Chỉ nới ngôn ngữ GIAO DIỆN của trung tâm, nhân sự, học sinh, gia đình và phụ huynh. Ngôn ngữ của khoá học (courses, enrollments, exam_attempts, course_templates,
-- media_assets) vẫn chỉ vi và en. main đã có tới V180.

ALTER TABLE centers DROP CONSTRAINT ck_centers_locale;
ALTER TABLE centers ADD CONSTRAINT ck_centers_locale CHECK (locale IN ('vi', 'en', 'zh', 'fr', 'es', 'id'));

ALTER TABLE staff_users DROP CONSTRAINT ck_staff_users_locale;
ALTER TABLE staff_users ADD CONSTRAINT ck_staff_users_locale CHECK (locale IN ('vi', 'en', 'zh', 'fr', 'es', 'id'));

ALTER TABLE students DROP CONSTRAINT ck_students_locale;
ALTER TABLE students ADD CONSTRAINT ck_students_locale CHECK (locale IN ('vi', 'en', 'zh', 'fr', 'es', 'id'));

ALTER TABLE family_accounts DROP CONSTRAINT ck_family_accounts_locale;
ALTER TABLE family_accounts ADD CONSTRAINT ck_family_accounts_locale CHECK (locale IN ('vi', 'en', 'zh', 'fr', 'es', 'id'));

ALTER TABLE student_parent_contacts DROP CONSTRAINT ck_student_parent_contacts_locale;
ALTER TABLE student_parent_contacts ADD CONSTRAINT ck_student_parent_contacts_locale CHECK (locale IN ('vi', 'en', 'zh', 'fr', 'es', 'id'));
