'use client';

import { useTranslations } from 'next-intl';
import { useState } from 'react';
import { CheckIcon, XIcon } from '../hub/icons';
import { decodeAnswer, encodeAnswer } from './answerCode';

type Kind = 'ORDER' | 'MATCH' | 'FILL';

/**
 * Trả lời câu nhiều ô (xếp thứ tự, nối cặp, điền chỗ trống): kho mục (đã xáo) nằm bên dưới, các ô nằm bên trên. Chạm một mục là điền vào ô trống đầu tiên, chạm một ô đã điền để bỏ mục đó ra.
 * Điền đủ các ô thì nút "Chốt" mở (không tự gửi: tránh gửi nhầm khi bấm vội). Sau khi gửi, và ở lượt xem đáp án, mỗi ô hiện mục em đã chọn kèm đúng hay sai và đáp án đúng.
 * Mã đáp án là số nguyên (xem `answerCode.ts`): `chosen` là câu trả lời đã gửi, `correct` chỉ có khi đáp án đã mở.
 */
export function SlotsAnswer({
  kind,
  options,
  lefts,
  slots,
  chosen,
  correct,
  open,
  onSubmit,
}: {
  kind: Kind;
  options: { id?: number; text?: string }[];
  lefts?: string[];
  slots: number;
  chosen: number | null;
  correct?: number;
  open: boolean;
  onSubmit: (answer: number) => void;
}) {
  const t = useTranslations('student.arena.slots');
  const n = options.length;
  const [draft, setDraft] = useState<(number | null)[]>(() => Array.from({ length: slots }, () => null));
  const locked = !open || chosen !== null;
  const placed = chosen !== null ? decodeAnswer(chosen, n, slots) : draft;
  const right = correct !== undefined ? decodeAnswer(correct, n, slots) : null;
  const used = new Set(placed.filter((id): id is number => id !== null));
  const full = draft.every((id) => id !== null);
  const textOf = (id: number | null) => (id === null ? null : (options.find((option) => option.id === id)?.text ?? options[id]?.text ?? ''));

  const label = (index: number) => (kind === 'MATCH' ? (lefts?.[index] ?? '') : kind === 'ORDER' ? t('position', { n: index + 1 }) : t('blank', { n: index + 1 }));

  function put(id: number) {
    if (locked || used.has(id)) return;
    const at = draft.findIndex((value) => value === null);
    if (at === -1) return;
    setDraft(draft.map((value, index) => (index === at ? id : value)));
  }

  function clear(index: number) {
    if (locked) return;
    setDraft(draft.map((value, at) => (at === index ? null : value)));
  }

  return (
    <div className="mt-auto flex flex-col gap-4">
      <p className="text-center text-sm font-semibold text-white/90">{t(`hint.${kind}`)}</p>
      <ol className="grid gap-2 sm:grid-cols-2">
        {placed.map((id, index) => {
          const mark = right ? (id === right[index] ? 'right' : 'wrong') : null;
          return (
            <li key={index} className="flex min-w-0 items-center gap-2 rounded-2xl bg-white/10 p-2">
              <span className="min-w-0 max-w-[45%] shrink-0 truncate px-1 font-display text-sm font-bold text-white">{label(index)}</span>
              <button
                type="button"
                disabled={locked || id === null}
                onClick={() => clear(index)}
                aria-label={id === null ? t('emptySlot', { label: label(index) }) : t('removeItem', { text: textOf(id) ?? '' })}
                className={`flex min-h-12 min-w-0 flex-1 touch-manipulation items-center justify-between gap-2 rounded-xl px-3 py-2 text-left font-display text-lg font-bold focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-white ${
                  mark === 'right' ? 'bg-white text-site-ink ring-4 ring-site-green' : mark === 'wrong' ? 'bg-site-red-soft text-site-red-ink ring-4 ring-site-red-ink' : id === null ? 'border-2 border-dashed border-white/50 text-white/60' : 'bg-white text-site-ink'
                }`}
              >
                <span className="min-w-0 break-words">{id === null ? '…' : textOf(id)}</span>
                {mark === 'right' ? <CheckIcon size={20} stroke={3.5} /> : mark === 'wrong' ? <XIcon size={20} stroke={3.5} /> : null}
              </button>
              {mark === 'wrong' && right ? <span className="sr-only">{t('correctIs', { text: textOf(right[index]) ?? '' })}</span> : null}
            </li>
          );
        })}
      </ol>
      {right && placed.some((id, index) => id !== right[index]) ? (
        <ol className="grid gap-1 rounded-2xl bg-site-night/80 p-3 text-white sm:grid-cols-2">
          {right.map((id, index) => (
            <li key={index} className="min-w-0 break-words text-sm">
              <span className="font-semibold">{label(index)}: </span>
              {textOf(id)}
            </li>
          ))}
        </ol>
      ) : null}
      {!right ? (
        <>
          <ul className="flex flex-wrap justify-center gap-2" aria-label={t('pool')}>
            {options.map((option, index) => {
              const id = option.id ?? index;
              return (
                <li key={id}>
                  <button
                    type="button"
                    disabled={locked || used.has(id)}
                    onClick={() => put(id)}
                    className="min-h-12 touch-manipulation rounded-xl bg-white px-4 py-2 font-display text-lg font-bold text-site-ink shadow-[0_4px_0_var(--site-lift)] transition-[transform,box-shadow] duration-[120ms] focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-white active:translate-y-0.5 active:shadow-[0_2px_0_var(--site-lift)] disabled:opacity-40 disabled:shadow-none motion-reduce:transition-none"
                  >
                    {option.text}
                  </button>
                </li>
              );
            })}
          </ul>
          {!locked ? (
            <button
              type="button"
              disabled={!full}
              onClick={() => onSubmit(encodeAnswer(draft as number[], n))}
              className="mx-auto min-h-12 w-full max-w-xs touch-manipulation rounded-2xl bg-site-orange px-6 font-display text-lg font-bold text-site-night shadow-[0_5px_0_var(--site-orange-ink)] transition-opacity focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-white disabled:opacity-50 disabled:shadow-none"
            >
              {t('confirm')}
            </button>
          ) : null}
        </>
      ) : null}
    </div>
  );
}
