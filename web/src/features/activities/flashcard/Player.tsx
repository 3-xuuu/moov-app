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
      <p className="num text-sm text-muted">{t('position', { n: index + 1, total: activity.cards.length })}</p>
      <button
        type="button"
        onClick={() => setFlipped((value) => !value)}
        aria-label={flipped ? t('showFront') : t('showBack')}
        className="flex min-h-48 w-full flex-col items-center justify-center gap-3 rounded-[var(--radius-card)] border-2 border-control bg-surface p-6 text-center transition-colors duration-150 hover:bg-raised focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
      >
        {card.imageUrl && !flipped ? (
          // eslint-disable-next-line @next/next/no-img-element -- URL ký đổi mỗi giờ (AGENTS.md, mục Giao diện)
          <img src={card.imageUrl} alt="" width={320} height={200} className="h-auto max-h-40 w-auto max-w-full rounded-[var(--radius-control)]" />
        ) : null}
        <span aria-live="polite" className="text-2xl font-semibold leading-snug">
          {flipped ? card.back : card.front}
        </span>
        <span className="text-sm text-muted">{flipped ? t('showFront') : t('showBack')}</span>
      </button>
      {card.audioUrl ? <audio controls preload="metadata" src={card.audioUrl} className="w-full" aria-label={t('audio')} /> : null}
      <div className="flex gap-2">
        <Button
          className="h-12 flex-1"
          disabled={index === 0}
          onClick={() => {
            setIndex(index - 1);
            setFlipped(false);
          }}
        >
          {t('previous')}
        </Button>
        <Button
          className="h-12 flex-1"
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
