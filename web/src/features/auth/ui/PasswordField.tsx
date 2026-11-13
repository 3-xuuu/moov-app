'use client';

import { useId, useState, type ReactNode } from 'react';
import { useTranslations } from 'next-intl';
import { CheckIcon, EyeIcon, EyeOffIcon } from '@/features/public-site/ui/icons';

/**
 * Ô mật khẩu có nút hiện/ẩn (Figma v3). `strength` thêm thanh độ mạnh bốn đoạn và dòng quy tắc dưới ô: chỉ là gợi ý
 * cho người dùng, luật thật là độ dài 8 đến 64 ở api (SetPasswordRequest). `labelAside` là link nằm cùng hàng với nhãn
 * (ví dụ "Quên mật khẩu?").
 */
export function PasswordField({
  label,
  name,
  autoComplete,
  minLength,
  maxLength,
  autoFocus,
  strength = false,
  labelAside,
  hint,
  error,
}: {
  label: string;
  name: string;
  autoComplete: 'current-password' | 'new-password';
  minLength?: number;
  maxLength?: number;
  autoFocus?: boolean;
  strength?: boolean;
  labelAside?: ReactNode;
  hint?: ReactNode;
  error?: string;
}) {
  const t = useTranslations('auth.password');
  const id = useId();
  const [shown, setShown] = useState(false);
  const [value, setValue] = useState('');
  const score = strength ? scoreOf(value) : 0;
  const describedBy = [hint ? `${id}-hint` : '', error ? `${id}-error` : '', strength ? `${id}-rule` : ''].filter(Boolean).join(' ') || undefined;
  const enough = value.length >= (minLength ?? 8);

  return (
    <div>
      <div className="mb-2 flex items-baseline justify-between gap-3">
        <label htmlFor={id} className="block text-sm font-medium">
          {label}
        </label>
        {labelAside}
      </div>
      <div className="relative">
        <input
          id={id}
          name={name}
          type={shown ? 'text' : 'password'}
          autoComplete={autoComplete}
          minLength={minLength}
          maxLength={maxLength}
          autoFocus={autoFocus}
          required
          value={value}
          onChange={(e) => setValue(e.target.value)}
          aria-invalid={error ? true : undefined}
          aria-describedby={describedBy}
          className="block h-10 w-full rounded-[var(--radius-control)] border border-control bg-surface pr-12 pl-3 text-base outline-none transition-colors placeholder:text-muted focus:border-accent focus:ring-2 focus:ring-accent-track aria-invalid:border-negative"
        />
        <button
          type="button"
          onClick={() => setShown((v) => !v)}
          aria-label={shown ? t('hide') : t('show')}
          aria-pressed={shown}
          className="absolute inset-y-0 right-0 grid w-12 place-items-center rounded-r-[var(--radius-control)] text-site-muted hover:text-site-text focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-site-navy"
        >
          {shown ? <EyeOffIcon size={20} /> : <EyeIcon size={20} />}
        </button>
      </div>
      {strength ? (
        <>
          <div aria-hidden="true" className="mt-3 grid grid-cols-4 gap-1.5">
            {[1, 2, 3, 4].map((step) => (
              <span key={step} className={`h-1.5 rounded-full ${step <= score ? (score >= 3 ? 'bg-site-green' : 'bg-site-orange') : 'bg-site-line'}`} />
            ))}
          </div>
          <p id={`${id}-rule`} className={`mt-2.5 flex items-center gap-2 text-[13px] ${enough ? 'text-site-green' : 'text-site-muted'}`}>
            <CheckIcon size={15} stroke={2.6} className={enough ? '' : 'opacity-30'} />
            {t('rule', { min: minLength ?? 8, max: maxLength ?? 64 })}
          </p>
        </>
      ) : null}
      {hint ? (
        <p id={`${id}-hint`} className="mt-1.5 text-xs text-muted">
          {hint}
        </p>
      ) : null}
      {error ? (
        <p id={`${id}-error`} className="mt-1.5 text-xs text-negative">
          {error}
        </p>
      ) : null}
    </div>
  );
}

/** 0 đến 4: dài, rất dài, có cả chữ và số, có thêm chữ hoa hoặc ký tự đặc biệt. Chỉ để vẽ thanh gợi ý. */
function scoreOf(password: string): number {
  if (!password) return 0;
  let score = 0;
  if (password.length >= 8) score++;
  if (password.length >= 12) score++;
  if (/[A-Za-z]/.test(password) && /\d/.test(password)) score++;
  if (/[A-Z]/.test(password) || /[^A-Za-z0-9]/.test(password)) score++;
  return Math.min(score, 4);
}
