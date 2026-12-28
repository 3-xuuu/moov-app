'use client';

import { useTranslations } from 'next-intl';
import { useId } from 'react';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

export interface Target {
  id: string;
  label: string;
}

/**
 * Chọn đối tượng của mã (trung tâm hay sản phẩm). Không chọn gì là áp cho tất cả. Mục đã chọn hiện thành nút bỏ chọn ở trên, nên vẫn thấy khi ô tìm đã đổi.
 */
export function TargetPicker({
  legend,
  options,
  selected,
  onChange,
  searchLabel,
  search,
  onSearch,
  loading,
  error,
  retrying,
  onRetry,
}: {
  legend: string;
  options: Target[];
  selected: Target[];
  onChange: (next: Target[]) => void;
  /** Có ô tìm khi danh sách lớn (trung tâm). */
  searchLabel?: string;
  search?: string;
  onSearch?: (value: string) => void;
  loading: boolean;
  /** Danh sách tải lỗi: hiện lỗi và nút thử lại, KHÔNG được hiện như "không có mục nào" (người tạo sẽ tưởng áp cho tất cả là ý mình). */
  error: unknown;
  retrying: boolean;
  onRetry: () => void;
}) {
  const t = useTranslations('promo.form');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const searchId = useId();
  const chosen = new Set(selected.map((s) => s.id));
  return (
    <fieldset className="min-w-0">
      <legend className="mb-1 text-sm font-medium">{legend}</legend>
      <p className="mb-2 text-xs text-muted">{t('targetsHint')}</p>
      {selected.length > 0 ? (
        <ul className="mb-2 flex flex-wrap gap-2">
          {selected.map((s) => (
            <li key={s.id} className="max-w-full">
              <button
                type="button"
                aria-label={t('removeTarget', { name: s.label })}
                onClick={() => onChange(selected.filter((x) => x.id !== s.id))}
                className="inline-flex min-h-11 max-w-full items-center gap-2 rounded-full bg-accent-soft px-3 text-sm text-accent-ink"
              >
                <span className="truncate">{s.label}</span>
                <span aria-hidden="true">×</span>
              </button>
            </li>
          ))}
        </ul>
      ) : null}
      {onSearch ? (
        <>
          <label htmlFor={searchId} className="sr-only">
            {searchLabel}
          </label>
          <input
            id={searchId}
            type="search"
            value={search}
            placeholder={searchLabel}
            onChange={(e) => onSearch(e.target.value)}
            // Enter trong ô tìm không được gửi cả biểu mẫu.
            onKeyDown={(e) => {
              if (e.key === 'Enter') e.preventDefault();
            }}
            className="mb-2 block h-11 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none focus:border-accent focus:ring-2 focus:ring-accent-track"
          />
        </>
      ) : null}
      {error ? (
        <div className="flex flex-col items-start gap-2">
          <Notice tone="error">{errorText(error)}</Notice>
          <Button pending={retrying} onClick={onRetry}>
            {tCommon('retry')}
          </Button>
        </div>
      ) : loading ? (
        <p role="status" className="text-sm text-muted">
          {tCommon('loading')}
        </p>
      ) : options.length === 0 ? (
        <p className="text-sm text-muted">{t('noTargets')}</p>
      ) : (
        <ul className="max-h-48 overflow-y-auto rounded-[var(--radius-control)] border border-control">
          {options.map((o) => (
            <li key={o.id}>
              <label className="flex min-h-11 items-center gap-3 px-3 text-sm hover:bg-raised">
                <input
                  type="checkbox"
                  className="size-4 flex-none accent-[var(--primary)]"
                  checked={chosen.has(o.id)}
                  onChange={(e) => onChange(e.target.checked ? [...selected, o] : selected.filter((x) => x.id !== o.id))}
                />
                <span className="min-w-0 break-words">{o.label}</span>
              </label>
            </li>
          ))}
        </ul>
      )}
    </fieldset>
  );
}
