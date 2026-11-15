'use client';

import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState, type FormEvent } from 'react';
import { api, ApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { LockIcon } from '@/shared/ui/icons';
import { Notice } from '@/shared/ui/Notice';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useAdminSession } from './AdminContext';
import { COURSES_KEY } from './CoursesScreen';
import { ISSUE_OPTIONS_KEY, useIssueOptions, type IssueOptions } from './issueOptions';
import { IssuingBlocked } from './wallet/IssuingBlocked';

type Batch = components['schemas']['BatchView'];
type BatchPage = components['schemas']['PageResponseBatchView'];
type CoursePage = components['schemas']['PageResponseCourseView'];

const PAGE_SIZE = 50;
const BATCHES_KEY = ['admin', 'code-batches'] as const;
const DURATIONS = [3, 6, 12] as const;

/**
 * Các lô mã của trung tâm. Giáo viên xem được lô để phát mã cho phụ huynh; chỉ chủ trung tâm tạo lô (tốn credit).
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

  const batches = useInfiniteQuery({
    queryKey: BATCHES_KEY,
    queryFn: ({ pageParam }) => api.get<BatchPage>('/api/admin/code-batches', { page: pageParam, size: PAGE_SIZE }),
    initialPageParam: 0,
    getNextPageParam: (last) => ((last.page ?? 0) + 1) * PAGE_SIZE < (last.total ?? 0) ? (last.page ?? 0) + 1 : undefined,
  });
  // Chỉ chủ trung tâm đọc được số dư và giá (api từ chối giáo viên).
  const options = useIssueOptions(isOwner);

  const rows: Batch[] = batches.data?.pages.flatMap((page) => page.items ?? []) ?? [];
  const total = batches.data?.pages[0]?.total ?? 0;
  // Khoá tạo mã (Figma V5-16): nút Tạo lô khoá lại, khối giải thích thay cho form. Xem, tải, huỷ mã vẫn làm được.
  const blocked = options.data?.codeIssuingBlocked === true;

  return (
    <div className="max-w-[1120px]">
      <div className="flex flex-wrap items-end justify-between gap-x-6 gap-y-3">
        <div className="min-w-0">
          <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>
          {options.data ? (
            <p className="num mt-1 text-sm text-muted">{t('summary', { balance: format.number(options.data.creditBalance ?? 0) })}</p>
          ) : null}
        </div>
        {isOwner && blocked ? (
          <Button disabled aria-describedby="issuing-blocked">
            <LockIcon />
            {t('issue')}
          </Button>
        ) : isOwner && !issuing ? (
          <Button variant="primary" onClick={() => { setNotice(null); setIssuing(true); }}>
            {t('issue')}
          </Button>
        ) : null}
      </div>

      <div className="mt-6 flex flex-col gap-4">
        {notice ? <Notice tone="success">{notice}</Notice> : null}
        {blocked ? <IssuingBlocked reason={options.data?.blockedReason} /> : null}
        {issuing && options.data && !blocked ? (
          <IssueForm
            options={options.data}
            onClose={() => setIssuing(false)}
            onCreated={(quantity) => {
              setIssuing(false);
              setNotice(t('form.created', { quantity }));
              void queryClient.invalidateQueries({ queryKey: BATCHES_KEY });
            }}
          />
        ) : null}

        {batches.isPending ? (
          <p className="text-sm text-muted">{tCommon('loading')}</p>
        ) : batches.isError ? (
          <div className="flex flex-col items-start gap-3">
            <Notice tone="error">{errorText(batches.error)}</Notice>
            <Button onClick={() => batches.refetch()}>{tCommon('retry')}</Button>
          </div>
        ) : rows.length === 0 ? (
          <p className="rounded-[var(--radius-card)] border border-dashed border-control px-4 py-3 text-sm text-muted">{t('empty')}</p>
        ) : (
          <BatchTable rows={rows} />
        )}

        {batches.hasNextPage ? (
          <div className="flex items-center justify-between">
            <span className="num text-sm text-muted">{t('shown', { shown: rows.length, total })}</span>
            <Button onClick={() => batches.fetchNextPage()} pending={batches.isFetchingNextPage}>
              {t('loadMore')}
            </Button>
          </div>
        ) : null}
      </div>
    </div>
  );
}

function BatchTable({ rows }: { rows: Batch[] }) {
  const t = useTranslations('centerAdmin.codes');
  const format = useFormatter();
  return (
    <table className="w-full table-fixed border-collapse text-sm">
      <thead>
        <tr className="h-9 text-left text-xs text-muted">
          <th scope="col" className="font-normal">{t('batch')}</th>
          <th scope="col" className="hidden w-[200px] font-normal md:table-cell">{t('course')}</th>
          <th scope="col" className="w-[64px] text-right font-normal">{t('quantity')}</th>
          <th scope="col" className="hidden w-[84px] text-right font-normal sm:table-cell">{t('available')}</th>
          <th scope="col" className="hidden w-[104px] text-right font-normal sm:table-cell">{t('activated')}</th>
        </tr>
      </thead>
      <tbody>
        {rows.map((batch) => (
          <tr key={batch.id} className="border-t border-rule align-middle">
            <td className="py-3 pr-3">
              <Link href={`/admin/codes/${batch.id}`} className="block truncate font-medium text-ink underline-offset-2 hover:underline">
                {batch.label ?? t('unlabeled')}
              </Link>
              <span className="block truncate text-[13px] text-muted">
                <span className="md:hidden">{batch.courseTitle} · </span>
                {t('months', { n: batch.durationMonths ?? 0 })} ·{' '}
                {batch.createdAt ? format.dateTime(new Date(batch.createdAt), { day: '2-digit', month: '2-digit', year: 'numeric' }) : '—'}
              </span>
            </td>
            <td className="hidden truncate py-3 pr-3 md:table-cell">{batch.courseTitle}</td>
            <td className="num py-3 text-right">{batch.quantity}</td>
            <td className="num hidden py-3 text-right sm:table-cell">{batch.counts?.available ?? 0}</td>
            <td className="num hidden py-3 text-right sm:table-cell">{batch.counts?.activated ?? 0}</td>
          </tr>
        ))}
      </tbody>
    </table>
  );
}

const SELECT_CLASS =
  'block h-10 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none transition-colors focus:border-accent focus:ring-2 focus:ring-accent-track';

function IssueForm({ options, onClose, onCreated }: { options: IssueOptions; onClose: () => void; onCreated: (quantity: number) => void }) {
  const t = useTranslations('centerAdmin.codes');
  const tCommon = useTranslations('common');
  const format = useFormatter();
  const errorText = useErrorMessage();
  // Mỗi lần mở form một requestId: bấm đúp hay gửi lại sau lỗi mạng thì api chỉ tạo một lô (AGENTS.md, mục Web).
  const [requestId] = useState(() => crypto.randomUUID());
  const [quantity, setQuantity] = useState(50);
  const [months, setMonths] = useState<number>(12);

  // Khác khoá với danh sách phân trang của CoursesScreen: cùng khoá mà khác hình dạng dữ liệu (infinite và thường) là hỏng cache.
  // Gồm cả khoá kho đã thêm vào app (`includeLibrary`): mã của chúng phát ở đây như khoá của trung tâm.
  const courses = useQuery({
    queryKey: [...COURSES_KEY, 'select'],
    queryFn: () => api.get<CoursePage>('/api/admin/courses', { size: 100, includeLibrary: true }),
  });
  const courseList = courses.data?.items ?? [];
  const [courseId, setCourseId] = useState<string | null>(null);
  const selected = courseList.find((course) => course.id === courseId) ?? courseList[0];

  // Giá mỗi mã theo nguồn của khoá (khoá riêng OWN, khoá kho LIBRARY) và số tháng, đúng như api tính (`code.credit_cost`).
  const perCode = options.creditCost?.[selected?.source ?? 'OWN']?.[String(months)] ?? 0;
  const cost = perCode * (Number.isFinite(quantity) ? quantity : 0);
  const balance = options.creditBalance ?? 0;
  const notEnough = cost > balance;

  const queryClient = useQueryClient();
  const create = useMutation({
    mutationFn: (body: Record<string, unknown>) => api.post<Batch>('/api/admin/code-batches', body),
    onSuccess: (_batch, body) => onCreated(Number(body.quantity)),
    // Bị khoá tạo mã sau khi form đã mở (job mức nạp tối thiểu): đọc lại để màn hiện khối giải thích thay cho form.
    onError: (error) => {
      if (error instanceof ApiError && error.code === 'CODE_ISSUING_BLOCKED') void queryClient.invalidateQueries({ queryKey: ISSUE_OPTIONS_KEY });
    },
  });

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    create.mutate({
      courseId: String(form.get('courseId')),
      quantity,
      durationMonths: months,
      validityFrom: String(form.get('validityFrom')),
      label: String(form.get('label') ?? '').trim() || null,
      requestId,
    });
  }

  if (courses.isSuccess && courseList.length === 0) {
    return (
      <div className="flex flex-col items-start gap-3 rounded-[var(--radius-card)] border border-border bg-surface p-5">
        <p className="text-sm">{t('needCourse')}</p>
        <div className="flex gap-2">
          <Link href="/admin/courses" className="inline-flex h-10 items-center rounded-[var(--radius-control)] bg-primary px-4 text-sm font-medium text-white">
            {t('goCourses')}
          </Link>
          <Button variant="ghost" onClick={onClose}>{t('form.cancel')}</Button>
        </div>
      </div>
    );
  }

  return (
    <form onSubmit={submit} className="rounded-[var(--radius-card)] border border-border bg-surface p-5">
      <h2 className="text-base font-semibold">{t('form.title')}</h2>
      <p className="mt-1 max-w-[640px] text-sm text-muted">{t('form.hint')}</p>
      {create.isError ? (
        <div className="mt-4">
          <Notice tone="error">{errorText(create.error)}</Notice>
        </div>
      ) : null}
      <div className="mt-4 grid gap-4 sm:grid-cols-2">
        <div>
          <label htmlFor="issue-course" className="mb-2 block text-sm font-medium">{t('form.course')}</label>
          <select
            id="issue-course"
            name="courseId"
            required
            disabled={courses.isPending}
            value={selected?.id ?? ''}
            onChange={(event) => setCourseId(event.target.value)}
            className={SELECT_CLASS}
          >
            {courseList.map((course) => (
              <option key={course.id} value={course.id}>
                {course.source === 'LIBRARY' ? t('form.libraryCourse', { title: course.title ?? '' }) : course.title}
              </option>
            ))}
          </select>
        </div>
        <TextField
          label={t('form.quantity')}
          name="quantity"
          type="number"
          inputMode="numeric"
          min={1}
          max={options.maxPerBatch}
          required
          value={Number.isFinite(quantity) ? quantity : ''}
          onChange={(e) => setQuantity(e.target.valueAsNumber)}
          hint={t('form.quantityHint', { max: format.number(options.maxPerBatch ?? 0) })}
        />
        <div>
          <label htmlFor="issue-months" className="mb-2 block text-sm font-medium">{t('form.duration')}</label>
          <select id="issue-months" value={months} onChange={(e) => setMonths(Number(e.target.value))} className={SELECT_CLASS}>
            {DURATIONS.map((n) => (
              <option key={n} value={n}>{t('months', { n })}</option>
            ))}
          </select>
        </div>
        <div>
          <label htmlFor="issue-validity" className="mb-2 block text-sm font-medium">{t('form.validity')}</label>
          <select id="issue-validity" name="validityFrom" defaultValue="ACTIVATION" className={SELECT_CLASS}>
            <option value="ACTIVATION">{t('form.fromActivation')}</option>
            <option value="ISSUE">{t('form.fromIssue')}</option>
          </select>
        </div>
        <TextField className="sm:col-span-2" label={t('form.label')} name="label" maxLength={100} autoComplete="off" hint={t('form.labelHint')} />
      </div>

      <p className={`num mt-4 text-sm ${notEnough ? 'text-negative' : 'text-muted'}`} role={notEnough ? 'alert' : undefined}>
        {notEnough
          ? t('form.notEnough', { total: format.number(cost), balance: format.number(balance) })
          : t('form.cost', { total: format.number(cost), per: perCode, balance: format.number(balance), after: format.number(balance - cost) })}
      </p>
      <div className="mt-4 flex justify-end gap-2">
        <Button variant="ghost" onClick={onClose}>{t('form.cancel')}</Button>
        <Button type="submit" variant="primary" pending={create.isPending} disabled={notEnough || courses.isPending || !(quantity >= 1)}>
          {t('form.submit', { quantity: Number.isFinite(quantity) ? quantity : 0 })}
        </Button>
      </div>
      {courses.isError ? <div className="mt-3"><Notice tone="error">{errorText(courses.error)}</Notice><Button className="mt-2" onClick={() => courses.refetch()}>{tCommon('retry')}</Button></div> : null}
    </form>
  );
}
