'use client';

import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { useId, useRef } from 'react';
import { api } from '@/shared/api/http';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { CheckIcon, GlobeIcon } from './hub/icons';
import { FOCUS } from './hub/styles';

/** Tên mỗi ngôn ngữ viết bằng chính ngôn ngữ đó: em không đọc được ngôn ngữ hiện tại vẫn nhận ra (như `LocaleSelect`). */
const NAMES: Record<string, string> = { vi: 'Tiếng Việt', en: 'English' };

/**
 * Đổi ngôn ngữ học của một khoá nhiều ngôn ngữ (V84). Chỉ đổi chữ: mã, tiến độ và XP giữ nguyên. Mọi dữ liệu học của em (khoá, bài, đề, ôn tập, sổ từ) có chữ theo ngôn ngữ nên cả
 * cache `['student']` được tải lại.
 */
export function useSetCourseLanguage(courseId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (language: string) => api.put<unknown>(`/api/student/courses/${courseId}/language`, { language }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['student'] }),
  });
}

/**
 * "Học bằng": chọn ngôn ngữ chữ của khoá (Tiếng Việt, English). Chỉ hiện khi khoá có từ hai ngôn ngữ. Chọn là lưu ngay; chưa chọn thì đang hiện ngôn ngữ mặc định (theo
 * ngôn ngữ app của em), nên không bấm gì cũng không sai. Dạng nhóm nút chọn một (radiogroup), mỗi nút cao 48px, không chỉ dựa vào màu để báo nút đang chọn (có dấu tick).
 */
export function CourseLanguageSwitch({ courseId, languages, language, compact = false }: { courseId: string; languages: string[]; language: string; compact?: boolean }) {
  const t = useTranslations('student.courseLanguage');
  const errorText = useErrorMessage();
  const labelId = useId();
  const set = useSetCourseLanguage(courseId);
  const buttons = useRef<(HTMLButtonElement | null)[]>([]);
  if (languages.length < 2) return null;
  // Đang lưu thì hiện ngay lựa chọn mới (lạc quan); lỗi thì quay về ngôn ngữ cũ và báo.
  const shown = set.isPending && set.variables ? set.variables : language;

  return (
    <div className="flex flex-col gap-2">
      <p id={labelId} className={compact ? 'font-display text-[13px] font-semibold text-site-muted' : 'font-display text-[15px] font-semibold text-site-text-2'}>
        {t('label')}
      </p>
      <div role="radiogroup" aria-labelledby={labelId} className="flex gap-1.5 rounded-2xl bg-site-paper-2 p-1">
        {languages.map((code, index) => {
          const on = code === shown;
          return (
            <button
              key={code}
              type="button"
              role="radio"
              lang={code}
              aria-checked={on}
              // Nhóm nút chọn một theo mẫu ARIA: một nút vào được bằng Tab, mũi tên chuyển và chọn nút kế.
              tabIndex={on ? 0 : -1}
              ref={(node) => {
                buttons.current[index] = node;
              }}
              onKeyDown={(event) => {
                const step = event.key === 'ArrowRight' || event.key === 'ArrowDown' ? 1 : event.key === 'ArrowLeft' || event.key === 'ArrowUp' ? -1 : 0;
                if (step === 0 || set.isPending) return;
                event.preventDefault();
                const target = (index + step + languages.length) % languages.length;
                set.mutate(languages[target]);
                buttons.current[target]?.focus();
              }}
              // Không đặt `disabled` lúc đang lưu: nút đang giữ focus mà bị khoá thì trình duyệt bỏ focus (người dùng bàn phím mất chỗ). Chặn bằng điều kiện trong hàm bấm.
              aria-busy={set.isPending}
              onClick={() => {
                if (!on && !set.isPending) set.mutate(code);
              }}
              className={`flex h-12 min-w-0 flex-1 touch-manipulation items-center justify-center gap-1.5 rounded-xl px-3 font-display text-base font-bold transition-colors duration-150 motion-reduce:transition-none ${FOCUS} ${
                on ? 'bg-site-navy text-white' : 'text-site-ink hover:bg-white'
              }`}
            >
              {on ? <CheckIcon size={18} stroke={3} /> : null}
              <span className="truncate">{NAMES[code] ?? code}</span>
            </button>
          );
        })}
      </div>
      {compact ? null : <p className="text-sm text-site-muted">{t('hint')}</p>}
      {set.isError ? <Notice tone="error">{errorText(set.error)}</Notice> : null}
    </div>
  );
}

/**
 * Lần đầu vào bản đồ của khoá nhiều ngôn ngữ (`languageChosen` false): em PHẢI chọn một ngôn ngữ rồi mới thấy bản đồ. Khác `CourseLanguageSwitch`: ngôn ngữ mặc định cũng
 * không tính là đã chọn, nên bấm nút nào cũng lưu (kể cả nút đang là mặc định). Lưu xong cache `['student']` tải lại, `languageChosen` thành true và cổng tự đóng.
 */
export function CourseLanguageGate({ courseId, languages }: { courseId: string; languages: string[] }) {
  const t = useTranslations('student.courseLanguage');
  const errorText = useErrorMessage();
  const set = useSetCourseLanguage(courseId);
  return (
    <div className="grid min-h-dvh place-items-center bg-site-paper px-4 py-10">
      <div role="dialog" aria-modal="true" aria-labelledby="course-language-gate" className="flex w-full max-w-md flex-col gap-5 rounded-3xl bg-white p-6 shadow-[0_6px_0_var(--site-lift)]">
        <div className="flex flex-col gap-1.5">
          <h1 id="course-language-gate" className="flex items-center gap-2 font-display text-xl font-bold text-site-ink">
            <GlobeIcon size={24} />
            {t('gateTitle')}
          </h1>
          <p className="text-sm text-site-muted">{t('gateHint')}</p>
        </div>
        <div className="flex flex-col gap-2.5">
          {languages.map((code) => (
            <button
              key={code}
              type="button"
              lang={code}
              disabled={set.isPending}
              aria-busy={set.isPending && set.variables === code}
              onClick={() => set.mutate(code)}
              className={`flex h-14 touch-manipulation items-center justify-center rounded-2xl bg-site-navy px-4 font-display text-lg font-bold text-white transition-colors duration-150 hover:bg-site-navy-deep disabled:opacity-60 motion-reduce:transition-none ${FOCUS}`}
            >
              {NAMES[code] ?? code}
            </button>
          ))}
        </div>
        {set.isError ? <Notice tone="error">{errorText(set.error)}</Notice> : null}
      </div>
    </div>
  );
}
