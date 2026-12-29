'use client';

import { keepPreviousData, useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import { useEffect, useRef, useState, type ChangeEvent } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { LoadError } from '@/shared/ui/LoadError';
import { LockIcon, MusicIcon, SearchIcon, UploadIcon } from '@/shared/ui/icons';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { formatBytes } from '@/shared/formatBytes';
import { FormDialog } from '@/shared/ui/FormDialog';
import { TextField } from '@/shared/ui/TextField';
import { StockImagesPanel } from '@/features/media/ImageSourcePanels';
import { useAdminSession } from './AdminContext';

type MediaPage = components['schemas']['PageResponseMediaView'];
type Media = components['schemas']['MediaView'];
type Usage = components['schemas']['Usage'];
type Filter = 'ALL' | 'IMAGE' | 'AUDIO' | 'VIDEO';
/** Hai tab: ảnh của trung tâm, kho ảnh (Pixabay) ẩn khi api tắt. */
type Tab = 'own' | 'stock';

/** Kho ảnh chung của Moov đã ẩn: giữ API/dữ liệu cũ, không chia sẻ thêm. */
const SHOW_SHARED_LIBRARY = false;
const PAGE_SIZE = 24;
const SEARCH_DELAY_MS = 300;
const SEARCH_MAX = 100;
const URL_REFRESH_MS = 50 * 60 * 1000;
const FILTERS: Filter[] = ['ALL', 'IMAGE', 'AUDIO', 'VIDEO'];
// Chỉ để hộp chọn file lọc sẵn; server mới là nơi quyết định loại file (đọc nội dung, không tin đuôi hay MIME).
const ACCEPT = 'image/png,image/jpeg,image/webp,audio/mpeg,audio/mp4,audio/wav,audio/x-wav,video/mp4,video/webm,.mp3,.m4a,.wav,.mp4,.m4v,.webm';
const MEDIA_KEY = ['admin', 'media'] as const;
const USAGE_KEY = ['admin', 'media', 'usage'] as const;

/** Thư viện ảnh và audio của trung tâm (plan mục 4.8): tải lên, xem, nghe thử, xoá, dung lượng đã dùng. */
export function MediaScreen() {
  const t = useTranslations('centerAdmin.media');
  const tCommon = useTranslations('common');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const input = useRef<HTMLInputElement>(null);
  const heading = useRef<HTMLHeadingElement>(null);
  const [tab, setTab] = useState<Tab>('own');
  const [filter, setFilter] = useState<Filter>('ALL');
  // Ô tìm: `typed` là chữ đang gõ, `search` là chữ đã chốt để hỏi api (chờ ngừng gõ, không hỏi từng phím).
  const [typed, setTyped] = useState('');
  const [search, setSearch] = useState('');
  const searchTimer = useRef<ReturnType<typeof setTimeout> | null>(null);
  useEffect(
    () => () => {
      if (searchTimer.current) clearTimeout(searchTimer.current);
    },
    [],
  );
  const [notice, setNotice] = useState<string | null>(null);
  // Câu kiểm tại chỗ chỉ có `message`; lỗi của api có `error` (và `message` khi cần nói file nào).
  const [problem, setProblem] = useState<{ message?: string; error?: unknown } | null>(null);
  const [uploading, setUploading] = useState<string | null>(null);

  const usage = useQuery({ queryKey: USAGE_KEY, queryFn: () => api.get<Usage>('/api/admin/media/usage') });
  // Kho ảnh chung của Moov đã ẩn; chỉ còn ảnh của trung tâm và kho ảnh Pixabay.
  const tabs: Tab[] = ['own', ...(usage.data?.stockAvailable ? (['stock'] as const) : [])];
  const list = useInfiniteQuery({
    // Khoá riêng theo bộ lọc: mỗi bộ lọc là một danh sách khác.
    queryKey: [...MEDIA_KEY, 'list', filter, search],
    queryFn: ({ pageParam }) => api.get<MediaPage>('/api/admin/media', { page: pageParam, size: PAGE_SIZE, kind: filter === 'ALL' ? undefined : filter, q: search || undefined }),
    initialPageParam: 0,
    // Giữ lưới cũ trong lúc tìm hoặc đổi bộ lọc: không thì mỗi lần gõ lưới biến mất rồi hiện lại, mất cả chỗ cuộn.
    placeholderData: keepPreviousData,
    getNextPageParam: (last) => ((last.page ?? 0) + 1) * PAGE_SIZE < (last.total ?? 0) ? (last.page ?? 0) + 1 : undefined,
    // URL ký của ảnh và audio chỉ sống 1 giờ (plan mục 4.8): tab mở lâu hơn sẽ gặp 404 khi cuộn tới ảnh hoặc bấm nghe.
    // Tải lại danh sách (có URL mới) khi quay lại tab, và định kỳ 50 phút khi tab đang mở.
    refetchOnWindowFocus: true,
    refetchInterval: URL_REFRESH_MS,
  });
  const rows: Media[] = list.data?.pages.flatMap((page) => page.items ?? []) ?? [];
  const total = list.data?.pages[0]?.total ?? 0;

  const remove = useMutation({
    mutationFn: (id: string) => api.del<void>(`/api/admin/media/${id}`),
    onSuccess: () => {
      setNotice(t('deleted'));
      setProblem(null);
      void queryClient.invalidateQueries({ queryKey: MEDIA_KEY });
      // Thẻ vừa xoá mang theo nút đang giữ focus: đưa focus về tiêu đề để người dùng bàn phím không bị rơi ra đầu trang.
      heading.current?.focus();
    },
    onError: (error) => setProblem({ error }),
  });

  const size = (bytes: number | undefined) => formatBytes(format, bytes);

  function onImported(media: Media) {
    setTab('own');
    setProblem(null);
    setNotice(media.source === 'PIXABAY' ? t('importedPixabay') : t('importedShared'));
  }

  /** Báo sớm file chắc chắn bị từ chối, để không tải 20MB lên rồi mới biết. Server vẫn kiểm tra lại tất cả. */
  function precheck(file: File): string | null {
    const limits = usage.data;
    if (!limits) return null;
    const isImage = file.type.startsWith('image/');
    const isAudio = file.type.startsWith('audio/') || /\.(mp3|m4a|wav)$/i.test(file.name);
    const isVideo = file.type.startsWith('video/') || /\.(mp4|m4v|webm)$/i.test(file.name);
    if (!isImage && !isAudio && !isVideo) return t('unsupportedType', { name: file.name });
    const max = isImage ? limits.maxImageBytes : isAudio ? limits.maxAudioBytes : limits.maxVideoBytes;
    if (max !== undefined && file.size > max) return t(isImage ? 'tooLargeImage' : isAudio ? 'tooLargeAudio' : 'tooLargeVideo', { name: file.name, max: size(max) });
    return null;
  }

  // Tải lần lượt từng file, không song song: mỗi file ghi tới 20MB lên một VM 1 vCPU, và dừng ở lỗi đầu tiên để người dùng
  // thấy ngay file nào hỏng (thường là hết chỗ, lúc đó các file sau cũng hỏng).
  async function onPick(event: ChangeEvent<HTMLInputElement>) {
    const files = Array.from(event.target.files ?? []);
    event.target.value = '';
    setNotice(null);
    setProblem(null);
    let done = 0;
    for (const file of files) {
      const early = precheck(file);
      if (early) {
        setProblem({ message: early });
        break;
      }
      setUploading(file.name);
      try {
        const form = new FormData();
        form.append('file', file);
        await api.postForm<Media>('/api/admin/media', form);
        done += 1;
      } catch (error) {
        setProblem({ error, message: t('failedFile', { name: file.name, reason: errorText(error) }) });
        break;
      }
    }
    setUploading(null);
    if (done > 0) setNotice(t('uploaded', { count: done }));
    void queryClient.invalidateQueries({ queryKey: MEDIA_KEY });
  }

  const used = usage.data?.usedBytes ?? 0;
  const quota = usage.data?.quotaBytes ?? 0;
  const percent = quota > 0 ? Math.min(100, Math.round((used / quota) * 100)) : 0;

  function onSearch(value: string) {
    setTyped(value);
    if (searchTimer.current) clearTimeout(searchTimer.current);
    // Xoá trắng ô là bỏ lọc ngay, không chờ: chờ thì danh sách vẫn kết quả của chữ cũ thêm một nhịp.
    if (value.trim() === '') {
      setSearch('');
      return;
    }
    searchTimer.current = setTimeout(() => setSearch(value.trim()), SEARCH_DELAY_MS);
  }

  return (
    <div>
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div className="min-w-0">
          <h1 ref={heading} tabIndex={-1} className="text-2xl leading-8 font-semibold tracking-[-0.01em] outline-none">{t('title')}</h1>
          <p className="mt-1 max-w-[720px] text-sm text-muted">
            {usage.data ? t('subtitle', { image: size(usage.data.maxImageBytes), audio: size(usage.data.maxAudioBytes), video: size(usage.data.maxVideoBytes) }) : t('subtitleShort')}
          </p>
        </div>
        <div>
          <input ref={input} type="file" multiple accept={ACCEPT} className="sr-only" tabIndex={-1} aria-hidden="true" onChange={onPick} />
          <Button variant="primary" pending={uploading !== null} onClick={() => input.current?.click()}>
            <UploadIcon />
            {t('upload')}
          </Button>
        </div>
      </div>

      <div className="mt-6 flex flex-col gap-4">
        {uploading ? <Notice>{t('uploading', { name: uploading })}</Notice> : null}
        {notice ? <Notice tone="success">{notice}</Notice> : null}
        {problem === null ? null : problem.error === undefined ? <Notice tone="error">{problem.message}</Notice> : <ErrorNotice error={problem.error} message={problem.message} />}

        {/* Kho ảnh (Pixabay). Nhập xong thì ảnh đã nằm trong thư viện của trung tâm: về tab "Của trung tâm" kèm thông báo. */}
        <div role="group" aria-label={t('sourceTabs')} className="inline-flex self-start rounded-[var(--radius-control)] bg-raised p-1">
          {tabs.map((value) => (
            <button
              key={value}
              type="button"
              aria-pressed={tab === value}
              onClick={() => setTab(value)}
              className={`h-9 rounded-[6px] px-3.5 text-sm font-medium transition-colors focus-visible:outline-2 focus-visible:outline-accent ${tab === value ? 'bg-surface text-ink shadow-sm' : 'text-muted hover:text-ink'}`}
            >
              {t(`tab.${value}`)}
            </button>
          ))}
        </div>

        {tab === 'stock' ? <StockImagesPanel onImported={onImported} /> : null}

        {tab !== 'own' ? null : (<>
        <div className="flex flex-wrap items-center gap-x-4 gap-y-3">
          <div role="group" aria-label={t('filterLabel')} className="inline-flex rounded-[var(--radius-control)] bg-raised p-1">
            {FILTERS.map((value) => (
              <button
                key={value}
                type="button"
                aria-pressed={filter === value}
                onClick={() => setFilter(value)}
                className={`h-9 rounded-[6px] px-3.5 text-sm font-medium transition-colors focus-visible:outline-2 focus-visible:outline-accent ${filter === value ? 'bg-surface text-ink shadow-sm' : 'text-muted hover:text-ink'}`}
              >
                {t(`filter${value === 'ALL' ? 'All' : value === 'IMAGE' ? 'Image' : value === 'AUDIO' ? 'Audio' : 'Video'}`)}
              </button>
            ))}
          </div>
          <label className="relative block w-full sm:w-[280px]">
            <span className="sr-only">{t('searchLabel')}</span>
            <span aria-hidden="true" className="pointer-events-none absolute top-1/2 left-3 -translate-y-1/2 text-muted">
              <SearchIcon />
            </span>
            <input
              type="search"
              value={typed}
              maxLength={SEARCH_MAX}
              placeholder={t('searchPlaceholder')}
              onChange={(event) => onSearch(event.target.value)}
              className="block h-10 w-full rounded-[var(--radius-control)] border border-control bg-surface pr-3 pl-9 text-base outline-none transition-colors placeholder:text-muted focus:border-accent focus:ring-2 focus:ring-accent-track"
            />
          </label>
          {usage.data ? (
            <div className="w-full sm:ml-auto sm:w-[260px]">
              <div className="num flex items-baseline justify-between text-sm">
                <span id="media-usage-label" className="sr-only">{t('usageLabel')}</span>
                <span className="font-medium">{t('usage', { used: size(used), quota: size(quota) })}</span>
                <span className="text-muted">{percent}%</span>
              </div>
              <div
                role="meter"
                aria-labelledby="media-usage-label"
                aria-valuemin={0}
                aria-valuemax={quota}
                aria-valuenow={Math.min(used, quota)}
                className="mt-1.5 h-1.5 overflow-hidden rounded-full bg-accent-track"
              >
                <div className="h-full bg-accent" style={{ width: `${percent}%` }} />
              </div>
            </div>
          ) : null}
        </div>

        {list.isPending ? (
          <p className="text-sm text-muted">{tCommon('loading')}</p>
        ) : list.isError ? (
          <LoadError error={list.error} onRetry={() => list.refetch()} />
        ) : rows.length === 0 ? (
          <p className="rounded-[var(--radius-card)] border border-dashed border-control px-4 py-3 text-sm text-muted">{search ? t('emptySearch', { q: search }) : t('empty')}</p>
        ) : (
          // Đang chờ kết quả của bộ lọc hay ô tìm mới: lưới cũ còn trên màn nhưng mờ đi và không bấm được (xoá nhầm file không thuộc kết quả mới).
          <ul
            aria-busy={list.isPlaceholderData || undefined}
            className={`grid gap-4 [grid-template-columns:repeat(auto-fill,minmax(200px,1fr))] ${list.isPlaceholderData ? 'pointer-events-none opacity-60' : ''}`}
          >
            {rows.map((item) => (
              <MediaCard key={item.id} item={item} size={size(item.sizeBytes)} pending={remove.isPending} onDelete={() => remove.mutate(item.id ?? '')} />
            ))}
          </ul>
        )}

        {list.hasNextPage ? (
          <div className="flex items-center justify-between">
            <span className="num text-sm text-muted">{t('shown', { shown: rows.length, total })}</span>
            <Button onClick={() => list.fetchNextPage()} pending={list.isFetchingNextPage}>
              {t('loadMore')}
            </Button>
          </div>
        ) : null}

        {rows.some((item) => item.inUse) ? (
          <p className="flex items-center gap-3 rounded-[var(--radius-card)] bg-pill-warning-bg px-4 py-3 text-sm text-pill-warning-ink">
            <span className="flex-none">
              <LockIcon />
            </span>
            {t('lockedNote')}
          </p>
        ) : null}
        </>)}
      </div>
    </div>
  );
}

function MediaCard({ item, size, pending, onDelete }: { item: Media; size: string; pending: boolean; onDelete: () => void }) {
  const t = useTranslations('centerAdmin.media');
  const [confirming, setConfirming] = useState(false);
  const deleteButton = useRef<HTMLButtonElement>(null);
  const name = item.originalName ?? '';
  const usedIn = item.usedInLessons ?? 0;

  return (
    <li className="flex min-w-0 flex-col overflow-hidden rounded-[var(--radius-card)] border border-border bg-surface">
      {item.kind === 'IMAGE' ? (
        // Ảnh từ URL ký đổi mỗi giờ: <img> thường, không qua image optimizer của Next (AGENTS.md, mục Giao diện).
        // object-contain: ảnh minh hoạ nhiều khung hình (đảo, rương) hiện đủ, không bị cắt như object-cover.
        // eslint-disable-next-line @next/next/no-img-element
        <img src={item.url} alt={t('imageAlt', { name })} width={200} height={130} loading="lazy" className="h-[130px] w-full bg-raised object-contain p-2" />
      ) : item.kind === 'VIDEO' ? (
        <video controls preload="metadata" src={item.url} aria-label={name} className="h-[130px] w-full bg-raised object-contain" />
      ) : (
        <div className="flex h-[130px] flex-col items-center justify-center gap-2 bg-accent-soft px-3 text-accent-ink">
          <MusicIcon size={24} />
          {/* Không autoplay; preload=metadata để mở trang không tải cả file (AGENTS.md, mục Audio). */}
          <audio controls preload="metadata" src={item.url} aria-label={name} className="h-9 w-full" />
        </div>
      )}
      <div className="flex min-w-0 flex-1 flex-col gap-1 p-3">
        <p className="truncate text-sm font-semibold" title={name}>{name}</p>
        <p className="num text-xs text-muted">{size}</p>
        <SourceLine item={item} />
        {SHOW_SHARED_LIBRARY ? <ShareControl item={item} /> : null}
        <div className="mt-1 flex min-h-11 flex-wrap items-center justify-between gap-2">
          {confirming ? (
            <>
              <Button
                variant="danger"
                className="h-11"
                pending={pending}
                // Tên truy cập bắt đầu bằng chữ hiển thị (WCAG 2.5.3) và nói rõ xoá file nào.
                aria-label={t('confirmNamed', { name })}
                // Nút "Xoá" vừa bị thay bằng nút này: chuyển focus sang đây, không để rơi ra body.
                autoFocus
                onClick={() => {
                  setConfirming(false);
                  onDelete();
                }}
              >
                {t('confirm')}
              </Button>
              <Button
                className="h-11"
                onClick={() => {
                  setConfirming(false);
                  // Chờ nút "Xoá" được dựng lại rồi mới đưa focus về.
                  requestAnimationFrame(() => deleteButton.current?.focus());
                }}
              >
                {t('cancel')}
              </Button>
            </>
          ) : (
            <>
              {usedIn > 0 ? (
                <StatusPill tone="accent">{t('usedIn', { count: usedIn })}</StatusPill>
              ) : item.inUse ? (
                // Bản nháp đã gỡ nhưng bản xuất bản mới nhất còn dùng: vẫn không xoá được, nên không được ghi "Chưa dùng".
                <StatusPill tone="warning">{t('usedPublished')}</StatusPill>
              ) : (
                <StatusPill tone="neutral">{t('unused')}</StatusPill>
              )}
              {/* Có tên file: 24 nút "Xoá" giống hệt nhau thì người dùng trình đọc màn hình không biết nút nào của file nào. */}
              <Button ref={deleteButton} variant="ghost" className="h-11 text-negative" aria-label={t('deleteNamed', { name })} onClick={() => setConfirming(true)}>
                {t('delete')}
              </Button>
            </>
          )}
        </div>
      </div>
    </li>
  );
}

/** Nguồn của ảnh: ảnh Pixabay ghi tên tác giả và link trang gốc (điều khoản Pixabay), ảnh từ kho chung Moov có nhãn. */
function SourceLine({ item }: { item: Media }) {
  const t = useTranslations('centerAdmin.media');
  // Ghi nguồn đi theo ảnh (kể cả bản chép từ kho ảnh chung của một ảnh Pixabay): điều khoản Pixabay.
  if (item.attribution?.provider === 'Pixabay') {
    const user = item.attribution?.user;
    const pageUrl = item.attribution?.pageUrl;
    return (
      <p className="truncate text-xs text-muted">
        {t('fromPixabay')}
        {user ? (
          <>
            {' · '}
            {pageUrl ? (
              <a href={pageUrl} target="_blank" rel="noopener noreferrer" className="text-accent-ink hover:underline">
                {user}
              </a>
            ) : (
              user
            )}
          </>
        ) : null}
      </p>
    );
  }
  if (item.source === 'MOOV') return <p className="truncate text-xs text-muted">{t('fromMoov')}</p>;
  return null;
}

/**
 * Chia sẻ ảnh vào kho ảnh chung (C3): chỉ chủ trung tâm MOOV, chỉ ảnh. Đặt tên và thẻ để trung tâm khác tìm. Thôi chia sẻ không ảnh hưởng bản đã chép của trung tâm khác
 * (là file riêng của họ).
 */
function ShareControl({ item }: { item: Media }) {
  const t = useTranslations('centerAdmin.media.share');
  const session = useAdminSession();
  const queryClient = useQueryClient();
  const [open, setOpen] = useState(false);
  const share = useMutation({
    mutationFn: (body: { shared: boolean; title: string | null; tags: string[] }) => api.put<Media>(`/api/admin/media/${item.id}/shared`, body),
    onSuccess: () => {
      setOpen(false);
      void queryClient.invalidateQueries({ queryKey: MEDIA_KEY });
    },
  });
  if (!session.isMoov || session.role !== 'OWNER' || item.kind !== 'IMAGE') return null;
  const name = item.originalName ?? '';
  return (
    <>
      <Button variant={item.shared ? 'secondary' : 'ghost'} className="mt-1 h-10 self-start" aria-label={t('openNamed', { name })} onClick={() => setOpen(true)}>
        {item.shared ? t('shared') : t('share')}
      </Button>
      {open ? (
        <FormDialog
          title={t('title', { name })}
          description={t('description')}
          submitLabel={t('save')}
          cancelLabel={t('cancel')}
          pending={share.isPending}
          error={share.error}
          onCancel={() => setOpen(false)}
          onSubmit={(data) =>
            share.mutate({
              shared: true,
              title: String(data.get('title') ?? '').trim() || null,
              tags: String(data.get('tags') ?? '').split(',').map((tag) => tag.trim()).filter(Boolean),
            })
          }
        >
          <div className="flex flex-col gap-4">
            <TextField label={t('titleLabel')} name="title" maxLength={120} defaultValue={item.title ?? ''} autoFocus />
            <TextField label={t('tagsLabel')} hint={t('tagsHint')} name="tags" defaultValue={(item.tags ?? []).join(', ')} />
            {item.shared ? (
              <Button variant="danger" pending={share.isPending} onClick={() => share.mutate({ shared: false, title: null, tags: [] })}>
                {t('unshare')}
              </Button>
            ) : null}
          </div>
        </FormDialog>
      ) : null}
    </>
  );
}
