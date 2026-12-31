'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { Button, SECONDARY_BUTTON } from '@/shared/ui/Button';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { Notice } from '@/shared/ui/Notice';
import { SourceCutNotice } from './SourceCutNotice';
import { ProgressBar } from '@/shared/ui/ProgressBar';
import { StatusPill } from '@/shared/ui/StatusPill';
import { useLeaveGuard } from '@/shared/useLeaveGuard';
import { FailureActions, NoRetryNote, OFF_TOPIC, useFailureText } from './FailureActions';
import { cancelAiJob, useApplyCourse, useCancelJob, useRetryJob, type CourseJob, type JobItem } from './aiCourse';
import { RetryTypeSelect, TYPE_ERRORS, useRetryTypes } from './RetryType';
import { clock, Spinner, useElapsed, useEtaSeconds } from './aiWait';

const TONE = { PENDING: 'neutral', DONE: 'positive', KEPT: 'accent', FAILED: 'negative' } as const;

/**
 * Tiến độ của một job cả khoá (sinh bài tập của dàn bài, hay dịch khoá) và nút tạo khoá nháp khi job xong. Dùng chung cho hai màn: chỉ khác chữ
 * (theo `job.kind`). Các bài nhóm theo chương và bài học của `job.structure`. Khoá đã tạo thì thay nút bằng link mở khoá (tải lại trang sau khi
 * tạo vẫn đúng: `courseId` do api trả). Bấm "Tạo khoá" lặp lại không tạo hai khoá: api trả đúng khoá cũ.
 */
export function CourseJobPanel({ job, onRestart, restartLabel, openHref }: { job: CourseJob; onRestart?: () => void; restartLabel?: string; /** Nơi mở kết quả đã áp dụng; mặc định là khoá của job (job dịch ghi vào chính khoá gốc nên màn dịch đưa tới bản dịch). */ openHref?: string }) {
  const t = useTranslations('centerAdmin.aiCourse.job');
  const tIntro = useTranslations('centerAdmin.studio.intro');
  const tType = useTranslations('centerAdmin.activityType');
  const failureText = useFailureText();
  const tLeave = useTranslations('centerAdmin.aiLeave');
  const router = useRouter();
  const apply = useApplyCourse(job.id);
  const kind = job.kind === 'TRANSLATE' ? 'TRANSLATE' : job.kind === 'EXAM' ? 'EXAM' : job.targetCourseId ? 'APPEND' : 'COURSE';
  const retry = useRetryJob(job.id);
  const canRetry = job.status === 'DONE' && !job.courseId;
  const retryTypes = useRetryTypes(job.id);
  // "Soạn lại mọi bài lỗi" bỏ qua bài phải đổi chủ đề hay bỏ tài liệu: chúng có nút riêng.
  const retryable = canRetry ? job.items.filter((item) => item.retryable && item.errorReason !== OFF_TOPIC) : [];
  // Đề AI tạo mở thẳng ở màn soạn đề; các loại khác mở khoá (hay nơi `openHref` chỉ).
  const examHref = (courseId: string, lessonId: string | null | undefined) => (lessonId ? `/admin/courses/${courseId}/exams/${lessonId}` : `/admin/courses/${courseId}`);
  const running = job.status === 'PENDING' || job.status === 'RUNNING';
  const kept = job.items.filter((item) => item.status === 'KEPT').length;
  const failure = job.status === 'FAILED' ? (job.errorCode ?? 'FAILED') : null;
  // Lý do riêng chỉ cho job soạn bài của dàn bài: câu chỉ cách đổi dạng, đổi chủ đề, mà đề thi và dịch khoá không có các bước đó.
  const guided = kind === 'COURSE' || kind === 'APPEND';
  const reasonOf = (item: JobItem | undefined) => (guided ? item?.errorReason : null);
  const failureReason = reasonOf(job.items.find((item) => item.errorCode === failure && item.errorReason));
  const stop = useCancelJob(job.id);
  const seconds = useElapsed(job.createdAt, running);
  // Ước tính chỉ tính mục tốn thời gian AI: mục giữ nguyên (KEPT) api đánh dấu ngay, không gọi AI.
  const processed = job.items.filter((item) => item.status === 'DONE' || item.status === 'FAILED').length;
  const remaining = job.items.filter((item) => item.status === 'PENDING').length;
  const left = useEtaSeconds(processed, remaining, running);
  // Dịch khoá làm phần tên khoá, chương, bài học TRƯỚC các bài: lúc đó chưa có bài nào xong nhưng AI đang chạy, nên hiện riêng để thanh không trông như đứng yên.
  const namesPhase = kind === 'TRANSLATE' && job.titles > 0 && job.titlesDone < job.titles && job.items.every((item) => item.status === 'PENDING');
  const firstPending = job.items.find((item) => item.status === 'PENDING')?.index;
  // AI đang chạy thì không được rời trang: hỏi lại, và rời thì dừng job (không để AI chạy tiếp tốn tiền mà không ai nhận kết quả).
  useLeaveGuard(running, tLeave('warning'), () => cancelAiJob(job.id));

  async function create() {
    const result = await apply.mutateAsync();
    const target = openHref ?? (kind === 'EXAM' ? examHref(result.courseId, result.lessonId) : `/admin/courses/${result.courseId}`);
    // AI trả nhiều chữ hơn số ô ghi được: màn bản dịch (nơi giáo viên tới) báo số còn lại, vì trang này rời đi ngay.
    const unsaved = kind === 'TRANSLATE' ? job.titlesDone - result.titles : 0;
    router.push(unsaved > 0 ? `${target}?unsaved=${unsaved}` : target);
  }

  const modules = job.structure?.modules ?? [];
  const itemRow = (item: JobItem) => (
    <li key={item.index} className="flex flex-wrap items-start justify-between gap-x-3 gap-y-2 px-4 py-2.5">
      <span className="min-w-0 flex-1 basis-48">
        <span className="block break-words text-sm">{item.title}</span>
        <span className="block text-xs text-muted">{tType.has(item.type) ? tType(item.type) : item.type}</span>
        {item.errorCode ? <span className="mt-0.5 block text-xs text-negative">{failureText(item.errorCode, reasonOf(item))}</span> : null}
        {canRetry && guided && item.errorCode ? <NoRetryNote item={item} /> : null}
      </span>
      <span className="flex max-w-full flex-wrap items-center justify-end gap-2">
        {canRetry && item.retryable && item.errorReason !== OFF_TOPIC ? (
          <>
            <RetryTypeSelect item={item} name={item.title} value={retryTypes.typeOf(item)} disabled={retry.isPending || apply.isPending} onChange={(type) => retryTypes.pick(item.index, type)} />
            <Button variant="ghost" aria-label={t('retryItem', { title: item.title })} disabled={retry.isPending || apply.isPending} onClick={() => retry.mutate({ items: [item.index], types: retryTypes.changes([item]) })}>
              {t('retry')}
            </Button>
          </>
        ) : null}
        {running && item.index === firstPending ? <Spinner size="sm" /> : null}
        <StatusPill tone={TONE[item.status]}>{t(item.status === 'DONE' ? `item.DONE.${kind}` : `item.${item.status}`)}</StatusPill>
      </span>
      {canRetry ? <FailureActions item={item} name={item.title} disabled={retry.isPending || apply.isPending} onRetry={retry.mutate} /> : null}
    </li>
  );

  return (
    <div className="flex flex-col gap-4" aria-live="polite">
      {running ? (
        <div className="rounded-[var(--radius-card)] bg-accent-soft px-4 py-3 text-accent-ink">
          <div className="flex items-center gap-3">
            <Spinner />
            <p className="min-w-0 text-sm font-medium">{t(`running.${kind}`, { done: job.done, total: job.total })}</p>
          </div>
          <div className="mt-2">
            <ProgressBar done={job.done} total={job.total} label={t('progress')} trackClass="h-2 bg-surface" />
          </div>
          {namesPhase ? <p className="mt-2 text-xs">{t('namesPhase', { done: job.titlesDone, total: job.titles })}</p> : null}
          {/* aria-hidden: đồng hồ đổi mỗi giây, không để trình đọc màn hình đọc theo (vùng đọc là cả khối này). */}
          <p aria-hidden="true" className="mt-2 text-xs tabular-nums">
            {t('elapsed', { time: clock(seconds) })}
            {left != null ? ` · ${t('left', { time: clock(left) })}` : ''}
          </p>
          <p className="mt-1 text-xs">{t('stay')}</p>
          <div className="mt-3">
            <Button pending={stop.isPending} onClick={() => stop.mutate()}>
              {t('stop')}
            </Button>
            {stop.isError ? <ErrorNotice error={stop.error} /> : null}
          </div>
        </div>
      ) : null}

      {failure ? (
        <Notice tone="error">
          {failureText(failure, failureReason)}
          {/* Mọi bài đều hỏng thì api không cho soạn lại từng bài: chỉ còn cách lập lại dàn bài với dạng khác. */}
          {guided && !failureReason && TYPE_ERRORS.includes(failure) ? <span className="mt-1 block">{t('tryOtherType')}</span> : null}
        </Notice>
      ) : null}
      <SourceCutNotice cuts={job.sourceCut} />

      {job.status === 'DONE' ? (
        <>
          <Notice tone={job.failed > 0 ? 'warning' : 'success'}>
            {job.courseId ? t(`applied.${kind}`) : t(`done.${kind}`, { done: job.done, total: job.total })}
            {job.failed > 0 ? <span className="mt-1 block">{t(`someFailed.${kind}`, { n: job.failed })}</span> : null}
          </Notice>
          {retryable.length > 0 ? (
            <div className="flex flex-wrap items-center gap-3">
              <Button pending={retry.isPending} disabled={apply.isPending} onClick={() => retry.mutate({ types: retryTypes.changes(retryable) })}>
                {t('retryAll', { n: retryable.length })}
              </Button>
              <span className="text-xs text-muted">{t('retryHint')}</span>
            </div>
          ) : null}
          {retry.isError ? <ErrorNotice error={retry.error} /> : null}
          {kind === 'TRANSLATE' && kept > 0 ? <Notice tone="info">{t('kept', { n: kept })}</Notice> : null}
          {kind === 'TRANSLATE' && job.titles > 0 ? (
            <Notice tone={job.titlesDone < job.titles ? 'warning' : 'info'}>
              {t('titles', { done: job.titlesDone, total: job.titles })}
              {job.titlesDone < job.titles ? <span className="mt-1 block">{t('titlesMissing')}</span> : null}
            </Notice>
          ) : null}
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

      {apply.isError ? <ErrorNotice error={apply.error} /> : null}

      <div className="flex flex-wrap items-center gap-3">
        {job.status === 'DONE' && job.courseId ? (
          <Link href={openHref ?? (kind === 'EXAM' ? examHref(job.courseId, job.lessonId) : `/admin/courses/${job.courseId}`)} className={`inline-flex h-10 items-center justify-center rounded-[var(--radius-control)] px-4 text-sm font-medium ${SECONDARY_BUTTON}`}>
            {t(kind === 'APPEND' ? 'openAppended' : 'open')}
          </Link>
        ) : null}
        {job.status === 'DONE' && !job.courseId ? (
          <Button variant="primary" pending={apply.isPending} disabled={retry.isPending} onClick={() => void create().catch(() => undefined)}>
            {apply.isPending ? t(kind === 'APPEND' ? 'appending' : 'applying') : t(`apply.${kind}`)}
          </Button>
        ) : null}
        {(failure || job.status === 'DONE') && onRestart && !job.courseId ? (
          <Button onClick={onRestart} disabled={apply.isPending}>
            {restartLabel}
          </Button>
        ) : null}
        {job.status === 'DONE' && !job.courseId ? (
          <span className="text-xs text-muted">
            {t(`applyHint.${kind}`)}
            {kind === 'TRANSLATE' && job.sourceCourseId ? (
              <>
                {' '}
                <Link href={`/admin/courses/${job.sourceCourseId}/intro`} className="font-medium text-accent-ink underline underline-offset-2">
                  {tIntro('title')}
                </Link>
              </>
            ) : null}
          </span>
        ) : null}
      </div>
    </div>
  );
}
