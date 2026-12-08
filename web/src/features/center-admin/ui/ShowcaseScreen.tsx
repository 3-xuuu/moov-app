'use client';

import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import { useEffect, useId, useRef, useState } from 'react';
import { isKind, type ShowcaseKind } from '@/features/showcase/kinds';
import { ShowcasePreview } from '@/features/showcase/ShowcasePreview';
import { api, isApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { ConfirmDialog } from '@/shared/ui/ConfirmDialog';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

type Entry = components['schemas']['ShowcaseAdminEntry'];
type Page = components['schemas']['ShowcaseAdminPage'];

const STATUSES = ['PENDING', 'APPROVED', 'HIDDEN', 'ALL'] as const;
type Status = (typeof STATUSES)[number];
const SHOWCASE_KEY = ['admin', 'showcase'] as const;
const PAGE_SIZE = 20;
const BASE = '/api/admin/showcase';

/**
 * Duyệt phòng trưng bày (Nhóm 10, G2). Giáo viên thấy mục của trung tâm theo trạng thái (mặc định "Chờ duyệt"), xem trước tác phẩm (APP chạy, Sân khấu Khối chạy chỉ xem), duyệt, ẩn hay xoá.
 * Học sinh chỉ hiện bằng biệt danh. Mục bị báo cáo hiện số báo cáo; mục đủ ngưỡng đã tự ẩn (lý do "Bị báo cáo"). Chữ BÊN TRONG file Sân khấu Khối và Sân khấu Bé api không quét được: xem trước kỹ trước khi duyệt.
 * Công tắc `showcase.enabled` tắt thì xem danh sách, ẩn và xoá vẫn được; duyệt và xem trước báo "đang đóng".
 */
export function ShowcaseModerationScreen() {
  const t = useTranslations('showcase.admin');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const [status, setStatus] = useState<Status>('PENDING');
  const [page, setPage] = useState(0);
  const [previewing, setPreviewing] = useState<Entry | null>(null);
  const [deleting, setDeleting] = useState<Entry | null>(null);
  const list = useQuery({
    queryKey: [...SHOWCASE_KEY, status, page],
    queryFn: () => api.get<Page>(BASE, { status, page, size: PAGE_SIZE }),
    placeholderData: keepPreviousData,
  });
  const total = list.data?.total ?? 0;
  // Cỡ trang là cỡ api thực sự dùng; trang vượt cuối (sau khi duyệt, ẩn, xoá hết mục ở trang cuối) thì lùi về trang cuối còn có mục.
  const pages = Math.max(1, Math.ceil(total / (list.data?.size || PAGE_SIZE)));
  // Điều chỉnh state ngay lúc render (cách React cho phép, không cần effect): chỉ khi dữ liệu là của CHÍNH trang này.
  if (list.data && !list.isPlaceholderData && page > pages - 1) setPage(pages - 1);

  return (
    <>
      <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>
      <p className="mt-1 max-w-[680px] text-sm text-muted">{t('subtitle')}</p>
      <div role="tablist" aria-label={t('statusLabel')} className="mt-6 flex flex-wrap gap-2">
        {STATUSES.map((value) => (
          <button
            key={value}
            type="button"
            role="tab"
            aria-selected={status === value}
            onClick={() => {
              setStatus(value);
              setPage(0);
            }}
            className={`min-h-10 rounded-[var(--radius-control)] border px-4 text-sm font-medium focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${
              status === value ? 'border-accent bg-accent-soft text-accent-ink' : 'border-control bg-surface text-ink hover:bg-raised'
            }`}
          >
            {t(`status.${value}`)}
          </button>
        ))}
      </div>
      <div className="mt-5 max-w-[1100px]">
        {list.isPending ? (
          <p className="text-sm text-muted">{tCommon('loading')}</p>
        ) : list.isError ? (
          <div className="flex flex-col items-start gap-3">
            <Notice tone="error">{errorText(list.error)}</Notice>
            <Button onClick={() => list.refetch()}>{tCommon('retry')}</Button>
          </div>
        ) : (list.data?.items ?? []).length === 0 ? (
          <p className="rounded-[var(--radius-card)] border border-control bg-surface p-6 text-center text-sm text-muted">{t(`empty.${status}`)}</p>
        ) : (
          <ul className="flex flex-col gap-3">
            {(list.data?.items ?? []).map((entry) => (
              <li key={entry.id}>
                <EntryRow entry={entry} onPreview={() => setPreviewing(entry)} onDelete={() => setDeleting(entry)} />
              </li>
            ))}
          </ul>
        )}
        {pages > 1 ? (
          <nav aria-label={t('pages')} className="mt-4 flex items-center gap-3">
            <Button disabled={page === 0} onClick={() => setPage(page - 1)}>
              {t('prev')}
            </Button>
            <span className="num text-sm text-muted">{t('pageOf', { page: page + 1, pages })}</span>
            <Button disabled={page + 1 >= pages} onClick={() => setPage(page + 1)}>
              {t('next')}
            </Button>
          </nav>
        ) : null}
      </div>
      {previewing ? <PreviewDialog entry={previewing} onClose={() => setPreviewing(null)} /> : null}
      {deleting ? <DeleteDialog entry={deleting} onClose={() => setDeleting(null)} /> : null}
    </>
  );
}

function useDecide(id: string, action: 'approve' | 'hide') {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: () => api.post<void>(`${BASE}/${id}/${action}`),
    onSettled: () => queryClient.invalidateQueries({ queryKey: SHOWCASE_KEY }),
  });
}

function EntryRow({ entry, onPreview, onDelete }: { entry: Entry; onPreview: () => void; onDelete: () => void }) {
  const t = useTranslations('showcase.admin');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const id = entry.id ?? '';
  const approve = useDecide(id, 'approve');
  const hide = useDecide(id, 'hide');
  const kind = isKind(entry.kind) ? entry.kind : null;
  const status = entry.status ?? 'PENDING';
  const reports = entry.reportCount ?? 0;
  // Chỉ hiện lỗi của thao tác bấm SAU CÙNG (bấm cái kia thì xoá lỗi của cái trước).
  const [last, setLast] = useState<'approve' | 'hide' | null>(null);
  const error = last === 'approve' ? approve.error : last === 'hide' ? hide.error : null;
  return (
    <article className="flex flex-col gap-3 rounded-[var(--radius-card)] border border-control bg-surface p-4">
      <div className="flex flex-wrap items-center gap-x-3 gap-y-2">
        <h2 className="min-w-0 flex-1 text-base font-semibold">{entry.title}</h2>
        {kind ? <StatusPill tone="accent">{t(`kind.${kind}`)}</StatusPill> : null}
        <StatusPill tone={status === 'APPROVED' ? 'positive' : status === 'HIDDEN' ? 'negative' : 'warning'}>{t(`status.${status}`)}</StatusPill>
        {status === 'HIDDEN' && entry.hiddenReason ? <StatusPill tone="neutral">{t(`hiddenReason.${entry.hiddenReason}`)}</StatusPill> : null}
        {reports > 0 ? <StatusPill tone="negative">{t('reports', { count: reports })}</StatusPill> : null}
      </div>
      <p className="text-sm text-muted">
        {t('meta', {
          nickname: entry.nickname ?? t('noNickname'),
          likes: entry.likeCount ?? 0,
          date: entry.createdAt ? format.dateTime(new Date(entry.createdAt), { dateStyle: 'medium', timeStyle: 'short' }) : '',
        })}
      </p>
      {error ? (
        <p role="alert" className="text-sm text-negative">
          {errorText(error)}
        </p>
      ) : null}
      <div className="flex flex-wrap gap-2">
        <Button onClick={onPreview}>
          {t('preview')}
          <span className="sr-only"> {entry.title}</span>
        </Button>
        {status === 'APPROVED' ? null : (
          <Button variant="primary" pending={approve.isPending} onClick={() => {
              hide.reset();
              setLast('approve');
              approve.mutate();
            }}>
            {t('approve')}
            <span className="sr-only"> {entry.title}</span>
          </Button>
        )}
        {status === 'HIDDEN' ? null : (
          <Button pending={hide.isPending} onClick={() => {
              approve.reset();
              setLast('hide');
              hide.mutate();
            }}>
            {t('hide')}
            <span className="sr-only"> {entry.title}</span>
          </Button>
        )}
        <Button variant="danger" onClick={onDelete}>
          {t('delete')}
          <span className="sr-only"> {entry.title}</span>
        </Button>
      </div>
    </article>
  );
}

/** Xem trước để duyệt: cùng trình chạy với học sinh, qua các đường `/run`, `/file`, `/media` của giáo viên (mọi trạng thái). */
function PreviewDialog({ entry, onClose }: { entry: Entry; onClose: () => void }) {
  const t = useTranslations('showcase.admin');
  const ref = useRef<HTMLDialogElement>(null);
  const titleId = useId();
  useEffect(() => {
    const dialog = ref.current;
    if (dialog && !dialog.open) dialog.showModal();
    return () => dialog?.close();
  }, []);
  const id = entry.id ?? '';
  const kind: ShowcaseKind | null = isKind(entry.kind) ? entry.kind : null;
  return (
    <dialog
      ref={ref}
      aria-labelledby={titleId}
      onCancel={(event) => {
        event.preventDefault();
        onClose();
      }}
      className="m-auto w-[min(96vw,900px)] rounded-[var(--radius-card)] border border-border bg-surface p-0 text-ink shadow-xl backdrop:bg-[rgba(11,22,52,0.5)]"
    >
      <div className="flex items-center gap-3 px-5 pt-5">
        <h2 id={titleId} className="min-w-0 flex-1 text-xl leading-7 font-bold">
          {t('previewTitle', { title: entry.title ?? '' })}
        </h2>
        <Button onClick={onClose}>{t('close')}</Button>
      </div>
      <div className="flex flex-col gap-3 px-5 py-5">
        <Notice tone="info">{t('previewHint')}</Notice>
        {kind ? <ShowcasePreview kind={kind} base={`${BASE}/${id}`} storage={`showcase-admin:${id}`} /> : null}
      </div>
    </dialog>
  );
}

function DeleteDialog({ entry, onClose }: { entry: Entry; onClose: () => void }) {
  const t = useTranslations('showcase.admin');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const remove = useMutation({
    mutationFn: () => api.del<void>(`${BASE}/${entry.id}`),
    // Mục đã bị xoá ở nơi khác (học sinh, tab khác) cũng là "không còn": làm mới danh sách rồi đóng.
    onSettled: (_data, error) => {
      if (!error || isApiError(error, 'SHOWCASE_NOT_FOUND')) {
        void queryClient.invalidateQueries({ queryKey: SHOWCASE_KEY });
        onClose();
      }
    },
  });
  return (
    <ConfirmDialog
      title={t('deleteTitle')}
      confirmLabel={t('deleteConfirm')}
      cancelLabel={t('cancel')}
      pending={remove.isPending}
      error={remove.isError ? errorText(remove.error) : null}
      onCancel={() => {
        remove.reset();
        onClose();
      }}
      onConfirm={() => remove.mutate()}
    >
      <p>{t('deleteBody', { title: entry.title ?? '' })}</p>
    </ConfirmDialog>
  );
}
