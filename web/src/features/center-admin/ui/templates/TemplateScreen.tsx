'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { usePathname, useRouter, useSearchParams } from 'next/navigation';
import { subjectOf } from '@/shared/courseSubjects';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { aiTypesFor, ENGLISH_ONLY_TYPES, useAiStatus } from '../studio/ai/aiGenerate';
import { useCourseJob, useStartFromTemplate } from '../studio/ai/aiCourse';
import { CourseJobPanel } from '../studio/ai/CourseJobPanel';
import { useTemplate, useUseTemplate } from './queries';

/**
 * Xem khung của một mẫu khoá học (C2) rồi dùng: "Dùng mẫu này" dựng khoá nháp có sẵn chương, bài học và gợi ý "Làm theo mẫu" (giáo viên tự điền bài), hoặc "Nhờ AI soạn theo mẫu"
 * (chỉ hiện khi AI bật): job sinh bài theo khung, mã job nằm trên URL (`?job=`) nên tải lại trang không mất; tiến độ và nút "Tạo khoá" dùng lại `CourseJobPanel`.
 * Loại bài AI không sinh được vẫn nằm trong khoá nháp làm gợi ý để tự soạn.
 */
export function TemplateScreen({ templateId }: { templateId: string }) {
  const t = useTranslations('centerAdmin.templates');
  const tType = useTranslations('centerAdmin.activityType');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const router = useRouter();
  const pathname = usePathname();
  const params = useSearchParams();
  const template = useTemplate(templateId);
  const status = useAiStatus();
  const use = useUseTemplate(templateId);
  const startAi = useStartFromTemplate(templateId);
  const jobId = params.get('job');
  const job = useCourseJob(jobId);

  if (template.isPending) return <p className="text-sm text-muted">{tCommon('loading')}</p>;
  if (template.isError || !template.data) {
    return (
      <div className="flex flex-col items-start gap-3">
        <Notice tone="error">{errorText(template.error)}</Notice>
        <Link href="/admin/templates" className="text-sm font-medium text-accent-ink underline-offset-2 hover:underline">
          {t('back')}
        </Link>
      </div>
    );
  }
  const { summary, outline } = template.data;
  // Nút AI chỉ hiện khi AI bật VÀ khung có ít nhất một gợi ý thuộc loại AI soạn được (api từ chối khung chỉ có loại khác: TEMPLATE_NO_AI_ACTIVITIES).
  // Bài nói luôn bằng tiếng Anh nên api không tự soạn nó cho mẫu dạy tiếng khác ngoài môn ngôn ngữ (`StudioJobService.suitsCourse`).
  const subject = subjectOf(summary.subject);
  const english = summary.teachingLanguage === 'en' || subject === 'LANGUAGE';
  // Bài đọc to cũng chờ tới khi bật chấm phát âm.
  const aiTypes: readonly string[] = aiTypesFor('STANDARD', subject).filter((type) => (english || !ENGLISH_ONLY_TYPES.includes(type)) && (type !== 'SPEAKING' || status.data?.speakingGraded === true));
  const aiCapable = outline.modules.some((module) => module.lessons.some((lesson) => lesson.plan.some((entry) => aiTypes.includes(entry.type))));
  const aiAvailable = status.data?.available === true && aiCapable;
  const running = job.data != null && (job.data.status === 'PENDING' || job.data.status === 'RUNNING');
  const busy = use.isPending || startAi.isPending || running;

  async function createFromTemplate() {
    const created = await use.mutateAsync();
    router.push(`/admin/courses/${created.courseId}`);
  }

  async function askAi() {
    const created = await startAi.mutateAsync();
    router.replace(`${pathname}?job=${created.id}`, { scroll: false });
  }

  return (
    <div className="flex flex-col gap-6">
      <div>
        <Link href="/admin/templates" className="text-sm font-medium text-accent-ink underline-offset-2 hover:underline">
          {t('back')}
        </Link>
        <h1 className="mt-2 text-2xl leading-8 font-bold">{summary.title}</h1>
        {summary.description ? <p className="mt-1 max-w-[640px] text-sm text-muted">{summary.description}</p> : null}
        <p className="num mt-1 text-sm text-muted">
          {t('counts', { modules: summary.modules ?? 0, lessons: summary.lessons ?? 0 })}
          {(summary.levels ?? []).length > 0 ? ` · ${(summary.levels ?? []).join(', ')}` : ''}
        </p>
      </div>

      <div className="flex flex-col gap-3 rounded-[var(--radius-card)] bg-raised p-4">
        {use.isError ? <Notice tone="error">{errorText(use.error)}</Notice> : null}
        {startAi.isError ? <Notice tone="error">{errorText(startAi.error)}</Notice> : null}
        <div className="flex flex-wrap items-center gap-3">
          <Button variant="primary" pending={use.isPending} disabled={busy && !use.isPending} onClick={() => void createFromTemplate().catch(() => undefined)}>
            {use.isPending ? t('using') : t('use')}
          </Button>
          {aiAvailable ? (
            <Button pending={startAi.isPending} disabled={busy && !startAi.isPending} onClick={() => void askAi().catch(() => undefined)}>
              {startAi.isPending ? t('askingAi') : t('askAi')}
            </Button>
          ) : null}
        </div>
        <p className="text-xs text-muted">{t('useHint')}</p>
        {aiAvailable ? <p className="text-xs text-muted">{t('aiHint')}</p> : null}
      </div>

      {jobId != null && job.data && job.data.kind === 'COURSE' ? <CourseJobPanel job={job.data} /> : null}
      {jobId != null && job.isError && !job.data ? <Notice tone="error">{t('jobMissing')}</Notice> : null}

      <section aria-label={t('skeleton')} className="flex flex-col gap-4">
        <h2 className="text-base font-semibold">{t('skeleton')}</h2>
        <ul className="flex flex-col gap-4">
          {outline.modules.map((module, m) => (
            <li key={`${m}:${module.title}`} className="rounded-[var(--radius-card)] border border-control bg-surface">
              <h3 className="px-4 pt-3 text-sm font-semibold">
                {m + 1}. {module.title}
              </h3>
              <ul className="mt-2 divide-y divide-control">
                {module.lessons.map((lesson, l) => (
                  <li key={`${l}:${lesson.title}`} className="px-4 py-3">
                    <p className="text-sm font-medium">
                      {m + 1}.{l + 1} {lesson.title}
                    </p>
                    {lesson.objective ? <p className="mt-0.5 text-[13px] text-muted">{lesson.objective}</p> : null}
                    {lesson.plan.length > 0 ? (
                      <ul className="mt-2 flex flex-col gap-1">
                        {lesson.plan.map((entry, p) => (
                          <li key={p} className="flex flex-wrap items-baseline gap-2 text-[13px]">
                            <span className="rounded-full bg-accent-soft px-2 py-0.5 text-xs font-semibold text-accent-ink">{tType.has(entry.type) ? tType(entry.type) : entry.type}</span>
                            <span className="min-w-0 break-words">{entry.topic}</span>
                          </li>
                        ))}
                      </ul>
                    ) : null}
                  </li>
                ))}
              </ul>
            </li>
          ))}
        </ul>
      </section>
    </div>
  );
}
