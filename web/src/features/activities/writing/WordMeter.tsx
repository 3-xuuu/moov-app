'use client';

import { useTranslations } from 'next-intl';
import { countWords } from './words';

/**
 * Số chữ đã viết so với yêu cầu, dưới ô viết: số, thanh và một câu nói bằng chữ còn thiếu bao nhiêu (không chỉ bằng màu). Chỉ nhắc, không chặn gõ. `minWords` có thể vắng (api cũ hay dạng đề không đòi):
 * khi đó chỉ đếm chữ.
 */
export function WordMeter({ id, text, minWords, maxWords }: { id: string; text: string; minWords: number | null; maxWords: number | null }) {
  const t = useTranslations('student.writingRoom');
  const words = countWords(text);
  const missing = minWords === null ? 0 : Math.max(0, minWords - words);
  const over = maxWords === null ? 0 : Math.max(0, words - maxWords);
  return (
    <div id={id} className="flex min-w-0 flex-wrap items-center gap-x-3 gap-y-1">
      <p className="num text-[15px] text-site-text">
        <span className="font-display text-lg font-bold text-site-ink">{words}</span> {t('words')}
      </p>
      {minWords !== null ? (
        <>
          <span role="progressbar" aria-label={t('progress')} aria-valuemin={0} aria-valuemax={minWords} aria-valuenow={Math.min(words, minWords)} className="h-2.5 w-24 overflow-hidden rounded-full bg-site-lift sm:w-40">
            <span className={`block h-full rounded-full ${missing === 0 ? 'bg-site-green' : 'bg-site-navy'}`} style={{ width: `${Math.min(100, (words / minWords) * 100)}%` }} />
          </span>
          <p className="num text-sm text-site-muted">
            {t('min', { n: minWords })}
            {' · '}
            <span className={missing === 0 ? 'font-semibold text-pill-positive-ink' : 'font-semibold text-site-text-2'}>{missing === 0 ? t('enough') : t('short', { n: missing })}</span>
          </p>
        </>
      ) : null}
      {maxWords !== null ? <p className={`num text-sm ${over > 0 ? 'font-semibold text-negative' : 'text-site-muted'}`}>{over > 0 ? t('over', { n: over }) : t('max', { n: maxWords })}</p> : null}
    </div>
  );
}
