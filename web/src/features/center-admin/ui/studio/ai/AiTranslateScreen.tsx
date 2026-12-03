'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { usePathname, useRouter, useSearchParams } from 'next/navigation';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useShellCrumb } from '@/shared/ui/shellCrumb';
import { useCourseTree } from '../courseTree';
import { DEFAULT_COURSE_MAX_ACTIVITIES, useCourseJob, useStartTranslate } from './aiCourse';
import { TRANSLATE_TYPES, useAiStatus } from './aiGenerate';
import { CourseJobPanel } from './CourseJobPanel';

type Language = 'vi' | 'en';

/**
 * Dịch khoá bằng AI (Figma V6-05, B19b): tạo khoá NHÁP MỚI cùng cấu trúc, mỗi bài tập được AI dịch sang ngôn ngữ còn lại (vi ↔ en); khoá gốc không đổi.
 * Là một trang (không phải hộp thoại) để mã job nằm trên URL (`?job=`): đang dịch mà tải lại trang vẫn thấy tiến độ. Bài loại AI chưa dịch được và bài
 * AI dịch lỗi giữ nguyên bản gốc trong khoá mới; tên khoá thêm "(VI)"/"(EN)", tên chương và bài học chưa dịch (api chưa dịch được chữ lẻ).
 */
export function AiTranslateScreen({ courseId }: { courseId: string }) {
  const t = useTranslations('centerAdmin.aiTranslate');
  const tLang = useTranslations('centerAdmin.studio.languages');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const router = useRouter();
  const pathname = usePathname();
  const params = useSearchParams();
  const tree = useCourseTree(courseId);
  const status = useAiStatus();
  const start = useStartTranslate(courseId);
  const jobId = params.get('job');
  const job = useCourseJob(jobId);
  useShellCrumb(tree.data?.title);

  if (tree.isPending || status.isPending) return <p className="text-sm text-muted">{tCommon('loading')}</p>;
  if (tree.isError || !tree.data) {
    return (
      <div className="flex flex-col items-start gap-3">
        <Notice tone="error">{errorText(tree.error)}</Notice>
        <Link href="/admin/courses" className="text-sm font-medium text-accent-ink underline-offset-2 hover:underline">
          {t('backToCourses')}
        </Link>
      </div>
    );
  }
  const course = tree.data;
  if (!status.data?.available) {
    return (
      <div className="flex flex-col items-start gap-3">
        <Notice tone="info">{t('unavailable')}</Notice>
        <Link href={`/admin/courses/${courseId}`} className="text-sm font-medium text-accent-ink underline-offset-2 hover:underline">
          {t('backToCourse')}
        </Link>
      </div>
    );
  }

  const from: Language = course.teachingLanguage === 'vi' ? 'vi' : 'en';
  const to: Language = from === 'vi' ? 'en' : 'vi';
  const activities = (course.modules ?? []).flatMap((module) => (module.lessons ?? []).flatMap((lesson) => lesson.activities ?? []));
  const translatable = activities.filter((activity) => (TRANSLATE_TYPES as readonly string[]).includes(activity.type ?? '')).length;
  const max = status.data.courseMaxActivities ?? DEFAULT_COURSE_MAX_ACTIVITIES;
  const problem = activities.length === 0 ? 'empty' : activities.length > max ? 'tooLarge' : null;

  const data = job.data;
  // Job không phải của khoá này (hay `?job=` hỏng): bỏ qua và cho dịch như chưa có job.
  const mine = data != null && data.kind === 'TRANSLATE' && data.sourceCourseId === courseId;
  const wrong = jobId != null && !mine && (job.isError || data != null);
  const waiting = jobId != null && data == null && job.isPending;

  async function begin() {
    const created = await start.mutateAsync(to);
    router.replace(`${pathname}?job=${created.id}`, { scroll: false });
  }

  return (
    <div>
      <nav aria-label={t('breadcrumb')} className="flex flex-wrap items-center gap-x-2 gap-y-1 text-sm text-muted">
        <Link href="/admin/courses" className="underline-offset-2 hover:underline">
          {t('coursesCrumb')}
        </Link>
        <span aria-hidden="true">›</span>
        <Link href={`/admin/courses/${courseId}`} className="underline-offset-2 hover:underline">
          {course.title}
        </Link>
        <span aria-hidden="true">›</span>
        <b className="font-semibold text-ink">{t('crumb')}</b>
      </nav>
      <h1 className="mt-3 text-2xl font-semibold">{t('title')}</h1>
      <p className="mt-1 max-w-[62ch] text-sm text-muted">{t('subtitle', { from: tLang(from), to: tLang(to) })}</p>

      <div className="mt-6 max-w-2xl">
        {waiting ? <p className="text-sm text-muted">{tCommon('loading')}</p> : null}
        {mine && data ? (
          <CourseJobPanel job={data} onRestart={() => router.replace(pathname, { scroll: false })} restartLabel={data.status === 'FAILED' ? t('retry') : t('restart')} />
        ) : null}

        {!mine && !waiting ? (
          <section aria-labelledby="translate-plan" className="flex flex-col gap-4">
            {wrong ? <Notice tone="warning">{job.isError ? errorText(job.error) : t('wrongJob')}</Notice> : null}
            <h2 id="translate-plan" className="text-base font-semibold">
              {t('plan.title', { from: tLang(from), to: tLang(to) })}
            </h2>
            <ul className="flex list-disc flex-col gap-1.5 pl-5 text-sm">
              <li>{t('plan.newCourse', { suffix: to.toUpperCase() })}</li>
              <li>{t('plan.sourceUnchanged')}</li>
              <li>{t('plan.counts', { total: activities.length, translatable, kept: activities.length - translatable })}</li>
              <li>{t('plan.kept')}</li>
              <li>{t('plan.titles')}</li>
              <li>{t('plan.limit', { max })}</li>
            </ul>
            {problem ? <Notice tone="warning">{t(`problem.${problem}`, { max, total: activities.length })}</Notice> : null}
            {start.isError ? <Notice tone="error">{errorText(start.error)}</Notice> : null}
            <div className="flex flex-wrap items-center gap-3">
              <Button variant="primary" pending={start.isPending} disabled={problem != null} onClick={() => void begin().catch(() => undefined)}>
                {start.isPending ? t('starting') : t('start', { to: tLang(to) })}
              </Button>
              <Link href={`/admin/courses/${courseId}`} className="text-sm font-medium text-accent-ink underline-offset-2 hover:underline">
                {t('backToCourse')}
              </Link>
            </div>
          </section>
        ) : null}
      </div>
    </div>
  );
}
