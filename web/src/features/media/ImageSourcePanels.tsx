'use client';

/* eslint-disable @next/next/no-img-element -- ảnh xem trước từ URL ký hay từ Pixabay, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useLocale, useTranslations } from 'next-intl';
import { useEffect, useRef, useState, type FormEvent } from 'react';
import { viOrEn } from '@/i18n/config';
import { Button } from '@/shared/ui/Button';
import { SearchIcon } from '@/shared/ui/icons';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { SHARED_PAGE_SIZE, useImportImage, useSharedImages, useStockImages, type Media, type StockHit } from './stockQueries';

const CARD_GRID = 'grid gap-3 [grid-template-columns:repeat(auto-fill,minmax(150px,1fr))]';
const SEARCH_DELAY_MS = 300;
const SEARCH_MAX = 100;
/** Khớp api (`PixabayStockPhotos.PER_PAGE`, `MediaController` kẹp trang tối đa 20): Pixabay chỉ trả tối đa 500 kết quả, nên không vẽ trang không có thật. */
const STOCK_PAGE_SIZE = 24;
const STOCK_MAX_PAGE = 20;

/**
 * Kho ảnh chung của Moov (C3): ảnh do Moov chia sẻ, tìm theo tên và thẻ. "Dùng ảnh này" CHÉP ảnh vào thư viện của trung tâm (file riêng, tính dung lượng của trung tâm) rồi gọi `onImported`
 * với ảnh vừa nhập; ảnh đã nhập từ trước thì dùng lại bản cũ (không tốn thêm). Chưa có frame Figma (plan mục 4.7).
 */
export function SharedImagesPanel({ onImported }: { onImported: (media: Media) => void }) {
  const t = useTranslations('centerAdmin.imageSources');
  const errorText = useErrorMessage();
  const [typed, setTyped] = useState('');
  const [search, setSearch] = useState('');
  const [page, setPage] = useState(0);
  const timer = useRef<ReturnType<typeof setTimeout> | null>(null);
  useEffect(
    () => () => {
      if (timer.current) clearTimeout(timer.current);
    },
    [],
  );
  const shared = useSharedImages(search, page);
  const pick = useImportImage('shared');
  const items = shared.data?.items ?? [];
  const total = shared.data?.total ?? 0;

  function onSearch(value: string) {
    setTyped(value);
    if (timer.current) clearTimeout(timer.current);
    const next = value.trim();
    // Xoá trắng ô là bỏ lọc ngay; còn lại chờ ngừng gõ.
    if (next === '') {
      setSearch('');
      setPage(0);
      return;
    }
    timer.current = setTimeout(() => {
      setSearch(next);
      setPage(0);
    }, SEARCH_DELAY_MS);
  }

  return (
    <div className="flex flex-col gap-4">
      <SearchBox label={t('searchShared')} placeholder={t('searchSharedPlaceholder')} value={typed} onChange={onSearch} />
      {pick.isError ? <Notice tone="error">{errorText(pick.error)}</Notice> : null}
      {shared.isError ? <Notice tone="error">{errorText(shared.error)}</Notice> : null}
      {shared.isPending ? <p className="text-sm text-muted">…</p> : null}
      {shared.isSuccess && items.length === 0 ? <p className="rounded-[var(--radius-card)] border border-dashed border-control px-4 py-3 text-sm text-muted">{search ? t('sharedNoMatch', { q: search }) : t('sharedEmpty')}</p> : null}
      {items.length > 0 ? (
        <ul className={CARD_GRID}>
          {items.map((item) => (
            <li key={item.id} className="flex min-w-0 flex-col overflow-hidden rounded-[var(--radius-card)] border border-border bg-surface">
              <img src={item.url} alt={item.title ?? ''} width={150} height={100} loading="lazy" className="h-[100px] w-full bg-raised object-contain p-1.5" />
              <div className="flex min-w-0 flex-1 flex-col gap-1 p-2.5">
                <p className="truncate text-[13px] font-semibold" title={item.title}>{item.title}</p>
                {(item.tags ?? []).length > 0 ? <p className="truncate text-xs text-muted">{(item.tags ?? []).join(', ')}</p> : null}
                <Button
                  className="mt-1 h-10"
                  variant={item.imported ? 'secondary' : 'primary'}
                  pending={pick.isPending && pick.variables === item.id}
                  disabled={pick.isPending}
                  aria-label={t('useNamed', { title: item.title ?? '' })}
                  onClick={() => pick.mutate(item.id ?? '', { onSuccess: onImported })}
                >
                  {item.imported ? t('useAgain') : t('use')}
                </Button>
              </div>
            </li>
          ))}
        </ul>
      ) : null}
      <Pager page={page} size={SHARED_PAGE_SIZE} total={total} onPage={setPage} />
    </div>
  );
}

/**
 * Pixabay (C3): tìm ảnh miễn phí, chỉ hỏi khi bấm Tìm (mỗi lần tính vào hạn mức mỗi giờ). "Dùng ảnh này" bảo server TẢI ảnh về thư viện của trung tâm (người dùng không đưa URL), rồi
 * gọi `onImported`. Ghi "Ảnh từ Pixabay" theo điều khoản của Pixabay. Ảnh xem trước nạp từ cdn.pixabay.com (CSP chỉ cho khu `/admin`).
 */
export function StockImagesPanel({ onImported }: { onImported: (media: Media) => void }) {
  const t = useTranslations('centerAdmin.imageSources');
  const errorText = useErrorMessage();
  const locale = useLocale();
  const [typed, setTyped] = useState('');
  const [query, setQuery] = useState('');
  const [page, setPage] = useState(1);
  const stock = useStockImages(query, viOrEn(locale), page);
  const pick = useImportImage('stock');
  const hits: StockHit[] = stock.data?.hits ?? [];

  function submit(event: FormEvent) {
    event.preventDefault();
    const next = typed.trim();
    if (next === '') return;
    setQuery(next);
    setPage(1);
  }

  return (
    <div className="flex flex-col gap-4">
      <form onSubmit={submit} role="search" className="flex flex-wrap items-center gap-2">
        <SearchBox label={t('searchStock')} placeholder={t('searchStockPlaceholder')} value={typed} onChange={setTyped} className="min-w-0 flex-1" />
        <Button type="submit" variant="primary" pending={stock.isFetching && query !== ''} disabled={typed.trim() === ''}>
          {t('search')}
        </Button>
      </form>
      <p className="text-xs text-muted">{t('stockHint')}</p>
      {pick.isError ? <Notice tone="error">{errorText(pick.error)}</Notice> : null}
      {stock.isError ? <Notice tone="error">{errorText(stock.error)}</Notice> : null}
      {stock.isPending ? <p className="text-sm text-muted">…</p> : null}
      {query === '' && hits.length > 0 ? <p className="text-sm text-muted">{t('stockPopular')}</p> : null}
      {stock.isSuccess && hits.length === 0 ? (
        <p className="rounded-[var(--radius-card)] border border-dashed border-control px-4 py-3 text-sm text-muted">{query === '' ? t('stockEmpty') : t('stockNoMatch', { q: query })}</p>
      ) : null}
      {hits.length > 0 ? (
        <ul className={CARD_GRID}>
          {hits.map((hit) => (
            <li key={hit.id} className="flex min-w-0 flex-col overflow-hidden rounded-[var(--radius-card)] border border-border bg-surface">
              <img src={hit.preview} alt={hit.tags ?? ''} width={150} height={100} loading="lazy" referrerPolicy="no-referrer" className="h-[100px] w-full bg-raised object-contain p-1.5" />
              <div className="flex min-w-0 flex-1 flex-col gap-1 p-2.5">
                <p className="truncate text-xs text-muted" title={hit.tags}>{hit.tags}</p>
                <a href={hit.pageUrl} target="_blank" rel="noopener noreferrer" className="truncate text-xs text-accent-ink hover:underline">
                  {t('byUser', { user: hit.user ?? '' })}
                </a>
                <Button
                  className="mt-1 h-10"
                  variant={hit.imported ? 'secondary' : 'primary'}
                  pending={pick.isPending && pick.variables === hit.id}
                  disabled={pick.isPending}
                  aria-label={t('useNamed', { title: hit.tags ?? '' })}
                  onClick={() => pick.mutate(hit.id ?? 0, { onSuccess: onImported })}
                >
                  {hit.imported ? t('useAgain') : t('use')}
                </Button>
              </div>
            </li>
          ))}
        </ul>
      ) : null}
      {hits.length > 0 ? (
        <div className="flex items-center justify-between gap-3">
          <span className="text-xs text-muted">{t('poweredBy')}</span>
          <Pager page={page - 1} size={STOCK_PAGE_SIZE} total={Math.min(stock.data?.total ?? 0, STOCK_MAX_PAGE * STOCK_PAGE_SIZE)} onPage={(p) => setPage(p + 1)} />
        </div>
      ) : null}
    </div>
  );
}

function SearchBox({ label, placeholder, value, onChange, className = '' }: { label: string; placeholder: string; value: string; onChange: (value: string) => void; className?: string }) {
  return (
    <label className={`relative block w-full sm:w-[320px] ${className}`}>
      <span className="sr-only">{label}</span>
      <span aria-hidden="true" className="pointer-events-none absolute top-1/2 left-3 -translate-y-1/2 text-muted">
        <SearchIcon />
      </span>
      <input
        type="search"
        value={value}
        maxLength={SEARCH_MAX}
        placeholder={placeholder}
        onChange={(event) => onChange(event.target.value)}
        className="block h-10 w-full rounded-[var(--radius-control)] border border-control bg-surface pr-3 pl-9 text-base outline-none transition-colors placeholder:text-muted focus:border-accent focus:ring-2 focus:ring-accent-track"
      />
    </label>
  );
}

/** Trang trước, trang sau (page từ 0). Ẩn khi chỉ có một trang. */
function Pager({ page, size, total, onPage }: { page: number; size: number; total: number; onPage: (page: number) => void }) {
  const t = useTranslations('centerAdmin.imageSources');
  const pages = Math.ceil(total / size);
  if (pages <= 1) return null;
  return (
    <div className="flex items-center gap-2" role="group" aria-label={t('pager')}>
      <Button disabled={page <= 0} onClick={() => onPage(page - 1)}>
        {t('prev')}
      </Button>
      <span className="num text-sm text-muted">{t('pageOf', { page: page + 1, pages })}</span>
      <Button disabled={page + 1 >= pages} onClick={() => onPage(page + 1)}>
        {t('next')}
      </Button>
    </div>
  );
}
