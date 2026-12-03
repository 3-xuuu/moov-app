'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import type { CourseTree } from './courseTree';
import { COURSE_LANGUAGES, useAddLanguage } from './languages';

/**
 * Các ngôn ngữ của khoá (V83): ngôn ngữ gốc (soạn ở Studio như thường) và các ngôn ngữ thêm (mỗi cái có màn bản dịch riêng). Một khoá, nhiều ngôn ngữ: cùng
 * cấu trúc, đáp án và tiến độ, chỉ chữ có thêm bản. Thêm bằng AI ở màn dịch (nút trên đầu khoá); nút "Thêm ngôn ngữ trống" để giáo viên tự dịch tay.
 */
export function LanguagesBar({ courseId, tree, aiAvailable }: { courseId: string; tree: CourseTree; aiAvailable: boolean }) {
  const t = useTranslations('centerAdmin.studio.languagesBar');
  const tLang = useTranslations('centerAdmin.studio.languages');
  const errorText = useErrorMessage();
  const add = useAddLanguage(courseId);
  const languages = tree.languages ?? [];
  const missing = COURSE_LANGUAGES.filter((language) => !languages.includes(language));
  if (languages.length === 0) return null;
  const [base, ...extras] = languages;

  return (
    <section aria-label={t('title')} className="mt-4 flex flex-wrap items-center gap-2 rounded-[var(--radius-card)] border border-control bg-surface px-4 py-3 text-sm">
      <span className="font-medium">{t('title')}</span>
      <span className="rounded-full bg-raised px-2.5 py-0.5 text-xs">{t('base', { language: tLang(base as 'vi' | 'en') })}</span>
      {extras.map((language) => (
        <Link key={language} href={`/admin/courses/${courseId}/languages/${language}`} className="rounded-full bg-accent-soft px-2.5 py-0.5 text-xs font-medium text-accent-ink underline-offset-2 hover:underline">
          {t('extra', { language: tLang(language as 'vi' | 'en') })}
        </Link>
      ))}
      {missing.map((language) => (
        <span key={language} className="flex items-center gap-1">
          <Button pending={add.isPending && add.variables === language} onClick={() => add.mutate(language)}>
            {t('addEmpty', { language: tLang(language) })}
          </Button>
        </span>
      ))}
      {aiAvailable && missing.length > 0 ? (
        <Link href={`/admin/courses/${courseId}/translate`} className="text-xs font-medium text-accent-ink underline-offset-2 hover:underline">
          {t('addWithAi')}
        </Link>
      ) : null}
      {aiAvailable && missing.length === 0 && extras.length > 0 ? (
        <Link href={`/admin/courses/${courseId}/translate?to=${extras[0]}`} className="text-xs font-medium text-accent-ink underline-offset-2 hover:underline">
          {t('retranslateWithAi')}
        </Link>
      ) : null}
      {add.isError ? <Notice tone="error">{errorText(add.error)}</Notice> : null}
    </section>
  );
}
