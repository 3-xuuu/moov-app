'use client';

import { useTranslations } from 'next-intl';
import { useId, type Ref } from 'react';
import { textLength } from '../text';
import { COMPOSE_MESSAGES, type ComposeArea } from '../api';

type Props = {
  area: ComposeArea;
  label: string;
  value: string;
  onChange: (value: string) => void;
  max: number;
  /** Giới hạn của ô, luôn hiện trước khi gửi. */
  hint: string;
  error?: string;
  multiline?: boolean;
  /** Ngôn ngữ của chữ đang gõ (bản tiếng Anh của Moov), để trình đọc màn hình và kiểm chính tả đúng tiếng. */
  lang?: string;
  inputRef?: Ref<HTMLInputElement & HTMLTextAreaElement>;
};

/** Ô chữ có đếm ký tự như api đếm. Không dùng `maxLength` (đếm kiểu UTF-16): gõ quá thì số đỏ lên và lúc gửi báo ở ô này. */
export function CountedField({ area, label, value, onChange, max, hint, error, multiline = false, lang, inputRef }: Props) {
  const t = useTranslations(COMPOSE_MESSAGES[area]);
  const id = useId();
  const length = textLength(value);
  const over = length > max;
  const shared = {
    id,
    ref: inputRef,
    value,
    lang,
    'aria-invalid': error || over ? true : undefined,
    'aria-describedby': [`${id}-hint`, `${id}-count`, error ? `${id}-error` : ''].filter(Boolean).join(' '),
    className:
      'block w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none transition-colors focus:border-accent focus:ring-2 focus:ring-accent-track aria-invalid:border-negative',
  };
  return (
    <div>
      <label htmlFor={id} className="mb-2 block text-sm font-medium">
        {label}
      </label>
      {multiline ? (
        <textarea {...shared} rows={5} onChange={(event) => onChange(event.target.value)} className={`${shared.className} min-h-32 resize-y py-2`} />
      ) : (
        <input {...shared} type="text" autoComplete="off" onChange={(event) => onChange(event.target.value)} className={`${shared.className} h-11`} />
      )}
      <div className="mt-1.5 flex items-start justify-between gap-3 text-xs text-muted">
        <p id={`${id}-hint`} className="min-w-0">
          {hint}
        </p>
        <p id={`${id}-count`} className={`num shrink-0 ${over ? 'font-semibold text-negative' : ''}`}>
          {t('counter', { n: length, max })}
        </p>
      </div>
      {error ? (
        <p id={`${id}-error`} role="alert" className="mt-1 text-sm text-negative">
          {error}
        </p>
      ) : null}
    </div>
  );
}
