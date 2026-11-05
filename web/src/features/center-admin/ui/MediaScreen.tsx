'use client';

import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import { useRef, useState, type ChangeEvent } from 'react';
import { ApiError, api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

type MediaPage = components['schemas']['PageResponseMediaView'];
type Media = components['schemas']['MediaView'];
type Usage = components['schemas']['Usage'];
type Filter = 'ALL' | 'IMAGE' | 'AUDIO';

const PAGE_SIZE = 24;
const URL_REFRESH_MS = 50 * 60 * 1000;
const FILTERS: Filter[] = ['ALL', 'IMAGE', 'AUDIO'];
// Chỉ để hộp chọn file lọc sẵn; server mới là nơi quyết định loại file (đọc nội dung, không tin đuôi hay MIME).
const ACCEPT = 'image/png,image/jpeg,image/webp,audio/mpeg,audio/mp4,audio/wav,audio/x-wav,.mp3,.m4a,.wav';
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
  const [filter, setFilter] = useState<Filter>('ALL');
  const [notice, setNotice] = useState<string | null>(null);
  const [problem, setProblem] = useState<string | null>(null);
  const [uploading, setUploading] = useState<string | null>(null);

  const usage = useQuery({ queryKey: USAGE_KEY, queryFn: () => api.get<Usage>('/api/admin/media/usage') });
  const list = useInfiniteQuery({
    // Khoá riêng theo bộ lọc: mỗi bộ lọc là một danh sách khác.
    queryKey: [...MEDIA_KEY, 'list', filter],
    queryFn: ({ pageParam }) => api.get<MediaPage>('/api/admin/media', { page: pageParam, size: PAGE_SIZE, kind: filter === 'ALL' ? undefined : filter }),
    initialPageParam: 0,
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
    onError: (error) => setProblem(errorText(error)),
  });

  function size(bytes: number | undefined): string {
    const value = bytes ?? 0;
    if (value >= 1024 ** 3) return format.number(value / 1024 ** 3, { style: 'unit', unit: 'gigabyte', maximumFractionDigits: 1 });
    if (value >= 1024 ** 2) return format.number(value / 1024 ** 2, { style: 'unit', unit: 'megabyte', maximumFractionDigits: 1 });
    return format.number(value / 1024, { style: 'unit', unit: 'kilobyte', maximumFractionDigits: 0 });
  }

  /** Báo sớm file chắc chắn bị từ chối, để không tải 20MB lên rồi mới biết. Server vẫn kiểm tra lại tất cả. */
  function precheck(file: File): string | null {
    const limits = usage.data;
    if (!limits) return null;
    const isImage = file.type.startsWith('image/');
    const isAudio = file.type.startsWith('audio/') || /\.(mp3|m4a|wav)$/i.test(file.name);
    if (!isImage && !isAudio) return t('unsupportedType', { name: file.name });
    const max = isImage ? limits.maxImageBytes : limits.maxAudioBytes;
    if (max !== undefined && file.size > max) return t(isImage ? 'tooLargeImage' : 'tooLargeAudio', { name: file.name, max: size(max) });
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
        setProblem(early);
        break;
      }
      setUploading(file.name);
      try {
        const form = new FormData();
        form.append('file', file);
        await api.postForm<Media>('/api/admin/media', form);
        done += 1;
      } catch (error) {
        const reason = error instanceof ApiError || error instanceof Error ? errorText(error) : errorText(null);
        setProblem(t('failedFile', { name: file.name, reason }));
        break;
      }
    }
    setUploading(null);
    if (done > 0) setNotice(t('uploaded', { count: done }));
    void queryClient.invalidateQueries({ queryKey: MEDIA_KEY });
  }

  const used = usage.data?.usedBytes ?? 0;
  const quota = usage.data?.quotaBytes ?? 0;

  return (
    <div className="max-w-[1120px]">
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div className="min-w-0">
          <h1 ref={heading} tabIndex={-1} className="text-2xl leading-8 font-semibold tracking-[-0.01em] outline-none">{t('title')}</h1>
          <p className="mt-1 text-sm text-muted">{t('subtitle')}</p>
        </div>
        <div>
          <input ref={input} type="file" multiple accept={ACCEPT} className="sr-only" tabIndex={-1} aria-hidden="true" onChange={onPick} />
          <Button variant="primary" pending={uploading !== null} onClick={() => input.current?.click()}>
            {t('upload')}
          </Button>
        </div>
      </div>

      {usage.data ? (
        <div className="mt-5 max-w-[480px]">
          <div className="flex items-baseline justify-between text-sm">
            <span id="media-usage-label" className="font-medium">{t('usageLabel')}</span>
            <span className="num text-muted">{t('usage', { used: size(used), quota: size(quota) })}</span>
          </div>
          <div
            role="meter"
            aria-labelledby="media-usage-label"
            aria-valuemin={0}
            aria-valuemax={quota}
            aria-valuenow={Math.min(used, quota)}
            className="mt-2 h-2 overflow-hidden rounded-full bg-accent-track"
          >
            <div className="h-full bg-accent" style={{ width: `${quota > 0 ? Math.min(100, (used / quota) * 100) : 0}%` }} />
          </div>
          <p className="mt-2 text-xs text-muted">{t('accepted', { image: size(usage.data.maxImageBytes), audio: size(usage.data.maxAudioBytes) })}</p>
        </div>
      ) : null}

      <div className="mt-6 flex flex-col gap-4">
        {uploading ? <Notice>{t('uploading', { name: uploading })}</Notice> : null}
        {notice ? <Notice tone="success">{notice}</Notice> : null}
        {problem ? <Notice tone="error">{problem}</Notice> : null}

        <div role="group" aria-label={t('filterLabel')} className="flex gap-2">
          {FILTERS.map((value) => (
            <Button key={value} variant={filter === value ? 'primary' : 'secondary'} aria-pressed={filter === value} onClick={() => setFilter(value)}>
              {t(`filter${value === 'ALL' ? 'All' : value === 'IMAGE' ? 'Image' : 'Audio'}`)}
            </Button>
          ))}
        </div>

        {list.isPending ? (
          <p className="text-sm text-muted">{tCommon('loading')}</p>
        ) : list.isError ? (
          <div className="flex flex-col items-start gap-3">
            <Notice tone="error">{errorText(list.error)}</Notice>
            <Button onClick={() => list.refetch()}>{tCommon('retry')}</Button>
          </div>
        ) : rows.length === 0 ? (
          <p className="rounded-[var(--radius-card)] border border-dashed border-control px-4 py-3 text-sm text-muted">{t('empty')}</p>
        ) : (
          <ul className="grid gap-4 [grid-template-columns:repeat(auto-fill,minmax(200px,1fr))]">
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
      </div>
    </div>
  );
}

function MediaCard({ item, size, pending, onDelete }: { item: Media; size: string; pending: boolean; onDelete: () => void }) {
  const t = useTranslations('centerAdmin.media');
  const [confirming, setConfirming] = useState(false);
  const deleteButton = useRef<HTMLButtonElement>(null);
  const name = item.originalName ?? '';

  return (
    <li className="flex min-w-0 flex-col overflow-hidden rounded-[var(--radius-card)] border border-border bg-surface">
      {item.kind === 'IMAGE' ? (
        // Ảnh từ URL ký đổi mỗi giờ: <img> thường, không qua image optimizer của Next (AGENTS.md, mục Giao diện).
        // eslint-disable-next-line @next/next/no-img-element
        <img src={item.url} alt={t('imageAlt', { name })} width={200} height={140} loading="lazy" className="h-[140px] w-full bg-raised object-cover" />
      ) : (
        <div className="flex h-[140px] items-center bg-raised px-3">
          {/* Không autoplay; preload=metadata để mở trang không tải cả file (AGENTS.md, mục Audio). */}
          <audio controls preload="metadata" src={item.url} aria-label={name} className="w-full" />
        </div>
      )}
      <div className="flex min-w-0 flex-1 flex-col gap-2 p-3">
        <p className="truncate text-sm font-medium" title={name}>{name}</p>
        <p className="num text-xs text-muted">{size}</p>
        <div className="mt-auto flex flex-wrap items-center gap-2">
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
            // Có tên file: 24 nút "Xoá" giống hệt nhau thì người dùng trình đọc màn hình không biết nút nào của file nào.
            <Button ref={deleteButton} variant="ghost" className="h-11 text-negative" aria-label={t('deleteNamed', { name })} onClick={() => setConfirming(true)}>
              {t('delete')}
            </Button>
          )}
        </div>
      </div>
    </li>
  );
}
