'use client';

import { useLocale, useTranslations } from 'next-intl';
import { Notice } from '@/shared/ui/Notice';
import type { SourceCut } from './aiGenerate';

/** Tài liệu mà AI chỉ đọc được một phần: nói nguồn nào, mất bao nhiêu, để giáo viên chia nhỏ tài liệu thay vì tưởng AI đã đọc hết. */
export function SourceCutNotice({ cuts }: { cuts: SourceCut[] | undefined }) {
  const t = useTranslations('centerAdmin.aiSources.cut');
  const locale = useLocale();
  if (!cuts?.length) return null;
  const number = (n: number) => n.toLocaleString(locale);
  return (
    <Notice tone="warning">
      <p className="font-medium">{t('title')}</p>
      <ul className="mt-1 list-disc pl-5">
        {cuts.map((cut, i) => {
          const name = cut.name ?? t('pasted');
          return (
            <li key={i} className="break-words">
              {cut.used < cut.total ? <span className="block">{t('part', { name, percent: Math.floor((cut.used * 100) / cut.total), used: number(cut.used), total: number(cut.total) })}</span> : null}
              {cut.partial ? <span className="block">{t('partial', { name })}</span> : null}
              {cut.skippedPages > 0 ? <span className="block">{t('pages', { name, count: cut.skippedPages })}</span> : null}
            </li>
          );
        })}
      </ul>
      <p className="mt-1">{t('advice')}</p>
    </Notice>
  );
}

/** Ô dán nội dung đầy thì trình duyệt tự bỏ phần dán dư mà không báo gì. */
export function TextFullHint({ value, max }: { value: string; max: number }) {
  const t = useTranslations('centerAdmin.aiSources.cut');
  const locale = useLocale();
  // max - 1: cắt đúng giữa một emoji thì trình duyệt giữ lại ít hơn trần một ký tự.
  if (value.length < max - 1) return null;
  return (
    <p role="status" className="mt-1 text-xs text-negative">
      {t('textFull', { max: max.toLocaleString(locale) })}
    </p>
  );
}
