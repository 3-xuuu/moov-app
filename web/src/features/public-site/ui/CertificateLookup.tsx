'use client';

import { useTranslations } from 'next-intl';
import { useRouter } from 'next/navigation';
import { useState, type FormEvent } from 'react';
import { BTN_ORANGE, FOCUS } from './styles';

/** Ô nhập mã chứng chỉ (K6): chuẩn hoá chữ hoa, bỏ khoảng trắng, rồi sang `/verify/<mã>` (mã đẹp để chia sẻ và để QR trỏ tới). */
export function CertificateLookup({ initial }: { initial: string }) {
  const t = useTranslations('site.verify');
  const router = useRouter();
  const [code, setCode] = useState(initial);

  function submit(event: FormEvent) {
    event.preventDefault();
    let clean = code.replace(/[\s-]+/g, '').toUpperCase();
    // Gõ liền không gạch (MPABCD...) vẫn đúng: dựng lại dạng MP-XXXX-XXXX-XXXX.
    if (/^MP[A-Z0-9]{12}$/.test(clean)) clean = `MP-${clean.slice(2, 6)}-${clean.slice(6, 10)}-${clean.slice(10, 14)}`;
    if (clean) router.push(`/verify/${encodeURIComponent(clean)}`);
  }

  return (
    <form onSubmit={submit} className="flex flex-col gap-3 sm:flex-row sm:items-end">
      <label className="flex-1">
        <span className="mb-1.5 block text-sm font-semibold text-site-ink">{t('codeLabel')}</span>
        <input
          value={code}
          onChange={(e) => setCode(e.target.value)}
          placeholder="MP-XXXX-XXXX-XXXX"
          autoCapitalize="characters"
          autoComplete="off"
          spellCheck={false}
          maxLength={20}
          className={`num h-14 w-full rounded-2xl border-2 border-site-lift bg-site-paper-2 px-4 text-lg text-site-ink focus:border-site-cyan focus:bg-white focus:outline-none ${FOCUS}`}
        />
      </label>
      <button type="submit" className={`${BTN_ORANGE} sm:w-auto`}>{t('check')}</button>
    </form>
  );
}
