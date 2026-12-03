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
 * Nút đổi ngôn ngữ gọn cho thanh trên điện thoại (chỗ hẹp, thanh dính nên không thể thêm hàng): hiện ngôn ngữ đang học, bấm là chuyển sang ngôn ngữ kế. Tên truy cập nói rõ sẽ đổi sang gì.
 * Cùng một lần lưu với `CourseLanguageSwitch`, nên tiến độ giữ nguyên.
 */
export function CourseLanguageToggle({ courseId, languages, language }: { courseId: string; languages: string[]; language: string }) {
  const t = useTranslations('student.courseLanguage');
  const set = useSetCourseLanguage(courseId);
  if (languages.length < 2) return null;
  const shown = set.isPending && set.variables ? set.variables : language;
  const next = languages[(languages.indexOf(shown) + 1) % languages.length];
  return (
    <button
      type="button"
      aria-busy={set.isPending}
      aria-label={t('switchTo', { language: NAMES[next] ?? next })}
      onClick={() => {
        if (!set.isPending) set.mutate(next);
      }}
      className={`flex h-11 min-w-11 shrink-0 touch-manipulation items-center justify-center gap-1 rounded-xl bg-site-paper-2 px-2.5 font-display text-[13px] font-bold text-site-ink transition-colors duration-150 hover:bg-site-lift motion-reduce:transition-none ${FOCUS}`}
    >
      <GlobeIcon size={16} />
      <span lang={shown}>{shown.toUpperCase()}</span>
    </button>
  );
}
