'use client';

import { useTranslations } from 'next-intl';
import { useId, useState, type InputHTMLAttributes, type ReactNode } from 'react';
import { SegmentedCode } from '../auth/SegmentedCode';
import { FOCUS, KID_INPUT } from '../hub/styles';

/** Ô nhập của các màn đăng nhập bằng tên: cùng kiểu với ô email và ô mã 6 số đang có. */

export const LABEL = 'mb-2 block font-display text-[15px] font-semibold text-site-text-2';
export const TEXT_BUTTON = `min-h-11 touch-manipulation font-display font-semibold text-site-navy underline underline-offset-4 ${FOCUS}`;
export const sixDigits = (raw: string): string => raw.replace(/\D/g, '').slice(0, 6);

export function UsernameField({ value, onChange, invalid, hint, ...input }: { value: string; onChange: (value: string) => void; invalid?: boolean; hint?: ReactNode } & Omit<InputHTMLAttributes<HTMLInputElement>, 'value' | 'onChange' | 'className'>) {
  const t = useTranslations('student.child');
  const id = useId();
  return (
    <div>
      <label htmlFor={id} className={LABEL}>
        {t('username')}
      </label>
      <input
        id={id}
        name="username"
        type="text"
        autoComplete="username"
        autoCapitalize="none"
        autoCorrect="off"
        spellCheck={false}
        // Rộng hơn luật 20 ký tự để tên dán kèm khoảng trắng không bị cắt mất chữ; api chuẩn hoá và kiểm luật.
        maxLength={32}
        required
        value={value}
        onChange={(e) => onChange(e.target.value)}
        aria-invalid={invalid || undefined}
        aria-describedby={hint ? `${id}-hint` : undefined}
        className={KID_INPUT}
        {...input}
      />
      {hint ? (
        <p id={`${id}-hint`} className="mt-2 text-sm text-site-muted">
          {hint}
        </p>
      ) : null}
    </div>
  );
}

/** Mật khẩu 6 số: che bằng dấu chấm, có nút hiện số cho bé kiểm lại (không có ô "nhập lại"). */
export function PasswordField({
  label,
  value,
  onChange,
  autoComplete,
  invalid,
  hint,
  autoFocus,
}: {
  label: string;
  value: string;
  onChange: (value: string) => void;
  autoComplete: 'current-password' | 'new-password';
  invalid?: boolean;
  hint?: string;
  autoFocus?: boolean;
}) {
  const t = useTranslations('student.child');
  const [shown, setShown] = useState(false);
  return (
    <div>
      <SegmentedCode
        label={label}
        hint={hint}
        groups={[1, 1, 1, 1, 1, 1]}
        display={shown ? value : '•'.repeat(value.length)}
        tone={invalid ? 'error' : 'normal'}
        type={shown ? 'text' : 'password'}
        value={value}
        onChange={(e) => onChange(sixDigits(e.target.value))}
        inputMode="numeric"
        autoComplete={autoComplete}
        pattern="[0-9]{6}"
        maxLength={6}
        required
        aria-invalid={invalid || undefined}
        autoFocus={autoFocus}
      />
      <div className="flex justify-end">
        <button type="button" aria-pressed={shown} onClick={() => setShown((v) => !v)} className={`${TEXT_BUTTON} text-[15px]`}>
          {t('showDigits')}
        </button>
      </div>
    </div>
  );
}

/** Ô mã 6 số trong email (OTP). */
export function OtpField({ label, value, onChange, invalid, autoFocus }: { label: string; value: string; onChange: (value: string) => void; invalid?: boolean; autoFocus?: boolean }) {
  return (
    <SegmentedCode
      label={label}
      groups={[1, 1, 1, 1, 1, 1]}
      display={value}
      tone={invalid ? 'error' : 'normal'}
      name="code"
      value={value}
      onChange={(e) => onChange(sixDigits(e.target.value))}
      inputMode="numeric"
      autoComplete="one-time-code"
      pattern="[0-9]{6}"
      maxLength={6}
      required
      aria-invalid={invalid || undefined}
      autoFocus={autoFocus}
    />
  );
}
