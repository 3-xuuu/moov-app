'use client';

import { useTranslations } from 'next-intl';
import { useId } from 'react';
import { COURSE_SUBJECTS, type CourseSubject } from '@/shared/courseSubjects';

/**
 * Chọn môn của khoá (api V82): Ngoại ngữ, Toán, Khoa học, Lập trình hoặc Tổng hợp. Môn gợi ý dạng bài khi soạn và quyết định dạng AI được sinh; giáo viên vẫn thêm được
 * dạng ngoài môn ở Studio. Dùng cho form tạo khoá, chi tiết khoá, AI tạo khoá và mẫu khoá.
 */
export function SubjectPicker({ value, onChange, name = 'subject', disabled, label }: { value: CourseSubject; onChange: (subject: CourseSubject) => void; name?: string; disabled?: boolean; label?: string }) {
  const t = useTranslations('centerAdmin.subject');
  const id = useId();
  return (
    <fieldset className="min-w-0" disabled={disabled}>
      <legend className="mb-2 text-sm font-medium">{label ?? t('label')}</legend>
      <div className="flex flex-wrap gap-0.5 rounded-[9px] bg-raised p-[3px]">
        {COURSE_SUBJECTS.map((subject) => (
          <label
            key={subject}
            className={`inline-flex h-10 cursor-pointer items-center rounded-[7px] px-3 text-sm font-semibold has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-accent ${
              value === subject ? 'bg-surface text-ink shadow-sm' : 'text-muted hover:text-ink'
            }`}
          >
            <input type="radio" name={name} value={subject} checked={value === subject} onChange={() => onChange(subject)} className="sr-only" aria-describedby={`${id}-hint`} />
            {t(subject)}
          </label>
        ))}
      </div>
      <p id={`${id}-hint`} className="mt-1.5 text-xs text-muted">
        {t(`hint.${value}`)}
      </p>
    </fieldset>
  );
}
