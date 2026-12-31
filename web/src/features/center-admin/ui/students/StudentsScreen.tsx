'use client';

import { useQuery } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useSearchParams } from 'next/navigation';
import { useState } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { LoadError } from '@/shared/ui/LoadError';
import { Notice } from '@/shared/ui/Notice';
import { ProgressBar } from '@/shared/ui/ProgressBar';
import { useReplaceQuery } from '@/shared/useReplaceQuery';
import { COURSES_KEY } from '../CoursesScreen';
import { StudentAvatarMark } from './StudentAvatarMark';
import { ResetLoginDialog } from './ResetLoginDialog';
import { PAGE_SIZE, useExportJob, useRequestExport, useStudentRows, type StatusFilter, type StudentRow } from './queries';

type CoursePage = components['schemas']['PageResponseCourseView'];

const FILTERS: StatusFilter[] = ['ALL', 'ACTIVE', 'EXPIRED'];

/**
 * Học sinh (Figma V5-10; api B6): mỗi dòng là một lượt học (một học sinh trong một khoá), hạn xa nhất trước. Lọc theo khoá
 * và trạng thái hạn, xuất Excel bằng job nền. Học sinh không có tên thật: biệt danh, liên hệ dạng che và nhãn lô. Khác Figma:
 * không có ô tìm (api chưa tìm theo liên hệ), không có lọc "sắp hết hạn" và "không học 7 ngày".
 */
export function StudentsScreen() {
  const t = useTranslations('centerAdmin.students');
  // Bộ lọc và trang nằm trên URL (?course=&status=&page=): mở một học sinh rồi quay lại thì danh sách giữ nguyên chỗ cũ.
  const params = useSearchParams();
  const replaceQuery = useReplaceQuery();
  const courseId = params.get('course');
  const statusParam = params.get('status');
  const status: StatusFilter = FILTERS.find((filter) => filter === statusParam) ?? 'ALL';
  const page = Math.max(0, Math.floor(Number(params.get('page') ?? 0)) || 0);
  const update = (next: { course?: string | null; status?: StatusFilter; page: number }) =>
    replaceQuery((query) => {
      if (next.course !== undefined) {
        if (next.course) query.set('course', next.course);
        else query.delete('course');
      }
      if (next.status) query.set('status', next.status);
      if (next.page > 0) query.set('page', String(next.page));
      else query.delete('page');
    });
  const rows = useStudentRows(courseId, status, page);
  // Cùng key và hình dạng với form tạo lô mã: khoá riêng và khoá kho đã thêm.
  const courses = useQuery({
    queryKey: [...COURSES_KEY, 'select'],
    queryFn: () => api.get<CoursePage>('/api/admin/courses', { size: 100, includeLibrary: true }),
  });
  const total = rows.data?.total ?? 0;
  // Giữ ở đây, không ở dòng: danh sách đọc lại (hay đổi trang) không được làm mất hộp đang hiện mật khẩu tạm.
  const [resetting, setResetting] = useState<{ studentId: string; name: string } | null>(null);
  const pages = Math.max(1, Math.ceil(total / PAGE_SIZE));

  return (
    <div className="flex flex-col gap-5">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <h1 className="text-2xl leading-8 font-bold">{t('title')}</h1>
          <p className="mt-1 text-sm text-muted">{rows.data ? t('subtitle', { count: total }) : ' '}</p>
        </div>
        {/* key theo bộ lọc: đổi bộ lọc thì bỏ link tải của lần xuất trước (file đó theo bộ lọc cũ). */}
        <ExportPanel key={`${courseId ?? 'all'}-${status}`} courseId={courseId} status={status} />
      </div>

      <div className="flex flex-wrap items-center gap-2">
        <label htmlFor="students-course" className="sr-only">
          {t('course')}
        </label>
        <select
          id="students-course"
          value={courseId ?? ''}
          onChange={(event) => update({ course: event.target.value || null, page: 0 })}
          className="h-10 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-sm"
        >
          <option value="">{t('allCourses')}</option>
          {(courses.data?.items ?? []).map((course) => (
            <option key={course.id} value={course.id}>
              {course.title}
            </option>
          ))}
        </select>
        <div role="group" aria-label={t('status')} className="flex flex-wrap gap-2">
          {FILTERS.map((filter) => (
            <button
              key={filter}
              type="button"
              aria-pressed={status === filter}
              onClick={() => update({ status: filter, page: 0 })}
              className={`h-10 rounded-full border px-4 text-sm font-medium focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${
                status === filter ? 'border-primary bg-primary text-white' : 'border-control bg-surface text-ink hover:bg-raised'
              }`}
            >
              {t(`filter.${filter}`)}
            </button>
          ))}
        </div>
      </div>

      {rows.isError ? <LoadError error={rows.error} onRetry={() => rows.refetch()} /> : null}
      <div className="overflow-x-auto rounded-[var(--radius-card)] border border-border bg-surface">
        <table className="w-full min-w-[860px] text-sm">
          <thead>
            <tr className="border-b border-border text-left text-xs text-muted">
              <th scope="col" className="px-4 py-3 font-medium">{t('col.student')}</th>
              <th scope="col" className="px-4 py-3 font-medium">{t('col.course')}</th>
              <th scope="col" className="px-4 py-3 font-medium">{t('col.accessEnd')}</th>
              <th scope="col" className="px-4 py-3 font-medium">{t('col.lastActivity')}</th>
              <th scope="col" className="px-4 py-3 text-right font-medium">{t('col.streak')}</th>
              <th scope="col" className="px-4 py-3 text-right font-medium">{t('col.xp')}</th>
              <th scope="col" className="px-4 py-3 font-medium">{t('col.progress')}</th>
            </tr>
          </thead>
          <tbody>
            {(rows.data?.items ?? []).map((row) => (
              <Row key={`${row.studentId}-${row.courseId}`} row={row} back={params.toString()} onReset={(name) => setResetting({ studentId: row.studentId ?? '', name })} />
            ))}
          </tbody>
        </table>
        {rows.isPending ? <p className="px-4 py-4 text-sm text-muted">…</p> : null}
        {rows.isSuccess && total === 0 ? <p className="px-4 py-6 text-sm text-muted">{t('empty')}</p> : null}
      </div>

      <div className="flex flex-wrap items-center justify-between gap-3">
        <p className="text-sm text-muted">{t('masked')}</p>
        {pages > 1 ? (
          <nav aria-label={t('paging')} className="flex items-center gap-2">
            <Button disabled={page === 0} onClick={() => update({ page: page - 1 })}>
              {t('prev')}
            </Button>
            <span className="num text-sm text-muted">{t('page', { page: page + 1, pages })}</span>
            <Button disabled={page + 1 >= pages} onClick={() => update({ page: page + 1 })}>
              {t('next')}
            </Button>
          </nav>
        ) : null}
      </div>
      {resetting ? <ResetLoginDialog studentId={resetting.studentId} name={resetting.name} onClose={() => setResetting(null)} /> : null}
    </div>
  );
}

/** @param back bộ lọc hiện tại của danh sách, gửi sang trang chi tiết để nút quay lại về đúng chỗ */
function Row({ row, back, onReset }: { row: StudentRow; back: string; onReset: (name: string) => void }) {
  const t = useTranslations('centerAdmin.students');
  const format = useFormatter();
  const name = row.nickname ?? row.contact ?? '';
  const done = row.activitiesDone ?? 0;
  const totalActivities = row.activitiesTotal ?? 0;
  const percent = totalActivities > 0 ? Math.round((done / totalActivities) * 100) : 0;
  const href = `/admin/students/${row.studentId}/${row.courseId}${back ? `?back=${encodeURIComponent(back)}` : ''}`;
  const date = (value: string | undefined) => (value ? format.dateTime(new Date(value), { day: '2-digit', month: '2-digit', year: 'numeric' }) : '—');

  return (
    <tr className="border-b border-rule last:border-b-0 hover:bg-raised">
      <td className="px-4 py-3">
        <Link href={href} className="flex items-center gap-3 rounded focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent">
          <span aria-hidden="true" className="grid size-9 shrink-0 place-items-center rounded-full bg-accent-soft text-xs font-bold text-accent-ink">
            <StudentAvatarMark nickname={row.nickname} />
          </span>
          <span className="min-w-0">
            <span className="block truncate font-semibold text-ink">{name}</span>
            <span className="num block truncate text-xs text-muted">{row.nickname ? row.contact : (row.classLabel ?? '')}</span>
          </span>
        </Link>
        {/* Bé chưa có email bố mẹ và tự tạo tài khoản ở trung tâm này (api quyết). Ngoài Link: bấm nút không mở trang chi tiết. */}
        {row.canResetLogin ? (
          <Button className="mt-2 min-h-11" onClick={() => onReset(name)}>
            {t('login.open')}
          </Button>
        ) : null}
      </td>
      <td className="px-4 py-3">{row.courseTitle}</td>
      <td className="num px-4 py-3">
        {row.expired ? (
          <span className="rounded-full bg-pill-negative-bg px-2 py-0.5 text-xs font-medium text-pill-negative-ink">
            {t('expiredOn', { date: date(row.accessEnd) })}
          </span>
        ) : (
          date(row.accessEnd)
        )}
      </td>
      <td className="num px-4 py-3">
        {/* Ngày rồi giờ ("14/11 09:12"): một lần format cả hai thì vi-VN đặt giờ trước và nối ngày bằng gạch. */}
        {row.lastActivityAt
          ? `${format.dateTime(new Date(row.lastActivityAt), { day: '2-digit', month: '2-digit' })} ${format.dateTime(new Date(row.lastActivityAt), { hour: '2-digit', minute: '2-digit' })}`
          : '—'}
      </td>
      <td className="num px-4 py-3 text-right">{row.streak ? row.streak : '—'}</td>
      <td className="num px-4 py-3 text-right">{format.number(row.xp ?? 0)}</td>
      <td className="px-4 py-3">
        <span className="flex items-center gap-2">
          <span className="w-24">
            <ProgressBar done={done} total={totalActivities} label={t('progressOf', { name })} trackClass="h-1.5 bg-accent-track" />
          </span>
          <span className="num w-10 text-right text-xs">{percent}%</span>
        </span>
      </td>
    </tr>
  );
}

/**
 * Nút "Xuất Excel" và trạng thái của job vừa tạo: đang dựng, xong (nút tải), lỗi (quá lớn thì gợi ý lọc theo khoá). Trạng thái
 * chỉ đọc từ job (không từ phản hồi lúc tạo): đọc job lỗi thì báo lỗi và cho thử lại, không kẹt ở "đang dựng".
 */
function ExportPanel({ courseId, status }: { courseId: string | null; status: StatusFilter }) {
  const t = useTranslations('centerAdmin.students');
  const format = useFormatter();
  const request = useRequestExport();
  const [jobId, setJobId] = useState<string | null>(null);
  const job = useExportJob(jobId);
  const state = job.data?.status;
  const running = jobId !== null && !job.isError && (state === undefined || state === 'PENDING' || state === 'RUNNING');
  const busy = request.isPending || running;

  // URL ký sống 10 phút: đọc lại job ngay lúc bấm để có URL mới, kể cả khi file xong từ lâu.
  async function download() {
    const fresh = await job.refetch();
    if (fresh.data?.downloadUrl) window.location.assign(fresh.data.downloadUrl);
  }

  return (
    <div className="flex flex-col items-end gap-2">
      <Button
        pending={busy}
        disabled={busy}
        onClick={() => request.mutate({ courseId, filter: status }, { onSuccess: (created) => setJobId(created.id ?? null) })}
      >
        {t('export')}
      </Button>
      {request.isError ? <ErrorNotice error={request.error} /> : null}
      {running ? <p className="text-sm text-muted">{t('exportRunning')}</p> : null}
      {job.isError ? (
        <LoadError error={job.error} onRetry={() => void job.refetch()} />
      ) : null}
      {state === 'DONE' ? (
        <Button variant="ghost" pending={job.isFetching} onClick={() => void download()} className="text-accent underline">
          {t('exportDone', { rows: format.number(job.data?.rowCount ?? 0) })}
        </Button>
      ) : null}
      {state === 'FAILED' ? <Notice tone="error">{job.data?.errorCode === 'TOO_LARGE' ? t('exportTooLarge') : t('exportFailed')}</Notice> : null}
      {state === 'EXPIRED' ? <Notice tone="error">{t('exportExpired')}</Notice> : null}
    </div>
  );
}
