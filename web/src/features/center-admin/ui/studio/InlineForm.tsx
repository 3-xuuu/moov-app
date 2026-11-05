'use client';

import { useTranslations } from 'next-intl';
import { useId, useRef, type FormEvent, type ReactNode } from 'react';
import { Button } from '@/shared/ui/Button';

type Props = {
  label: string;
  initial?: string;
  maxLength: number;
  submitLabel: string;
  pending: boolean;
  /** Trả về khi gửi; form tự đóng bằng {@code onCancel} do người gọi quyết định sau khi lưu xong. */
  onSubmit: (value: string) => void;
  onCancel?: () => void;
  autoFocus?: boolean;
  /** Ô phụ (ví dụ chọn loại bài) đặt giữa ô nhập và nút. */
  extra?: ReactNode;
};

/** Một ô nhập tên kèm nút lưu. Dùng cho thêm module, thêm bài, đổi tên. */
export function InlineForm({ label, initial = '', maxLength, submitLabel, pending, onSubmit, onCancel, autoFocus, extra }: Props) {
  const t = useTranslations('centerAdmin.studio');
  const input = useRef<HTMLInputElement>(null);
  const id = useId();

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const value = (input.current?.value ?? '').trim();
    if (value) onSubmit(value);
  }

  return (
    <form onSubmit={submit} className="flex flex-wrap items-center gap-2">
      <label className="sr-only" htmlFor={id}>
        {label}
      </label>
      <input
        id={id}
        ref={input}
        defaultValue={initial}
        maxLength={maxLength}
        required
        autoFocus={autoFocus}
        autoComplete="off"
        placeholder={label}
        className="h-10 min-w-0 flex-1 basis-48 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none placeholder:text-muted focus:border-accent focus:ring-2 focus:ring-accent-track"
      />
      {extra}
      <Button type="submit" variant="primary" pending={pending}>
        {submitLabel}
      </Button>
      {onCancel ? <Button onClick={onCancel}>{t('cancel')}</Button> : null}
    </form>
  );
}
