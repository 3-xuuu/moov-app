'use client';

import { useTranslations } from 'next-intl';
import { useRouter } from 'next/navigation';
import { useId, useState } from 'react';
import { ArrowRightIcon } from './icons';
import { BTN_NAVY, CARD } from './styles';

/**
 * "Có mã khoá học mới?" (V1-01 cột phải). Chỉ chuyển sang màn kích hoạt với mã điền sẵn (`/activate?code=`, cùng đích với
 * link QR): việc kích hoạt, tick Điều khoản và báo lỗi mã nằm một chỗ ở `ActivateScreen`.
 */
export function CodeCard() {
  const t = useTranslations('student.hub');
  const router = useRouter();
  const [code, setCode] = useState('');
  const inputId = useId();
  const hintId = useId();
  const clean = code.replace(/[\s-]/g, '');

  return (
    <section aria-labelledby={`${inputId}-title`} className={`px-6 py-5 ${CARD}`}>
      <h2 id={`${inputId}-title`} className="font-display text-xl font-bold text-site-ink">
        {t('codeTitle')}
      </h2>
      <p id={hintId} className="mt-1 text-[15px] text-site-muted">
        {t('codeHint')}
      </p>
      <form
        className="mt-4 flex gap-3"
        onSubmit={(event) => {
          event.preventDefault();
          if (clean) router.push(`/activate?code=${encodeURIComponent(clean)}`);
        }}
      >
        <label htmlFor={inputId} className="sr-only">
          {t('codeLabel')}
        </label>
        <input
          id={inputId}
          value={code}
          onChange={(event) => setCode(event.target.value)}
          aria-describedby={hintId}
          autoComplete="off"
          autoCapitalize="characters"
          spellCheck={false}
          maxLength={24}
          placeholder="XXXX-XXXX-XXXX-XXXX"
          className="h-12 min-w-0 flex-1 rounded-xl border-2 border-site-lift bg-site-paper-2 px-4 font-display text-base font-semibold tracking-[0.06em] text-site-ink uppercase placeholder:font-normal placeholder:text-site-muted focus:border-site-cyan focus:outline-none"
        />
        <button type="submit" disabled={!clean} className={`${BTN_NAVY} disabled:opacity-50`}>
          {t('codeSubmit')}
          <ArrowRightIcon size={18} stroke={2.5} />
        </button>
      </form>
    </section>
  );
}
