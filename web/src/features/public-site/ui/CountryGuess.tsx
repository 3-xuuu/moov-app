'use client';

import { useRouter } from 'next/navigation';
import { useEffect } from 'react';
import { COUNTRY_CODES, guessCountry } from '@/shared/countries';
import { COUNTRY_COOKIE, rememberCountry } from '../countryCookie';

/** Lần đầu (chưa nhớ gì) đoán nước theo múi giờ của trình duyệt, khác với nước server đã dùng thì tải lại dữ liệu. */
export function useCountryGuess(value: string) {
  const router = useRouter();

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
}

/** Cho trang không có ô chọn nước: server đoán theo ngôn ngữ máy (máy tiếng Anh ở Việt Nam ra Mỹ) nên vẫn phải đoán lại. */
export function CountryGuess({ value }: { value: string }) {
  useCountryGuess(value);
  return null;
}
