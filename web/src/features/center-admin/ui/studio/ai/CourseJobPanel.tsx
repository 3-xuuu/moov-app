'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { Button, SECONDARY_BUTTON } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { ProgressBar } from '@/shared/ui/ProgressBar';
import { StatusPill } from '@/shared/ui/StatusPill';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useApplyCourse, type CourseJob, type JobItem } from './aiCourse';

const TONE = { PENDING: 'neutral', DONE: 'positive', KEPT: 'accent', FAILED: 'negative' } as const;

/**
 * Tiến độ của một job cả khoá (sinh bài tập của dàn bài, hay dịch khoá) và nút tạo khoá nháp khi job xong. Dùng chung cho hai màn: chỉ khác chữ
 * (theo `job.kind`). Các bài nhóm theo chương và bài học của `job.structure`. Khoá đã tạo thì thay nút bằng link mở khoá (tải lại trang sau khi
 * tạo vẫn đúng: `courseId` do api trả). Bấm "Tạo khoá" lặp lại không tạo hai khoá: api trả đúng khoá cũ.
 */
export function CourseJobPanel({ job, onRestart, restartLabel }: { job: CourseJob; onRestart?: () => void; restartLabel?: string }) {
  const t = useTranslations('centerAdmin.aiCourse.job');
  const tType = useTranslations('centerAdmin.activityType');
  const tJob = useTranslations('centerAdmin.aiGenerate.jobError');
  const errorText = useErrorMessage();
  const router = useRouter();
  const apply = useApplyCourse(job.id);
  const kind = job.kind === 'TRANSLATE' ? 'TRANSLATE' : 'COURSE';
  const running = job.status === 'PENDING' || job.status === 'RUNNING';
  const kept = job.items.filter((item) => item.status === 'KEPT').length;
  const failure = job.status === 'FAILED' ? (job.errorCode ?? 'FAILED') : null;

  async function create() {
    const result = await apply.mutateAsync();
    router.push(`/admin/courses/${result.courseId}`);
  }

  const modules = job.structure?.modules ?? [];
  const itemRow = (item: JobItem) => (
    <li key={item.index} className="flex items-start justify-between gap-3 px-4 py-2.5">
      <span className="min-w-0">
        <span className="block break-words text-sm">{item.title}</span>
        <span className="block text-xs text-muted">{tType.has(item.type) ? tType(item.type) : item.type}</span>
        {item.errorCode ? <span className="mt-0.5 block text-xs text-negative">{tJob.has(item.errorCode) ? tJob(item.errorCode) : tJob('FAILED')}</span> : null}
      </span>
      <StatusPill tone={TONE[item.status]}>{t(item.status === 'DONE' ? `item.DONE.${kind}` : `item.${item.status}`)}</StatusPill>
    </li>
  );

  return (
    <div className="flex flex-col gap-4" aria-live="polite">
      {running ? (
        <div className="rounded-[var(--radius-card)] bg-accent-soft px-4 py-3 text-accent-ink">
          <p className="text-sm font-medium">{t(`running.${kind}`, { done: job.done, total: job.total })}</p>
          <div className="mt-2">
            <ProgressBar done={job.done} total={job.total} label={t('progress')} trackClass="h-2 bg-surface" />
          </div>
          <p className="mt-2 text-xs">{t('stay')}</p>
        </div>
      ) : null}

      {failure ? <Notice tone="error">{tJob.has(failure) ? tJob(failure) : tJob('FAILED')}</Notice> : null}

      {job.status === 'DONE' ? (
        <>
          <Notice tone={job.failed > 0 ? 'warning' : 'success'}>
            {job.courseId ? t('applied') : t(`done.${kind}`, { done: job.done, total: job.total })}
            {job.failed > 0 ? <span className="mt-1 block">{t(`someFailed.${kind}`, { n: job.failed })}</span> : null}
          </Notice>
          {kind === 'TRANSLATE' && kept > 0 ? <Notice tone="info">{t('kept', { n: kept })}</Notice> : null}
        </>
      ) : null}

      {modules.length > 0 ? (
        <div className="flex flex-col gap-4">
          {modules.map((module, m) => (
            <section key={`${m}:${module.title}`} className="rounded-[var(--radius-card)] border border-control bg-surface">
              <h3 className="px-4 pt-3 text-sm font-semibold">{module.title}</h3>
              {module.lessons.map((lesson, l) => {
                const items = job.items.filter((item) => item.module === m && item.lesson === l);
                if (items.length === 0) return null;
                const done = items.filter((item) => item.status === 'DONE' || item.status === 'KEPT').length;
                return (
                  <div key={`${l}:${lesson.title}`} className="mt-2">
                    <div className="flex items-baseline justify-between gap-3 bg-raised px-4 py-1.5">
                      <h4 className="min-w-0 break-words text-[13px] font-medium">{lesson.title}</h4>
                      <span className="flex-none text-xs tabular-nums text-muted">
                        {done}/{items.length}
                      </span>
                    </div>
                    <ul className="divide-y divide-control">{items.map(itemRow)}</ul>
                  </div>
                );
              })}
              <div className="h-2" />
            </section>
          ))}
        </div>
      ) : job.items.length > 0 ? (
        <ul className="divide-y divide-control rounded-[var(--radius-card)] border border-control bg-surface">{job.items.map(itemRow)}</ul>
      ) : null}

      {apply.isError ? <Notice tone="error">{errorText(apply.error)}</Notice> : null}

      <div className="flex flex-wrap items-center gap-3">
        {job.status === 'DONE' && job.courseId ? (
          <Link href={`/admin/courses/${job.courseId}`} className={`inline-flex h-10 items-center justify-center rounded-[var(--radius-control)] px-4 text-sm font-medium ${SECONDARY_BUTTON}`}>
            {t('open')}
          </Link>
        ) : null}
        {job.status === 'DONE' && !job.courseId ? (
          <Button variant="primary" pending={apply.isPending} onClick={() => void create().catch(() => undefined)}>
            {apply.isPending ? t('applying') : t(`apply.${kind}`)}
          </Button>
        ) : null}
        {(failure || job.status === 'DONE') && onRestart && !job.courseId ? (
          <Button onClick={onRestart} disabled={apply.isPending}>
            {restartLabel}
          </Button>
        ) : null}
        {job.status === 'DONE' && !job.courseId ? <span className="text-xs text-muted">{t(`applyHint.${kind}`)}</span> : null}
      </div>
    </div>
  );
}
