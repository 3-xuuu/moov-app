'use client';

import { useState } from 'react';
import { useTranslations } from 'next-intl';
import { Button } from '@/shared/ui/Button';
import { BlockAudio } from '../listening/AudioClip';
import type { PlayerProps } from '../player';

/**
 * FLASHCARD: lật từng thẻ; chỉ nộp được sau khi đã tới thẻ cuối (xem hết mới tính xong, `defaultAnswer`). Nút lật là `<button>` (không phải div bấm được), `aria-live` đọc mặt sau
 * khi lật. Âm thanh chỉ phát khi học sinh bấm (iOS không cho autoplay).
 *
 * Sau khi lật, em tự đánh giá: "Ôn lại" (đưa từ vào Sổ tay là từ hay sai) hoặc "Đã thuộc". Câu trả lời nộp đi là `{ again: [id thẻ] }`
 * (V1-05): api ghi vào sổ tay từ vựng; không đánh giá gì thì `{ again: [] }` và các từ vẫn vào sổ như đã gặp. Thẻ không có chấm điểm.
 * `rating` chỉ bật ở bài học của học sinh (`ActivityRunner`): trong phòng thi (tài liệu) và bản xem trước của giáo viên không có sổ để ghi.
 */
export function FlashcardPlayer({ activity, onChange, rating = false }: PlayerProps<'FLASHCARD'> & { rating?: boolean }) {
  const t = useTranslations('student.learn.flashcard');
  const [index, setIndex] = useState(0);
  const [flipped, setFlipped] = useState(false);
  const [again, setAgain] = useState<string[]>([]);
  // Các thẻ em đã bấm "Đã thuộc" (để báo đúng trạng thái cho trình đọc màn hình: thẻ chưa đánh giá không phải "đã thuộc").
  const [known, setKnown] = useState<string[]>([]);
  // Đã tới thẻ cuối chưa: từ lúc đó câu trả lời được gửi lên (và cập nhật mỗi lần em đổi ý về một thẻ).
  const [reachedLast, setReachedLast] = useState(false);
  const card = activity.cards[index];
  if (!card) return null;
  const last = index === activity.cards.length - 1;

  const move = (next: number, nextAgain: string[]) => {
    setIndex(next);
    setFlipped(false);
    if (next === activity.cards.length - 1 || reachedLast) {
      setReachedLast(true);
      onChange({ again: nextAgain });
    }
  };
  const rate = (isAgain: boolean) => {
    const nextAgain = isAgain ? [...again.filter((id) => id !== card.id), card.id] : again.filter((id) => id !== card.id);
    setAgain(nextAgain);
    setKnown(isAgain ? known.filter((id) => id !== card.id) : [...known.filter((id) => id !== card.id), card.id]);
    if (last) {
      setReachedLast(true);
      onChange({ again: nextAgain });
    } else {
      move(index + 1, nextAgain);
    }
  };

  return (
    <div className="flex flex-col gap-3">
      <p className="num font-display text-[15px] font-semibold text-muted">{t('position', { n: index + 1, total: activity.cards.length })}</p>
      <button
        type="button"
        onClick={() => setFlipped((value) => !value)}
        aria-label={flipped ? t('showFront') : t('showBack')}
        className={`flex min-h-64 w-full touch-manipulation flex-col items-center justify-center gap-3 rounded-[calc(24px*var(--tenant-radius-scale,1))] border-2 border-b-[6px] p-6 text-center transition-[transform,background-color] duration-[120ms] active:translate-y-0.5 focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy motion-reduce:transition-none lg:min-h-80 ${flipped ? 'border-site-navy bg-site-navy text-white' : 'border-site-cyan bg-site-cyan-soft text-ink'}`}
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
      {card.audioUrl ? <BlockAudio key={card.id} src={card.audioUrl} label={t('audio')} /> : null}
      {/* Video nằm ngoài nút lật thẻ: bấm phát không được lật thẻ. */}
      {card.videoUrl ? <video key={`${card.id}-video`} controls playsInline preload="metadata" src={card.videoUrl} aria-label={t('video')} className="max-h-64 w-full rounded-[var(--radius-card)] bg-raised" /> : null}
      {rating && flipped ? (
        <div className="flex gap-2">
          <Button className="h-14 flex-1 rounded-2xl border-2 border-b-4 font-display text-base font-bold" aria-pressed={again.includes(card.id)} onClick={() => rate(true)}>
            {t('again')}
          </Button>
          <Button className="h-14 flex-1 rounded-2xl border-2 border-b-4 font-display text-base font-bold" aria-pressed={known.includes(card.id)} onClick={() => rate(false)}>
            {t('known')}
          </Button>
        </div>
      ) : null}
      <div className="flex gap-2">
        <Button
          className="h-14 flex-1 rounded-2xl border-2 border-b-4 font-display text-base font-bold"
          disabled={index === 0}
          onClick={() => move(index - 1, again)}
        >
          {t('previous')}
        </Button>
        <Button
          className="h-14 flex-1 rounded-2xl border-2 border-b-4 font-display text-base font-bold"
          disabled={last}
          onClick={() => move(index + 1, again)}
        >
          {t('next')}
        </Button>
      </div>
    </div>
  );
}
