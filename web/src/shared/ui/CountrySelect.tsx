'use client';

import { useLocale, useTranslations } from 'next-intl';
import { useId, useMemo, useState, useSyncExternalStore, type ReactNode } from 'react';
import { COUNTRY_CODES, countryName } from '@/shared/countries';

const noopSubscribe = () => () => {};

type Props = {
  label: string;
  /** Mã ISO 3166-1 alpha-2, hoặc chuỗi rỗng khi chưa chọn. */
  value: string;
  onChange: (code: string) => void;
  hint?: ReactNode;
  name?: string;
  required?: boolean;
  disabled?: boolean;
  className?: string;
};

/** Bỏ dấu, chữ thường: "nhat" tìm ra "Nhật Bản", "dai han" ra "Hàn Quốc"... */
function fold(text: string): string {
  return text
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .replace(/[đĐ]/g, 'd')
    .toLowerCase()
    .trim();
}

/**
 * Chọn quốc gia (C1): tên nước theo ngôn ngữ đang xem (`Intl.DisplayNames`), có ô tìm. Dùng `<select>` gốc cho danh sách (bàn phím, đọc
 * màn hình và điện thoại đều có sẵn); ô tìm lọc danh sách và chọn luôn kết quả đầu, nên gõ vài chữ rồi đi tiếp là đủ.
 */
export function CountrySelect({ label, value, onChange, hint, name, required, disabled, className = '' }: Props) {
  const t = useTranslations('common.country');
  const locale = useLocale();
  const id = useId();
  const [query, setQuery] = useState('');
  // Tên nước do `Intl.DisplayNames` của môi trường chạy: Node ở server và trình duyệt có dữ liệu ICU khác nhau, nên lần render đầu (server và
  // hydrate) chỉ dùng mã nước cho cả hai giống hệt (hộp chọn đang đóng, người dùng không thấy), rồi trình duyệt dựng tên đầy đủ.
  const ready = useSyncExternalStore(noopSubscribe, () => true, () => false);

  const countries = useMemo(
    () =>
      COUNTRY_CODES.map((code) => ({ code, name: ready ? countryName(code, locale) : code })).sort((a, b) =>
        ready ? a.name.localeCompare(b.name, locale) : a.code.localeCompare(b.code),
      ),
    [locale, ready],
  );
  const shown = useMemo(() => {
    const q = fold(query);
    if (!q) return countries;
    return countries.filter((c) => fold(c.name).includes(q) || c.code.toLowerCase() === q);
  }, [countries, query]);
  // Nước đang chọn luôn có trong danh sách, kể cả khi bộ lọc không khớp nó.
  const selected = value ? countries.find((c) => c.code === value) : undefined;
  const options = selected && !shown.includes(selected) ? [selected, ...shown] : shown;

  return (
    <div className={className}>
      <label htmlFor={`${id}-select`} className="mb-2 block text-sm font-medium">
        {label}
      </label>
      <div className="flex flex-col gap-2 sm:flex-row">
        <input
          type="search"
          value={query}
          disabled={disabled}
          onChange={(event) => setQuery(event.target.value)}
          aria-label={t('search')}
          placeholder={t('search')}
          autoComplete="off"
          spellCheck={false}
          className="block h-10 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none transition-colors placeholder:text-muted focus:border-accent focus:ring-2 focus:ring-accent-track sm:max-w-[40%]"
        />
        <select
          id={`${id}-select`}
          name={name}
          value={value}
          required={required}
          disabled={disabled}
          onChange={(event) => onChange(event.target.value)}
          aria-describedby={hint ? `${id}-hint` : undefined}
          className="block h-10 w-full min-w-0 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none transition-colors focus:border-accent focus:ring-2 focus:ring-accent-track"
        >
          <option value="" disabled>
            {t('placeholder')}
          </option>
          {options.map((country) => (
            <option key={country.code} value={country.code}>
              {country.name}
            </option>
          ))}
        </select>
      </div>
      {query && shown.length === 0 ? <p className="mt-1.5 text-xs text-muted">{t('noMatch')}</p> : null}
      {hint ? (
        <p id={`${id}-hint`} className="mt-1.5 text-xs text-muted">
          {hint}
        </p>
      ) : null}
    </div>
  );
}
