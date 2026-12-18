'use client';

import { useState } from 'react';
import { useTranslations } from 'next-intl';
import { BlockView } from '../BlockView';
import { CorrectAnswer } from '../CorrectAnswer';
import type { PlayerProps } from '../player';

// Chỉ số thập phân thường. `Number()` một mình nhận cả "0x1F", "0b101", "1e3": học sinh gõ nhầm sẽ bị nộp thành số khác mà không
// được báo.
const DECIMAL = /^[+-]?(\d+([.,]\d*)?|[.,]\d+)$/;

/** Nhận cả dấu phẩy thập phân kiểu Việt ("3,5"). Chuỗi không phải số thập phân hữu hạn là chưa nộp được. */
function parseNumber(raw: string): number | null {
  const text = raw.trim();
  if (!DECIMAL.test(text)) return null;
  const value = Number(text.replace(',', '.'));
  return Number.isFinite(value) ? value : null;
}

/** NUMERIC: một đáp số. `inputMode="decimal"` bật bàn phím số trên điện thoại. */
export function NumericPlayer({ activity, feedback, onChange, initial }: PlayerProps<'NUMERIC'>) {
  const t = useTranslations('student.learn.numeric');
  const [text, setText] = useState(() => (initial && 'value' in initial ? String(initial.value) : ''));
  const value = parseNumber(text);
  const done = feedback !== null;
  const correctValue = feedback?.correct?.value;

  return (
    <div className="flex flex-col gap-4">
      <BlockView blocks={activity.prompt} />
      <div className="flex items-center gap-2">
        <input
          type="text"
          inputMode="decimal"
          value={text}
          disabled={done}
          autoComplete="off"
          maxLength={40}
          aria-label={t('answer')}
          aria-invalid={text.trim() !== '' && value === null ? true : undefined}
          onChange={(event) => {
            setText(event.target.value);
            const parsed = parseNumber(event.target.value);
            onChange(parsed === null ? null : { value: parsed });
          }}
          className="h-12 w-44 rounded-[var(--radius-control)] border-2 border-control bg-surface px-3 text-lg outline-none transition-colors focus:border-accent focus:ring-2 focus:ring-accent-track disabled:bg-raised aria-invalid:border-negative"
        />
        {activity.unit ? <span className="text-base text-muted">{activity.unit}</span> : null}
      </div>
      {text.trim() !== '' && value === null ? <p className="text-sm text-negative">{t('notNumber')}</p> : null}
      {done && typeof correctValue === 'number' && !(value !== null && Math.abs(value - correctValue) < 1e-9) ? <CorrectAnswer>{`${correctValue} ${activity.unit ?? ''}`.trim()}</CorrectAnswer> : null}
    </div>
  );
}
