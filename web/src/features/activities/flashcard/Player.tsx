'use client';

import { useState } from 'react';
import { useTranslations } from 'next-intl';
import { Button } from '@/shared/ui/Button';
import type { PlayerProps } from '../player';

/**
 * FLASHCARD: lật từng thẻ; chỉ nộp được sau khi đã tới thẻ cuối (xem hết mới tính xong, `defaultAnswer`). Nút lật là `<button>` (không phải div bấm được), `aria-live` đọc mặt sau
 * khi lật. Âm thanh chỉ phát khi học sinh bấm (iOS không cho autoplay).
 */
export function FlashcardPlayer({ activity, onChange }: PlayerProps<'FLASHCARD'>) {
  const t = useTranslations('student.learn.flashcard');
  const [index, setIndex] = useState(0);
  const [flipped, setFlipped] = useState(false);
  const card = activity.cards[index];
  if (!card) return null;
  const last = index === activity.cards.length - 1;

  return (
    <div className="flex flex-col gap-3">
      <p className="num font-display text-[15px] font-semibold text-muted">{t('position', { n: index + 1, total: activity.cards.length })}</p>
      <button
        type="button"
        onClick={() => setFlipped((value) => !value)}
        aria-label={flipped ? t('showFront') : t('showBack')}
        className={`flex min-h-64 w-full touch-manipulation flex-col items-center justify-center gap-3 rounded-[24px] border-2 border-b-[6px] p-6 text-center transition-[transform,background-color] duration-[120ms] active:translate-y-0.5 focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy motion-reduce:transition-none lg:min-h-80 ${flipped ? 'border-site-navy bg-site-navy text-white' : 'border-site-cyan bg-site-cyan-soft text-ink'}`}
      >
        {card.imageUrl && !flipped ? (
          // eslint-disable-next-line @next/next/no-img-element -- URL ký đổi mỗi giờ (AGENTS.md, mục Giao diện)
          <img src={card.imageUrl} alt="" width={320} height={200} className="h-auto max-h-40 w-auto max-w-full rounded-[var(--radius-control)]" />
        ) : null}
        <span aria-live="polite" className="font-display text-3xl leading-snug font-bold lg:text-[40px]">
          {flipped ? card.back : card.front}
        </span>
        <span className={`text-[15px] ${flipped ? 'text-site-sky-text' : 'text-muted'}`}>{flipped ? t('showFront') : t('showBack')}</span>
      </button>
      {card.audioUrl ? <audio controls preload="metadata" src={card.audioUrl} className="w-full" aria-label={t('audio')} /> : null}
      <div className="flex gap-2">
        <Button
          className="h-14 flex-1 rounded-2xl border-2 border-b-4 font-display text-base font-bold"
          disabled={index === 0}
          onClick={() => {
            setIndex(index - 1);
            setFlipped(false);
          }}
        >
          {t('previous')}
        </Button>
        <Button
          className="h-14 flex-1 rounded-2xl border-2 border-b-4 font-display text-base font-bold"
          disabled={last}
          onClick={() => {
            setIndex(index + 1);
            setFlipped(false);
            if (index + 1 === activity.cards.length - 1) onChange({});
          }}
        >
          {t('next')}
        </Button>
      </div>
    </div>
  );
}
