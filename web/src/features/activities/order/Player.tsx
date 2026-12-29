'use client';

import { useState } from 'react';
import { useTranslations } from 'next-intl';
import { ArrowDownIcon, ArrowUpIcon } from '@/shared/ui/icons';
import { BlockView } from '../BlockView';
import { ChoiceAudio, ChoiceImage } from '../ChoiceMedia';
import { CorrectAnswer } from '../CorrectAnswer';
import type { PlayerProps } from '../player';
import { boolList, stringList } from '../types';

/**
 * ORDER: sắp xếp bằng nút lên/xuống (chạm được, bàn phím được). Cách thay thế cho kéo thả theo AGENTS.md, mục PWA; kéo thả
 * bằng ngón tay thêm sau khi thử trên máy thật. Thứ tự đang hiện là thứ tự api đã xáo, nên nộp luôn hợp lệ
 * (`defaultAnswer`): học sinh không chạm gì vẫn nộp được, như khi đoán đúng thứ tự phát.
 */
export function OrderPlayer({ activity, feedback, onChange, initial }: PlayerProps<'ORDER'>) {
  const t = useTranslations('student.learn.order');
  // Đề thi mở lại: dùng thứ tự đã lưu nếu nó đúng là một hoán vị của các mục đang hiện, nếu không thì thứ tự api phát.
  const [order, setOrder] = useState<string[]>(() => {
    const shown = activity.items.map((item) => item.id);
    const saved = initial && 'itemIds' in initial ? initial.itemIds : null;
    return saved && saved.length === shown.length && new Set(saved).size === saved.length && saved.every((id) => shown.includes(id)) ? saved : shown;
  });
  const done = feedback !== null;
  const results = boolList(feedback?.results);
  const itemOf = (id: string) => activity.items.find((item) => item.id === id);
  const textOf = (id: string) => itemOf(id)?.text ?? '';

  const move = (from: number, to: number) => {
    if (to < 0 || to >= order.length) return;
    const next = [...order];
    const [item] = next.splice(from, 1);
    if (item === undefined) return;
    next.splice(to, 0, item);
    setOrder(next);
    onChange({ itemIds: next });
  };

  return (
    <div className="flex flex-col gap-3">
      {activity.prompt && activity.prompt.length > 0 ? <BlockView blocks={activity.prompt} /> : null}
      <p className="text-sm text-muted">{t('hint')}</p>
      <ol className="flex flex-col gap-2">
        {order.map((id, index) => {
          const ok = results[index];
          return (
            <li
              key={id}
              className={`flex min-h-12 items-center gap-2 rounded-[var(--radius-card)] border-2 py-1 pl-3 pr-1 ${
                done ? (ok ? 'border-positive bg-pill-positive-bg text-pill-positive-ink' : 'border-negative bg-pill-negative-bg text-pill-negative-ink') : 'border-control bg-surface'
              }`}
            >
              <span className="num w-5 shrink-0 text-sm text-muted">{index + 1}</span>
              <span className="min-w-0 flex-1 text-base">
                <ChoiceImage url={itemOf(id)?.imageUrl} />
                {textOf(id)}
              </span>
              <ChoiceAudio url={itemOf(id)?.audioUrl} />
              {done ? (
                <span className="sr-only">{ok ? t('right') : t('wrong')}</span>
              ) : (
                <span className="flex shrink-0">
                  <button type="button" aria-label={t('moveUp', { text: textOf(id) })} disabled={index === 0} onClick={() => move(index, index - 1)} className="flex size-11 items-center justify-center rounded-[var(--radius-control)] hover:bg-raised focus-visible:outline-2 focus-visible:outline-accent disabled:opacity-30">
                    <ArrowUpIcon />
                  </button>
                  <button type="button" aria-label={t('moveDown', { text: textOf(id) })} disabled={index === order.length - 1} onClick={() => move(index, index + 1)} className="flex size-11 items-center justify-center rounded-[var(--radius-control)] hover:bg-raised focus-visible:outline-2 focus-visible:outline-accent disabled:opacity-30">
                    <ArrowDownIcon />
                  </button>
                </span>
              )}
            </li>
          );
        })}
      </ol>
      {done && results.some((ok) => !ok) ? (
        <CorrectAnswer label={t('correctOrder')}>
          <ol className="mt-1 flex flex-col gap-1">
            {stringList(feedback?.correct?.itemIds).map((id, index) => (
              <li key={id} className="flex items-center gap-2 text-base">
                <span aria-hidden="true" className="num flex size-6 shrink-0 items-center justify-center rounded-full bg-positive text-xs text-white">{index + 1}</span>
                {textOf(id)}
              </li>
            ))}
          </ol>
        </CorrectAnswer>
      ) : null}
    </div>
  );
}
