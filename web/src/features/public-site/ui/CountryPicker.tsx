'use client';

import { useRouter } from 'next/navigation';
import { useEffect, useSyncExternalStore } from 'react';
import { COUNTRY_CODES, countryName, guessCountry } from '@/shared/countries';
import { COUNTRY_COOKIE, rememberCountry } from '../countryCookie';
import { ChevronIcon } from './icons';

const noopSubscribe = () => () => {};

/**
 * Ô "nước của bạn" trên trang tìm khoá. Lần đầu (chưa nhớ gì) đoán theo múi giờ của trình duyệt, khác với nước server đã dùng thì tải lại dữ
 * liệu. Đổi nước thì nhớ và mở lại trang với `?country=`. Không có JavaScript thì ô nằm trong form tìm, gửi cùng nút Tìm.
 */
export function CountryPicker({ value, locale, label, placeholder, className }: { value: string; locale: string; label: string; placeholder: string; className: string }) {
  const router = useRouter();
  // Tên nước ở Node và trình duyệt có thể khác nhau (dữ liệu ICU): lần render đầu dùng mã nước cho giống hệt server.
  const ready = useSyncExternalStore(noopSubscribe, () => true, () => false);

  useEffect(() => {
    if (document.cookie.split('; ').some((part) => part.startsWith(`${COUNTRY_COOKIE}=`))) return;
    // Link chia sẻ có `?country=` là của người gửi, không phải lựa chọn của người xem: không nhớ.
    const fromUrl = new URLSearchParams(window.location.search).get('country')?.toUpperCase();
    if (fromUrl && COUNTRY_CODES.includes(fromUrl)) return;
    const guess = guessCountry(Intl.DateTimeFormat().resolvedOptions().timeZone, navigator.languages);
    if (!guess) return;
    rememberCountry(guess);
    if (guess !== value) router.refresh();
  }, [router, value]);

  function pick(code: string) {
    rememberCountry(code);
    const url = new URL(window.location.href);
    url.searchParams.set('country', code);
    url.searchParams.delete('page');
    router.push(`${url.pathname}${url.search}`, { scroll: false });
  }

  const options = COUNTRY_CODES.map((code) => ({ code, name: ready ? countryName(code, locale) : code })).sort((a, b) =>
    ready ? a.name.localeCompare(b.name, locale) : a.code.localeCompare(b.code),
  );

  return (
    <label className="relative block min-w-0">
      <span className="sr-only">{label}</span>
      {/* key: nước đổi từ ngoài (đoán xong tải lại) thì ô chọn theo, không giữ giá trị cũ. */}
      <select key={value} name="country" defaultValue={value} onChange={(event) => pick(event.target.value)} className={className}>
        <option value="" disabled>
          {placeholder}
        </option>
        {options.map((country) => (
          <option key={country.code} value={country.code}>
            {country.name}
          </option>
        ))}
      </select>
      <ChevronIcon dir="right" size={18} stroke={2.4} className="pointer-events-none absolute top-1/2 right-4 -translate-y-1/2 rotate-90 text-site-muted" />
    </label>
  );
}
