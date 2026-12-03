'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { usePathname, useRouter, useSearchParams } from 'next/navigation';
import { useRef, useState } from 'react';
import { useLeaveGuard } from '@/shared/useLeaveGuard';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { SubjectPicker } from '../../SubjectPicker';
import type { CourseSubject } from '@/shared/courseSubjects';
import { courseTypesFor, defaultCourseTypesFor, FILE_ACCEPT, isSupportedFile, useAiStatus, type AiType, type ContentLanguage } from './aiGenerate';
import { cancelAiJob, DEFAULT_COURSE_MAX_ACTIVITIES, MAX_LESSONS, MAX_PER_LEVEL, useCourseJob, useStartOutline } from './aiCourse';
import { CourseJobPanel } from './CourseJobPanel';
import { OutlineEditor } from './OutlineEditor';

const SELECT =
  'block h-10 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none transition-colors focus-visible:border-accent focus-visible:outline-2 focus-visible:outline-accent disabled:opacity-60';

const TEXTAREA =
  'block w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 py-2 text-base outline-none transition-colors placeholder:text-muted focus-visible:border-accent focus-visible:outline-2 focus-visible:outline-accent';

/** Số nguyên trong khoảng 1 đến trần, hoặc null (trống, chữ, số lẻ, ngoài khoảng): ô số giữ chuỗi đang gõ nên cần phân tích. */
function whole(value: string): number | null {
  if (!/^\d{1,2}$/.test(value.trim())) return null;
  const n = Number(value);
  return n >= 1 && n <= MAX_PER_LEVEL ? n : null;
}

type Phase = 'form' | 'outlining' | 'edit' | 'generating' | 'wrong';

/**
 * Tạo cả khoá bằng AI (Figma V6-01, `docs/AI_COURSE_GENERATION_STRUCTURE.md` mục 4.5), ba bước trên MỘT trang, mã job nằm trên URL (`?job=`) nên tải lại
 * trang không mất:
 * 1. Nguồn và yêu cầu → AI lập dàn bài (job OUTLINE).
 * 2. Giáo viên xem và sửa dàn bài (`OutlineEditor`) rồi bấm "Tạo bài tập" → job COURSE sinh từng bài tập.
 * 3. Tiến độ (`CourseJobPanel`), xong thì "Tạo khoá": khoá NHÁP mới, giáo viên sửa và xuất bản bằng Studio.
 * Form ở bước 1 luôn nằm trong trang (ẩn ở các bước sau) để lập dàn bài mới sau lỗi hay sau khi tạo xong không phải nhập lại.
 */
export function AiCourseScreen() {
  const t = useTranslations('centerAdmin.aiCourse');
  const tSrc = useTranslations('centerAdmin.aiGenerate.source');
  const tType = useTranslations('centerAdmin.activityType');
  const tLeave = useTranslations('centerAdmin.aiLeave');
  const tJob = useTranslations('centerAdmin.aiGenerate.jobError');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const router = useRouter();
  const pathname = usePathname();
  const params = useSearchParams();
  const status = useAiStatus();
  const start = useStartOutline();
  const jobId = params.get('job');
  const job = useCourseJob(jobId);
  const fileInput = useRef<HTMLInputElement>(null);

  const [file, setFile] = useState<File | null>(null);
  const [fileError, setFileError] = useState(false);
  const [url, setUrl] = useState('');
  const [text, setText] = useState('');
  const [topic, setTopic] = useState('');
  const [objective, setObjective] = useState('');
  const [instructions, setInstructions] = useState('');
  const [subject, setSubject] = useState<CourseSubject>('GENERAL');
  const [level, setLevel] = useState('');
  const [age, setAge] = useState('');
  const [language, setLanguage] = useState<ContentLanguage>('auto');
  const [modules, setModules] = useState('3');
  const [lessonsPer, setLessonsPer] = useState('3');
  const [activitiesPer, setActivitiesPer] = useState('3');
  const [types, setTypes] = useState<Set<AiType>>(new Set(defaultCourseTypesFor('GENERAL')));
  const subjectTypes = courseTypesFor(subject);

  // Đổi môn thì chọn lại các dạng theo môn (dạng của môn cũ không còn hợp lệ ở api).
  function pickSubject(next: CourseSubject) {
    setSubject(next);
    setTypes(new Set(defaultCourseTypesFor(next)));
  }

  const data = job.data;
  // Job không phải của màn này (job dịch khoá) hay `?job=` hỏng (404): coi như chưa có job và báo một câu, form vẫn dùng được.
  const wrong = jobId != null && ((job.isError && !data) || (data != null && data.kind === 'TRANSLATE'));
  let phase: Phase;
  if (wrong) phase = 'wrong';
  else if (jobId == null) phase = 'form';
  else if (data == null) phase = 'outlining';
  else if (data.kind !== 'OUTLINE') phase = 'generating';
  else phase = data.status === 'DONE' ? 'edit' : data.status === 'FAILED' ? 'form' : 'outlining';
  const formVisible = phase === 'form' || phase === 'wrong';
  const step = phase === 'edit' ? 1 : phase === 'generating' ? 2 : 0;
  const outlineFailure = phase === 'form' && data?.kind === 'OUTLINE' && data.status === 'FAILED' ? (data.errorCode ?? 'FAILED') : null;

  const maxActivities = status.data?.courseMaxActivities ?? DEFAULT_COURSE_MAX_ACTIVITIES;
  const m = whole(modules);
  const l = whole(lessonsPer);
  const a = whole(activitiesPer);
  const ageValue = age.trim() === '' ? null : /^\d{1,2}$/.test(age.trim()) && Number(age) >= 2 ? Number(age) : NaN;
  const lessons = m != null && l != null ? m * l : 0;
  const activities = m != null && l != null && a != null ? m * l * a : 0;
  const tooLarge = lessons > MAX_LESSONS || activities > maxActivities;
  const hasInput = file != null || url.trim() !== '' || text.trim() !== '' || topic.trim() !== '' || instructions.trim() !== '';
  const ready = m != null && l != null && a != null && !tooLarge && types.size > 0 && hasInput && !fileError && !Number.isNaN(ageValue);

  // AI đang lập dàn bài thì không được rời trang (bước sinh bài do CourseJobPanel canh): hỏi lại, và rời thì dừng job.
  const leftEarly = useRef(false);
  useLeaveGuard(start.isPending || phase === 'outlining', tLeave('warning'), () => {
    if (jobId) cancelAiJob(jobId);
    else leftEarly.current = true;
  });
  if (status.isPending) return <p className="text-sm text-muted">{tCommon('loading')}</p>;
  if (!status.data?.available) {
    return (
      <div className="flex flex-col items-start gap-3">
        <Notice tone="info">{t('unavailable')}</Notice>
        <Link href="/admin/courses" className="text-sm font-medium text-accent-ink underline-offset-2 hover:underline">
          {t('backToCourses')}
        </Link>
      </div>
    );
  }

  function pickFile(next: File | null) {
    setFileError(false);
    // Xoá giá trị ô file: không thì chọn lại đúng file vừa bỏ sẽ không phát sự kiện change.
    if (fileInput.current) fileInput.current.value = '';
    if (next && !isSupportedFile(next)) {
      setFileError(true);
      setFile(null);
      return;
    }
    setFile(next);
  }

  function toggleType(type: AiType, on: boolean) {
    setTypes((current) => {
      const next = new Set(current);
      if (on) next.add(type);
      else next.delete(type);
      return next;
    });
  }

  async function createOutline() {
    if (!ready || m == null || l == null || a == null) return;
    const created = await start.mutateAsync({
      topic,
      objective,
      instructions,
      subject,
      level,
      learnerAge: ageValue,
      language,
      sourceText: text,
      sourceUrl: url,
      file,
      modules: m,
      lessonsPerModule: l,
      activitiesPerLesson: a,
      types: subjectTypes.filter((type) => types.has(type)),
    });
    if (leftEarly.current) {
      cancelAiJob(created.id);
      return;
    }
    router.replace(`${pathname}?job=${created.id}`, { scroll: false });
  }

  function restart() {
    start.reset();
    router.replace(pathname, { scroll: false });
  }

  const running = start.isPending || phase === 'outlining';

  return (
    <div>
      <nav aria-label={t('breadcrumb')} className="flex flex-wrap items-center gap-x-2 gap-y-1 text-sm text-muted">
        <Link href="/admin/courses" className="underline-offset-2 hover:underline">
          {t('coursesCrumb')}
        </Link>
        <span aria-hidden="true">›</span>
        <b className="font-semibold text-ink">{t('crumb')}</b>
      </nav>
      <h1 className="mt-3 text-2xl font-semibold">{t('title')}</h1>
      <p className="mt-1 max-w-[62ch] text-sm text-muted">{t('subtitle')}</p>

      <ol className="mt-4 flex flex-wrap gap-x-6 gap-y-1 text-sm">
        {(['source', 'outline', 'generate'] as const).map((name, index) => (
          <li key={name} aria-current={index === step ? 'step' : undefined} className={index === step ? 'font-semibold text-ink' : 'text-muted'}>
            {t(`steps.${name}`)}
          </li>
        ))}
      </ol>

      <div className="mt-6">
        {phase === 'wrong' ? (
          <div className="mb-6">
            <Notice tone="warning">{job.isError ? errorText(job.error) : t('wrongJob')}</Notice>
          </div>
        ) : null}
        {outlineFailure ? (
          <div className="mb-6">
            <Notice tone="error">{tJob.has(outlineFailure) ? tJob(outlineFailure) : tJob('FAILED')}</Notice>
          </div>
        ) : null}

        {phase === 'outlining' ? (
          <div aria-live="polite">
            <Notice tone="info">{t('outlining')}</Notice>
          </div>
        ) : null}

        {phase === 'edit' && data?.outline ? <OutlineEditor key={data.id} jobId={data.id} outline={data.outline} maxActivities={maxActivities} /> : null}

        {phase === 'generating' && data ? <CourseJobPanel job={data} onRestart={restart} restartLabel={t('newOutline')} /> : null}

        <div className={formVisible ? 'grid gap-8 lg:grid-cols-[minmax(0,5fr)_minmax(0,7fr)]' : 'hidden'}>
          <section aria-labelledby="aic-source">
            <h2 id="aic-source" className="text-base font-semibold">
              {t('source.title')}
            </h2>
            <p className="mt-1 text-sm text-muted">{t('source.hint')}</p>
            <div className="mt-3 rounded-[var(--radius-card)] border border-dashed border-control bg-surface p-4">
              <input ref={fileInput} type="file" accept={FILE_ACCEPT} className="sr-only" aria-label={tSrc('file')} onChange={(event) => pickFile(event.target.files?.[0] ?? null)} />
              {file ? (
                <p className="text-sm">
                  <b className="font-semibold">{file.name}</b> <span className="text-muted">· {tSrc('size', { mb: (file.size / 1024 / 1024).toFixed(1) })}</span>
                </p>
              ) : (
                <p className="text-sm text-muted">{tSrc('fileHint')}</p>
              )}
              <div className="mt-3 flex gap-2">
                <Button onClick={() => fileInput.current?.click()} disabled={running}>
                  {file ? tSrc('change') : tSrc('choose')}
                </Button>
                {file ? (
                  <Button variant="ghost" onClick={() => pickFile(null)} disabled={running}>
                    {tSrc('remove')}
                  </Button>
                ) : null}
              </div>
              {fileError ? <p className="mt-2 text-xs text-negative">{tSrc('fileInvalid')}</p> : null}
            </div>
            <TextField className="mt-4" label={tSrc('url')} hint={tSrc('urlHint')} type="url" inputMode="url" value={url} onChange={(e) => setUrl(e.target.value)} disabled={running} />
            <label htmlFor="aic-text" className="mb-2 mt-4 block text-sm font-medium">
              {tSrc('text')}
            </label>
            <textarea id="aic-text" rows={5} className={TEXTAREA} value={text} maxLength={status.data.sourceMaxChars} onChange={(e) => setText(e.target.value)} disabled={running} />
          </section>

          <section aria-labelledby="aic-request">
            <h2 id="aic-request" className="text-base font-semibold">
              {t('request.title')}
            </h2>
            <TextField className="mt-3" label={t('request.topic')} hint={t('request.topicHint')} maxLength={300} value={topic} onChange={(e) => setTopic(e.target.value)} disabled={running} />
            <TextField className="mt-4" label={t('request.objective')} maxLength={1000} value={objective} onChange={(e) => setObjective(e.target.value)} disabled={running} />
            <div className="mt-4">
              <SubjectPicker value={subject} onChange={pickSubject} disabled={running} />
            </div>
            <div className="mt-4 grid gap-4 sm:grid-cols-2">
              <TextField label={t('request.level')} maxLength={20} value={level} onChange={(e) => setLevel(e.target.value)} disabled={running} />
              <TextField
                label={t('request.age')}
                type="number"
                inputMode="numeric"
                min={2}
                max={99}
                value={age}
                onChange={(e) => setAge(e.target.value)}
                error={Number.isNaN(ageValue) ? t('request.ageInvalid') : undefined}
                disabled={running}
              />
            </div>
            <label htmlFor="aic-instructions" className="mb-2 mt-4 block text-sm font-medium">
              {t('request.instructions')}
            </label>
            <textarea id="aic-instructions" rows={3} className={TEXTAREA} maxLength={2000} value={instructions} onChange={(e) => setInstructions(e.target.value)} disabled={running} />
            <div className="mt-4">
              <label htmlFor="aic-language" className="mb-2 block text-sm font-medium">
                {t('request.language')}
              </label>
              <select id="aic-language" className={SELECT} value={language} disabled={running} onChange={(e) => setLanguage(e.target.value as ContentLanguage)}>
                <option value="auto">{t('request.languages.auto')}</option>
                <option value="en">{t('request.languages.en')}</option>
                <option value="vi">{t('request.languages.vi')}</option>
              </select>
              <p className="mt-1.5 text-xs text-muted">{t('request.languageHint')}</p>
            </div>

            <fieldset className="mt-4">
              <legend className="mb-2 text-sm font-medium">{t('request.size')}</legend>
              <div className="grid gap-4 sm:grid-cols-3">
                <TextField label={t('request.modules')} type="number" inputMode="numeric" min={1} max={MAX_PER_LEVEL} value={modules} onChange={(e) => setModules(e.target.value)} error={m == null ? t('request.range', { max: MAX_PER_LEVEL }) : undefined} disabled={running} />
                <TextField label={t('request.lessonsPer')} type="number" inputMode="numeric" min={1} max={MAX_PER_LEVEL} value={lessonsPer} onChange={(e) => setLessonsPer(e.target.value)} error={l == null ? t('request.range', { max: MAX_PER_LEVEL }) : undefined} disabled={running} />
                <TextField label={t('request.activitiesPer')} type="number" inputMode="numeric" min={1} max={MAX_PER_LEVEL} value={activitiesPer} onChange={(e) => setActivitiesPer(e.target.value)} error={a == null ? t('request.range', { max: MAX_PER_LEVEL }) : undefined} disabled={running} />
              </div>
              <p className={`mt-2 text-sm ${tooLarge ? 'font-medium text-negative' : 'text-muted'}`} role={tooLarge ? 'alert' : undefined}>
                {tooLarge
                  ? t('request.tooLarge', { lessons, activities, maxLessons: MAX_LESSONS, maxActivities })
                  : t('request.total', { modules: m ?? 0, lessons, activities, maxLessons: MAX_LESSONS, maxActivities })}
              </p>
            </fieldset>

            <fieldset className="mt-4">
              <legend className="mb-2 text-sm font-medium">{t('request.types')}</legend>
              <ul className="grid gap-2 sm:grid-cols-2">
                {subjectTypes.map((type) => (
                  <li key={type}>
                    <label className="flex min-h-11 cursor-pointer items-center gap-3 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-sm hover:bg-raised">
                      <input type="checkbox" className="size-5 shrink-0 accent-[var(--color-accent)]" checked={types.has(type)} disabled={running} onChange={(e) => toggleType(type, e.target.checked)} />
                      {tType(type)}
                    </label>
                  </li>
                ))}
              </ul>
              {types.size === 0 ? <p className="mt-1.5 text-xs text-negative">{t('request.typesNone')}</p> : null}
            </fieldset>

            {start.isError ? (
              <div className="mt-4">
                <Notice tone="error">{errorText(start.error)}</Notice>
              </div>
            ) : null}
            <div className="mt-5 flex flex-wrap items-center gap-3">
              <Button variant="primary" pending={running} disabled={!ready} onClick={() => void createOutline().catch(() => undefined)}>
                {running ? t('request.creating') : t('request.create')}
              </Button>
              {!hasInput ? <span className="text-xs text-muted">{t('request.needInput')}</span> : null}
            </div>
          </section>
        </div>
      </div>
    </div>
  );
}
