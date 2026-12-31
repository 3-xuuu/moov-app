'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { usePathname, useRouter, useSearchParams } from 'next/navigation';
import { Button } from '@/shared/ui/Button';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { LoadError } from '@/shared/ui/LoadError';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useShellCrumb } from '@/shared/ui/shellCrumb';
import { useCourseTree } from '../courseTree';
import { COURSE_LANGUAGES, isCourseLanguage, type CourseLanguage } from '../languages';
import { DEFAULT_COURSE_MAX_ACTIVITIES, useCourseJob, useStartTranslate } from './aiCourse';
import { PROJECT_TYPES, TRANSLATE_TYPES, useAiStatus } from './aiGenerate';
import { CourseJobPanel } from './CourseJobPanel';

/**
 * Thêm ngôn ngữ cho khoá bằng AI (Figma V6-05, B19b, V83): AI dịch từng bài tập rồi bản dịch được GHI VÀO CHÍNH khoá này (cùng cấu trúc, mã và tiến độ),
 * không tạo khoá mới. Ngôn ngữ đích là ngôn ngữ (vi, en) khoá chưa có. Khoá ngoại ngữ chỉ dịch phần hướng dẫn. Là một trang (không phải hộp thoại)
 * để mã job và ngôn ngữ đích nằm trên URL (`?job=`, `to=`): đang dịch mà tải lại trang vẫn thấy tiến độ. Bài loại AI chưa dịch được và bài AI dịch lỗi
 * chưa có bản dịch (app phát chữ gốc). Cùng lượt, AI dịch tên khoá, mô tả, chương, bài học và phần giới thiệu khoá còn trống; ô AI chưa dịch được thì giáo viên nhập tay.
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
        <LoadError error={tree.error} onRetry={() => tree.refetch()} />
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

  const from: CourseLanguage = course.teachingLanguage === 'vi' ? 'vi' : 'en';
  const have = course.languages ?? [from];
  const missing = COURSE_LANGUAGES.filter((language) => !have.includes(language));
  // Đích: ngôn ngữ trên URL (job đang xem, hay "dịch lại" một ngôn ngữ đã có), không thì ngôn ngữ đầu tiên khoá chưa có. Không bao giờ là ngôn ngữ gốc.
  const requested = params.get('to');
  const asked: CourseLanguage | null = isCourseLanguage(requested) ? requested : null;
  const to: CourseLanguage | null = asked && asked !== from ? asked : (missing[0] ?? COURSE_LANGUAGES.find((language) => language !== from) ?? null);
  const retranslating = to != null && have.includes(to);
  const activities = (course.modules ?? []).flatMap((module) => (module.lessons ?? []).flatMap((lesson) => lesson.activities ?? []));
  const hasProjects = activities.some((activity) => PROJECT_TYPES.includes(activity.type ?? ''));
  const translatable = activities.filter((activity) => TRANSLATE_TYPES.includes(activity.type ?? '')).length;
  const max = status.data.courseMaxActivities ?? DEFAULT_COURSE_MAX_ACTIVITIES;
  const problem = activities.length === 0 ? 'empty' : activities.length > max ? 'tooLarge' : null;
  const instructionsOnly = course.subject === 'LANGUAGE';

  const data = job.data;
  // Job không phải của khoá này (hay `?job=` hỏng): bỏ qua và cho dịch như chưa có job.
  const mine = data != null && data.kind === 'TRANSLATE' && data.sourceCourseId === courseId;
  const wrong = jobId != null && !mine && (job.isError || data != null);
  const waiting = jobId != null && data == null && job.isPending;

  async function begin() {
    if (!to) return;
    const created = await start.mutateAsync(to);
    router.replace(`${pathname}?job=${created.id}&to=${to}`, { scroll: false });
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
      {to ? <p className="mt-1 max-w-[62ch] text-sm text-muted">{t('subtitle', { from: tLang(from), to: tLang(to) })}</p> : null}

      <div className="mt-6 max-w-2xl">
        {waiting ? <p className="text-sm text-muted">{tCommon('loading')}</p> : null}
        {mine && data ? (
          <CourseJobPanel
            job={data}
            openHref={to ? `/admin/courses/${courseId}/languages/${to}` : `/admin/courses/${courseId}`}
            onRestart={() => router.replace(pathname, { scroll: false })}
            restartLabel={data.status === 'FAILED' ? t('retry') : t('restart')}
          />
        ) : null}

        {!mine && !waiting && !to ? <Notice tone="info">{t('allLanguages')}</Notice> : null}
        {!mine && !waiting && to ? (
          <section aria-labelledby="translate-plan" className="flex flex-col gap-4">
            {wrong ? <Notice tone="warning">{job.isError ? errorText(job.error) : t('wrongJob')}</Notice> : null}
            <label className="flex max-w-xs flex-col gap-1.5 text-sm font-medium">
              {t('target')}
              <select
                className="h-11 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base font-normal focus-visible:outline-2 focus-visible:outline-accent"
                value={to}
                disabled={start.isPending}
                onChange={(e) => router.replace(`${pathname}?to=${e.target.value}`, { scroll: false })}
              >
                {COURSE_LANGUAGES.filter((language) => language !== from).map((language) => (
                  <option key={language} value={language}>
                    {tLang(language)}
                  </option>
                ))}
              </select>
            </label>
            <h2 id="translate-plan" className="text-base font-semibold">
              {t('plan.title', { from: tLang(from), to: tLang(to) })}
            </h2>
            <ul className="flex list-disc flex-col gap-1.5 pl-5 text-sm">
              <li>{t('plan.sameCourse')}</li>
              {retranslating ? <li>{t('plan.retranslate')}</li> : null}
              <li>{t(instructionsOnly ? 'plan.scopeInstructions' : 'plan.scopeAll')}</li>
              <li>{t('plan.counts', { total: activities.length, translatable, kept: activities.length - translatable })}</li>
              <li>{t('plan.kept')}</li>
              {hasProjects ? <li>{t('plan.projects')}</li> : null}
              <li>{t('plan.titles')}</li>
              <li>{t('plan.limit', { max })}</li>
            </ul>
            {problem ? <Notice tone="warning">{t(`problem.${problem}`, { max, total: activities.length })}</Notice> : null}
            {start.isError ? <ErrorNotice error={start.error} /> : null}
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
