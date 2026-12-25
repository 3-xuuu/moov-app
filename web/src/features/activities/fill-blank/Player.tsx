'use client';

import { Fragment, useState } from 'react';
import { useTranslations } from 'next-intl';
import { BlockView } from '../BlockView';
import { CorrectAnswer } from '../CorrectAnswer';
import type { PlayerProps } from '../player';
import { boolList, stringList } from '../types';

// Chỗ trống trong câu là {{1}} đến {{n}} (ActivityCodec). Tách bằng group để phần chữ và số chỗ trống xen kẽ nhau.
const BLANK = /\{\{(\d+)\}\}/g;

/** FILL_BLANK: ô nhập nằm ngay trong câu. Ô nhập 16px trở lên để iOS không tự phóng to. */
export function FillBlankPlayer({ activity, feedback, onChange, initial }: PlayerProps<'FILL_BLANK'>) {
  const t = useTranslations('student.learn.fill');
  const [values, setValues] = useState<string[]>(() =>
    Array.from({ length: activity.blankCount }, (_, index) => (initial && 'answers' in initial && Array.isArray(initial.answers) ? (initial.answers[index] ?? '') : '')),
  );
  const results = boolList(feedback?.results);
  const correct = stringList(feedback?.correct?.answers);

  const set = (index: number, value: string) => {
    const next = values.map((entry, i) => (i === index ? value : entry));
    setValues(next);
    // Nộp được khi mọi chỗ trống đã có chữ: ô để trống chắc chắn sai, hỏi lại một lần trước khi gửi còn tốt hơn mất lượt.
    onChange(next.every((entry) => entry.trim() !== '') ? { answers: next } : null);
  };

  const parts = activity.text.split(BLANK);
  return (
    <div className="flex flex-col gap-4">
      {activity.prompt && activity.prompt.length > 0 ? <BlockView blocks={activity.prompt} /> : null}
      {/* key theo vị trí: câu được tách ra từ một chuỗi, không có id riêng và không bao giờ đổi thứ tự khi đang hiện. */}
      <p className="whitespace-pre-line text-[length:var(--content-text)] leading-[2.6]">
        {parts.map((part, i) => {
          // split với group capture: phần tử lẻ là số chỗ trống, phần tử chẵn là chữ.
          if (i % 2 === 0) return <Fragment key={`t${i}`}>{part}</Fragment>;
          const index = Number(part) - 1;
          const done = feedback !== null;
          const ok = results[index];
          return (
            <input
              key={`b${i}`}
              type="text"
              value={values[index] ?? ''}
              onChange={(event) => set(index, event.target.value)}
              disabled={done}
              maxLength={200}
              autoComplete="off"
              autoCapitalize="off"
              spellCheck={false}
              aria-label={t('blank', { n: index + 1 })}
              className={`mx-1 inline-block h-12 w-40 rounded-[var(--radius-control)] border-2 bg-surface px-3 text-lg font-semibold outline-none transition-colors focus:border-accent focus:ring-2 focus:ring-accent-track disabled:cursor-default ${
                done ? (ok ? 'border-positive bg-pill-positive-bg' : 'border-negative bg-pill-negative-bg') : 'border-control'
              }`}
            />
          );
        })}
      </p>
      {feedback ? (
        // key theo vị trí chỗ trống: kết quả trả về theo thứ tự chỗ trống, không có id.
        <ul className="flex flex-col gap-2">
          {results.map((ok, index) => (
            <li key={index} className={ok ? 'text-sm text-positive' : ''}>
              {ok ? t('rightBlank', { n: index + 1 }) : <CorrectAnswer compact label={t('blankLabel', { n: index + 1 })}>{correct[index] ?? ''}</CorrectAnswer>}
            </li>
          ))}
        </ul>
      ) : null}
    </div>
  );
}
