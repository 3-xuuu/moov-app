'use client';

import { keepPreviousData, useInfiniteQuery, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useEffect, useId, useState } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { BUTTON_BASE, Button, SECONDARY_BUTTON } from '@/shared/ui/Button';
import { LockIcon, PlusIcon } from '@/shared/ui/icons';
import { Notice } from '@/shared/ui/Notice';
import { useDebounced } from '@/shared/useDebounced';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useAdminSession } from './AdminContext';
import { COURSES_KEY } from './CoursesScreen';
import { useIssueOptions } from './issueOptions';
import { IssueSuccess } from './codes/IssueSuccess';
import { IssueWizard } from './codes/IssueWizard';
import { IssuingBlocked } from './wallet/IssuingBlocked';

type Batch = components['schemas']['BatchView'];
type BatchPage = components['schemas']['PageResponseBatchView'];
type CoursePage = components['schemas']['PageResponseCourseView'];

const PAGE_SIZE = 50;
const BATCHES_KEY = ['admin', 'code-batches'] as const;

type Status = 'all' | 'activated' | 'available' | 'expired' | 'cancelled';
const STATUSES: Status[] = ['all', 'activated', 'available', 'expired', 'cancelled'];

/** Lô có ít nhất một mã ở trạng thái đó (số đếm có sẵn trong lô: không cần hỏi lại api). */
function hasStatus(batch: Batch, status: Status): boolean {
  const counts = batch.counts;
  switch (status) {
    case 'all':
      return true;
    case 'activated':
      return (counts?.activated ?? 0) > 0;
    case 'available':
      return (counts?.available ?? 0) > 0;
    case 'expired':
      return (counts?.expired ?? 0) > 0;
    case 'cancelled':
      return (counts?.cancelled ?? 0) > 0;
  }
}

/** Số lô hiện dạng #0145 (Figma V5-05, V5-06). */
export const batchNumber = (number: number | undefined): string => `#${String(number ?? 0).padStart(4, '0')}`;

/**
 * Các lô mã của trung tâm (Figma V5-06): tóm tắt số lô, số mã, đang học, chưa dùng; tìm theo ghi chú, số lô hay một mã; lọc theo
 * khoá và theo trạng thái mã. Giáo viên xem được lô để phát mã cho phụ huynh; chỉ chủ trung tâm tạo lô (tốn credit). Ô tìm hỏi api
 * (tìm được theo mã); khoá và trạng thái lọc trên các lô đã tải (trang tự tải nốt mọi trang).
 */
export function CodesScreen() {
  const t = useTranslations('centerAdmin.codes');
  const tCommon = useTranslations('common');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const isOwner = useAdminSession().role === 'OWNER';
  const [issuing, setIssuing] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);
  // Lô vừa tạo: hiện màn "Đã tạo lô" (cách giao mã) trên danh sách cho tới khi bấm Xong.
  const [created, setCreated] = useState<Batch | null>(null);
  const [search, setSearch] = useState('');
  const [courseFilter, setCourseFilter] = useState('');
  const [status, setStatus] = useState<Status>('all');
  const searchId = useId();
  const q = useDebounced(search.trim(), 300);

  // Hai danh sách: `all` (không tìm) cho tóm tắt và nút "Gửi mã qua email" (luôn tính trên mọi lô của trung tâm, dù đang tìm gì);
  // `searched` chỉ khi có từ khoá, cho bảng. Khoá có `'list'` để từ khoá người dùng gõ không trùng khoá khác dưới `BATCHES_KEY`
  // (ví dụ `options`: số dư và giá).
  const searching = q !== '';
  const queryFor = (query: string) => ({
    queryKey: [...BATCHES_KEY, 'list', query],
    queryFn: ({ pageParam }: { pageParam: number }) => api.get<BatchPage>('/api/admin/code-batches', { page: pageParam, size: PAGE_SIZE, q: query || undefined }),
    initialPageParam: 0,
    getNextPageParam: (last: BatchPage) => (((last.page ?? 0) + 1) * PAGE_SIZE < (last.total ?? 0) ? (last.page ?? 0) + 1 : undefined),
  });
  const all = useInfiniteQuery(queryFor(''));
  const searched = useInfiniteQuery({ ...queryFor(q), enabled: searching, placeholderData: keepPreviousData });
  const batches = searching ? searched : all;
  // Bộ lọc khoá và tóm tắt cần đủ mọi lô: tải nốt các trang còn lại của cả hai danh sách.
  const { hasNextPage, isFetchingNextPage, fetchNextPage } = all;
  useEffect(() => {
    if (hasNextPage && !isFetchingNextPage) void fetchNextPage();
  }, [hasNextPage, isFetchingNextPage, fetchNextPage]);
  const { hasNextPage: searchedMore, isFetchingNextPage: searchedFetching, fetchNextPage: searchedNext } = searched;
  useEffect(() => {
    if (searching && searchedMore && !searchedFetching) void searchedNext();
  }, [searching, searchedMore, searchedFetching, searchedNext]);
  // Chỉ chủ trung tâm đọc được số dư và giá (api từ chối giáo viên).
  const options = useIssueOptions(isOwner);
  const courses = useQuery({
    queryKey: [...COURSES_KEY, 'select'],
    queryFn: () => api.get<CoursePage>('/api/admin/courses', { size: 100, includeLibrary: true }),
  });

  const rows: Batch[] = batches.data?.pages.flatMap((page) => page.items ?? []) ?? [];
  const allRows: Batch[] = all.data?.pages.flatMap((page) => page.items ?? []) ?? [];
  const shown = rows.filter((batch) => (courseFilter === '' || batch.courseId === courseFilter) && hasStatus(batch, status));
  const sum = (pick: (batch: Batch) => number | undefined) => allRows.reduce((total, batch) => total + (pick(batch) ?? 0), 0);
  // Khoá tạo mã (Figma V5-16): nút Tạo lô khoá lại, khối giải thích thay cho form. Xem, tải, huỷ mã vẫn làm được.
  const blocked = options.data?.codeIssuingBlocked === true;
  // "Gửi mã qua email": mở màn gửi của lô mới nhất còn mã chưa gửi.
  const sendable = allRows.find((batch) => (batch.counts?.unsent ?? 0) > 0);
  const filtering = q !== '' || courseFilter !== '' || status !== 'all';

  return (
    <div>
      <div className="flex flex-wrap items-end justify-between gap-x-6 gap-y-3">
        <div className="min-w-0">
          <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>
          <p className="num mt-1 text-sm text-muted">
            {all.isSuccess
              ? t('overview', {
                  batches: all.data?.pages[0]?.total ?? 0,
                  codes: format.number(sum((batch) => batch.quantity)),
                  activated: format.number(sum((batch) => batch.counts?.activated)),
                  available: format.number(sum((batch) => batch.counts?.available)),
                })
              : ''}
            {options.data ? ` · ${t('summary', { balance: format.number(options.data.creditBalance ?? 0) })}` : ''}
          </p>
        </div>
        <div className="flex flex-wrap gap-2">
          {sendable ? (
            <Link href={`/admin/codes/${sendable.id}/send`} className={`${BUTTON_BASE} ${SECONDARY_BUTTON}`}>
              {t('sendEmail')}
            </Link>
          ) : null}
          {isOwner && blocked ? (
            <Button disabled aria-describedby="issuing-blocked">
              <LockIcon />
              {t('issue')}
            </Button>
          ) : isOwner && !issuing && !created ? (
            <Button
              variant="credit"
              onClick={() => {
                setNotice(null);
                setIssuing(true);
              }}
            >
              <PlusIcon />
              {t('issue')}
            </Button>
          ) : null}
        </div>
      </div>

      <div className="mt-6 flex flex-col gap-4">
        {notice ? <Notice tone="success">{notice}</Notice> : null}
        {blocked ? <IssuingBlocked reason={options.data?.blockedReason} /> : null}
        {issuing && options.data && !blocked && !created ? (
          <IssueWizard
            options={options.data}
            onClose={() => setIssuing(false)}
            onCreated={(batch) => {
              setIssuing(false);
              setCreated(batch);
              void queryClient.invalidateQueries({ queryKey: BATCHES_KEY });
            }}
          />
        ) : null}
        {created ? <IssueSuccess batch={created} onDone={() => setCreated(null)} /> : null}

        <div className="flex flex-wrap items-center gap-3">
          <div className="min-w-[220px] flex-1 basis-64">
            <label htmlFor={searchId} className="sr-only">
              {t('search')}
            </label>
            <input
              id={searchId}
              type="search"
              value={search}
              onChange={(event) => setSearch(event.target.value)}
              placeholder={t('search')}
              className="h-10 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base placeholder:text-muted focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent sm:text-sm"
            />
          </div>
          <select
            aria-label={t('filterCourse')}
            value={courseFilter}
            onChange={(event) => setCourseFilter(event.target.value)}
            className="h-10 min-w-0 max-w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base sm:w-56 sm:text-sm"
          >
            <option value="">{t('allCourses')}</option>
            {(courses.data?.items ?? []).map((course) => (
              <option key={course.id} value={course.id}>
                {course.title}
              </option>
            ))}
          </select>
          <div role="group" aria-label={t('filterStatus')} className="flex flex-wrap gap-1.5">
            {STATUSES.map((value) => (
              <button
                key={value}
                type="button"
                aria-pressed={status === value}
                onClick={() => setStatus(value)}
                className={`h-9 rounded-full border px-3.5 text-[13px] font-semibold focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${
                  status === value ? 'border-primary bg-primary text-white' : 'border-control bg-surface text-ink hover:bg-raised'
                }`}
              >
                {t(`filter.${value}`)}
              </button>
            ))}
          </div>
        </div>

        {batches.isPending ? (
          <p className="text-sm text-muted">{tCommon('loading')}</p>
        ) : batches.isError ? (
          <div className="flex flex-col items-start gap-3">
            <Notice tone="error">{errorText(batches.error)}</Notice>
            <Button onClick={() => batches.refetch()}>{tCommon('retry')}</Button>
          </div>
        ) : rows.length === 0 && !filtering ? (
          <p className="rounded-[var(--radius-card)] border border-dashed border-control px-4 py-3 text-sm text-muted">{t('empty')}</p>
        ) : shown.length === 0 ? (
          <p className="rounded-[var(--radius-card)] border border-dashed border-control px-4 py-3 text-sm text-muted">{t('noMatch')}</p>
        ) : (
          <BatchTable rows={shown} />
        )}
      </div>
    </div>
  );
}

/** Thanh tỉ lệ trạng thái mã của một lô (Figma `.seg-*`): kích hoạt xanh lá, chưa dùng xanh dương, huỷ xám, hết hạn đỏ. */
function StatusBar({ batch }: { batch: Batch }) {
  const counts = batch.counts;
  const total = Math.max(1, batch.quantity ?? 0);
  const parts = [
    { key: 'activated', n: counts?.activated ?? 0, color: 'bg-positive' },
    { key: 'available', n: counts?.available ?? 0, color: 'bg-accent' },
    { key: 'cancelled', n: counts?.cancelled ?? 0, color: 'bg-control' },
    { key: 'expired', n: counts?.expired ?? 0, color: 'bg-negative' },
  ];
  return (
    <span aria-hidden="true" className="flex h-1.5 w-full max-w-[220px] overflow-hidden rounded-full bg-raised">
      {parts.map((part) => (part.n > 0 ? <i key={part.key} className={`block h-full ${part.color}`} style={{ width: `${(part.n / total) * 100}%` }} /> : null))}
    </span>
  );
}

function BatchTable({ rows }: { rows: Batch[] }) {
  const t = useTranslations('centerAdmin.codes');
  const format = useFormatter();
  const date = (iso: string | undefined) => (iso ? format.dateTime(new Date(iso), { day: '2-digit', month: '2-digit', year: 'numeric' }) : '—');
  const validity = (batch: Batch) =>
    batch.validityFrom === 'ISSUE' && batch.expiresAt
      ? t('untilIssue', { date: date(batch.expiresAt) })
      : `${t('months', { n: batch.durationMonths ?? 0 })} · ${t('fromActivation')}`;
  return (
    <div className="overflow-x-auto rounded-[var(--radius-card)] border border-border bg-surface">
      <table className="w-full min-w-[820px] border-collapse text-left text-sm">
        <thead>
          <tr className="h-10 border-b border-rule text-[13px] text-muted">
            <th scope="col" className="px-4 font-medium">{t('batch')}</th>
            <th scope="col" className="px-3 font-medium">{t('courseAndTerm')}</th>
            <th scope="col" className="px-3 font-medium">{t('createdAt')}</th>
            <th scope="col" className="px-3 text-right font-medium">{t('quantity')}</th>
            <th scope="col" className="px-3 font-medium">{t('state')}</th>
            <th scope="col" className="px-3 font-medium">{t('createdBy')}</th>
            <th scope="col" className="px-4"><span className="sr-only">{t('open')}</span></th>
          </tr>
        </thead>
        <tbody>
          {rows.map((batch) => (
            <tr key={batch.id} className="border-b border-rule last:border-b-0 align-middle">
              <td className="num px-4 py-3 font-semibold">{batchNumber(batch.number)}</td>
              <td className="min-w-0 px-3 py-3">
                <span className="block truncate font-medium">{batch.courseTitle}</span>
                <span className="block truncate text-[13px] text-muted">{batch.label ? `${batch.label} · ${validity(batch)}` : validity(batch)}</span>
              </td>
              <td className="num px-3 py-3 whitespace-nowrap text-muted">{date(batch.createdAt)}</td>
              <td className="num px-3 py-3 text-right">{batch.quantity}</td>
              <td className="px-3 py-3">
                <span className="num block text-[13px]">
                  {[
                    t('count.activated', { n: batch.counts?.activated ?? 0 }),
                    t('count.available', { n: batch.counts?.available ?? 0 }),
                    ...((batch.counts?.cancelled ?? 0) > 0 ? [t('count.cancelled', { n: batch.counts?.cancelled ?? 0 })] : []),
                    ...((batch.counts?.expired ?? 0) > 0 ? [t('count.expired', { n: batch.counts?.expired ?? 0 })] : []),
                  ].join(' · ')}
                </span>
                <span className="mt-1.5 block">
                  <StatusBar batch={batch} />
                </span>
              </td>
              <td className="px-3 py-3 whitespace-nowrap text-muted">{batch.createdByName ?? '—'}</td>
              <td className="px-4 py-3 text-right">
                <Link
                  href={`/admin/codes/${batch.id}`}
                  aria-label={t('openBatch', { number: batchNumber(batch.number) })}
                  className="inline-flex min-h-10 items-center text-sm font-semibold text-accent-ink hover:underline"
                >
                  {t('open')}
                </Link>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
