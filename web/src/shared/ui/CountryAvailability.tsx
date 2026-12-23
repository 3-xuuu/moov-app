'use client';

import { useLocale, useTranslations } from 'next-intl';
import { useId, useMemo, useState, useSyncExternalStore } from 'react';
import { COUNTRY_CODES, countryName } from '@/shared/countries';
import { fold } from '@/shared/fold';

const noopSubscribe = () => () => {};

/** Nơi hiện và bán một khoá (api V160). `all` là true thì `countries` bị bỏ qua. */
export type Availability = { all: boolean; countries: string[] };

/** Lựa chọn còn thiếu nước: chưa gửi được. */
export function availabilityIncomplete(value: Availability): boolean {
  return !value.all && value.countries.length === 0;
}

/** "Việt Nam, Singapore" hoặc nhãn "Mọi quốc gia" do người gọi đưa. */
export function availabilityText(value: Availability, locale: string, allLabel: string): string {
  return value.all ? allLabel : value.countries.map((code) => countryName(code, locale)).join(', ');
}

type Props = {
  value: Availability;
  onChange: (next: Availability) => void;
  disabled?: boolean;
};

/**
 * Chọn nước hiện và bán, như chọn nơi phát hành ở cửa hàng ứng dụng: mọi nước, hoặc đánh dấu từng nước có ô tìm. Nước đã chọn hiện thành
 * thẻ bỏ được ngay, không phải cuộn lại danh sách.
 */
export function CountryAvailability({ value, onChange, disabled }: Props) {
  const t = useTranslations('common.availability');
  const locale = useLocale();
  const id = useId();
  const [query, setQuery] = useState('');
  // Tên nước do `Intl.DisplayNames` của môi trường chạy: server và trình duyệt có thể khác nhau, nên lần render đầu chỉ dùng mã nước.
  const ready = useSyncExternalStore(noopSubscribe, () => true, () => false);
  const countries = useMemo(
    () =>
      COUNTRY_CODES.map((code) => ({ code, name: ready ? countryName(code, locale) : code })).sort((a, b) =>
        ready ? a.name.localeCompare(b.name, locale) : a.code.localeCompare(b.code),
      ),
    [locale, ready],
  );
  const needle = fold(query);
  const shown = needle ? countries.filter((c) => fold(c.name).includes(needle) || c.code.toLowerCase() === needle) : countries;

  function toggle(code: string) {
    const next = value.countries.includes(code) ? value.countries.filter((c) => c !== code) : [...value.countries, code].sort();
    onChange({ all: false, countries: next });
  }

  return (
    <fieldset disabled={disabled} aria-describedby={`${id}-hint`} className="min-w-0">
      <legend className="mb-1 text-sm font-medium">{t('legend')}</legend>
      <p id={`${id}-hint`} className="mb-2 text-xs text-muted">
        {t('hint')}
      </p>
      <div className="flex flex-col sm:flex-row sm:gap-5">
        {([true, false] as const).map((all) => (
          <label key={String(all)} className="flex min-h-11 cursor-pointer items-center gap-2 text-sm">
            <input type="radio" name={`${id}-mode`} checked={value.all === all} onChange={() => onChange({ ...value, all })} className="size-4 accent-accent" />
            {all ? t('all') : t('selected')}
          </label>
        ))}
      </div>
      {value.all ? null : (
        <div className="mt-2">
          {value.countries.length > 0 ? (
            <ul className="mb-2 flex flex-wrap gap-2">
              {value.countries.map((code) => {
                const name = ready ? countryName(code, locale) : code;
                return (
                  <li key={code}>
                    <button
                      type="button"
                      onClick={() => toggle(code)}
                      aria-label={t('remove', { name })}
                      className="inline-flex min-h-9 items-center gap-1.5 rounded-full bg-raised px-3 text-sm font-medium transition-colors hover:bg-accent-track focus-visible:outline-2 focus-visible:outline-accent"
                    >
                      {name}
                      <span aria-hidden="true">×</span>
                    </button>
                  </li>
                );
              })}
            </ul>
          ) : (
            <p role="alert" className="mb-2 text-sm text-negative">
              {t('needOne')}
            </p>
          )}
          <input
            type="search"
            value={query}
            onChange={(event) => setQuery(event.target.value)}
            // Enter ở ô tìm không được gửi cả form bên ngoài.
            onKeyDown={(event) => {
              if (event.key === 'Enter') event.preventDefault();
            }}
            aria-label={t('search')}
            placeholder={t('search')}
            autoComplete="off"
            spellCheck={false}
            className="block h-10 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none transition-colors placeholder:text-muted focus:border-accent focus:ring-2 focus:ring-accent-track"
          />
          <ul className="mt-2 max-h-52 overflow-y-auto overscroll-contain rounded-[var(--radius-control)] border border-border">
            {shown.map((country) => (
              <li key={country.code}>
                <label className="flex min-h-10 cursor-pointer items-center gap-2 px-3 text-sm hover:bg-raised">
                  <input type="checkbox" checked={value.countries.includes(country.code)} onChange={() => toggle(country.code)} className="size-4 accent-accent" />
                  {country.name}
                </label>
              </li>
            ))}
          </ul>
          {shown.length === 0 ? <p className="mt-1.5 text-xs text-muted">{t('noMatch')}</p> : null}
        </div>
      )}
    </fieldset>
  );
}
