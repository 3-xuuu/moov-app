'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { usePathname, useRouter, useSearchParams } from 'next/navigation';
import { useRef, useState } from 'react';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { LoadError } from '@/shared/ui/LoadError';
import { useLeaveGuard } from '@/shared/useLeaveGuard';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useShellCrumb } from '@/shared/ui/shellCrumb';
import { subjectOf, type CourseSubject } from '@/shared/courseSubjects';
import { SubjectPicker } from '../../SubjectPicker';
import { useCourseTree } from '../courseTree';
import { courseTypesFor, defaultCourseTypesFor, useAiStatus, type AiType, type ContentLanguage } from './aiGenerate';
import { cancelAiJob, DEFAULT_COURSE_MAX_ACTIVITIES, MAX_LESSONS, sizeTotals, useCourseJob, useStartOutline } from './aiCourse';
import { CourseJobPanel } from './CourseJobPanel';
import { CourseSizeField, INITIAL_SIZE, oneModuleSize, parseSizes, type SizeDraft } from './CourseSizeField';
import { OutlineEditor } from './OutlineEditor';
import { OutliningPanel } from './OutliningPanel';
import { SourceCutNotice, TextFullHint } from './SourceCutNotice';
import { SourceFilesField } from './SourceFilesField';

/** Khớp @Min/@Max của `lessonMinutes` ở api. */
const MIN_LESSON_MINUTES = 5;
const MAX_LESSON_MINUTES = 180;

const SELECT =
  'block h-10 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none transition-colors focus-visible:border-accent focus-visible:outline-2 focus-visible:outline-accent disabled:opacity-60';

const TEXTAREA =
  'block w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 py-2 text-base outline-none transition-colors placeholder:text-muted focus-visible:border-accent focus-visible:outline-2 focus-visible:outline-accent';

type Phase = 'form' | 'outlining' | 'edit' | 'generating' | 'wrong';

/**
 * Tạo cả khoá bằng AI (Figma V6-01, `docs/AI_COURSE_GENERATION_STRUCTURE.md` mục 4.5), ba bước trên MỘT trang, mã job nằm trên URL (`?job=`) nên tải lại
 * trang không mất:
 * 1. Nguồn và yêu cầu → AI lập dàn bài (job OUTLINE).
 * 2. Giáo viên xem và sửa dàn bài (`OutlineEditor`) rồi bấm "Tạo bài tập" → job COURSE sinh từng bài tập.
 * 3. Tiến độ (`CourseJobPanel`), xong thì "Tạo khoá": khoá NHÁP mới, giáo viên sửa và xuất bản bằng Studio.
 * Form ở bước 1 luôn nằm trong trang (ẩn ở các bước sau) để lập dàn bài mới sau lỗi hay sau khi tạo xong không phải nhập lại.
 *
 * Có `courseId` là SOẠN TIẾP vào khoá đó (ví dụ khoá ba học kỳ soạn từng kỳ): cùng ba bước, nhưng chọn "thêm chương mới" hay "thêm bài vào một chương", môn và tên lấy theo khoá, và bước cuối
 * thêm vào khoá thay vì tạo khoá mới.
 */
export function AiCourseScreen({ courseId }: { courseId?: string }) {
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

  const [submitted, setSubmitted] = useState(false);
  const [files, setFiles] = useState<File[]>([]);
  const [url, setUrl] = useState('');
  const [text, setText] = useState('');
  const [topic, setTopic] = useState('');
  const [objective, setObjective] = useState('');
  const [instructions, setInstructions] = useState('');
  const [title, setTitle] = useState('');
  const [priorKnowledge, setPriorKnowledge] = useState('');
  const [minutes, setMinutes] = useState('');
  const [pickedSubject, setSubject] = useState<CourseSubject>('GENERAL');
  const [level, setLevel] = useState('');
  const [age, setAge] = useState('');
  const [language, setLanguage] = useState<ContentLanguage>('auto');
  const [size, setSize] = useState<SizeDraft>(courseId ? { ...INITIAL_SIZE, modules: '1' } : INITIAL_SIZE);
  // null: giáo viên chưa chọn, dùng các dạng mặc định của môn (soạn tiếp thì môn chỉ biết sau khi khoá tải xong).
  const [pickedTypes, setTypes] = useState<Set<AiType> | null>(null);
  const tree = useCourseTree(courseId ?? '', courseId != null);
  useShellCrumb(tree.data?.title);
  const [moduleId, setModuleId] = useState('');
  const modules = tree.data?.modules ?? [];
  // Chương đã chọn bị xoá giữa chừng thì về "thêm chương mới".
  const targetModule = modules.find((module) => module.id === moduleId);
  const subject = courseId ? subjectOf(tree.data?.subject) : pickedSubject;
  const types = pickedTypes ?? new Set(defaultCourseTypesFor(subject));
  // Bài nói tự do chỉ chấm tiếng Anh: khoá ra tiếng Việt thì ai-service bỏ nó khỏi dàn bài, nên không cho chọn. "Tự động" ở khoá mới thì chưa biết tiếng, vẫn hiện.
  const vietnamese = language === 'vi' || (language === 'auto' && tree.data?.teachingLanguage === 'vi');
  const subjectTypes = courseTypesFor(subject).filter((type) => type !== 'TALK' || !vietnamese);

  // Đổi môn thì chọn lại các dạng theo môn (dạng của môn cũ không còn hợp lệ ở api).
  function pickSubject(next: CourseSubject) {
    setSubject(next);
    setTypes(null);
  }

  const data = job.data;
  // Job không phải của màn này (job dịch khoá) hay `?job=` hỏng (404): coi như chưa có job và báo một câu, form vẫn dùng được.
  const wrong = jobId != null && ((job.isError && !data) || (data != null && (data.kind === 'TRANSLATE' || data.kind === 'EXAM' || (data.targetCourseId ?? undefined) !== courseId)));
  let phase: Phase;
  if (wrong) phase = 'wrong';
  else if (jobId == null) phase = 'form';
  else if (data == null) phase = 'outlining';
  else if (data.kind !== 'OUTLINE') phase = 'generating';
  else phase = data.status === 'DONE' ? 'edit' : data.status === 'FAILED' ? 'form' : 'outlining';
  // Đang gửi nguồn lên cũng ẩn form (vẫn nằm trong trang, giữ nguyên chữ đã nhập): màn chờ thay chỗ của nó.
  // `submitted`: từ lúc bấm "Lập dàn bài" tới khi có `?job=` (kể cả khoảng trống giữa hai lúc đó) màn chờ không được tắt rồi bật lại, nếu không form nháy lên và đồng hồ về 0.
  const waiting = phase === 'outlining' || (submitted && phase === 'form' && jobId == null);
  const formVisible = (phase === 'form' || phase === 'wrong') && !waiting;
  const step = phase === 'edit' ? 1 : phase === 'generating' ? 2 : 0;
  const outlineFailure = phase === 'form' && data?.kind === 'OUTLINE' && data.status === 'FAILED' ? (data.errorCode ?? 'FAILED') : null;

  const maxActivities = status.data?.courseMaxActivities ?? DEFAULT_COURSE_MAX_ACTIVITIES;
  const sizes = parseSizes(targetModule ? oneModuleSize(size) : size);
  const totals = sizeTotals(sizes ?? []);
  const ageValue = age.trim() === '' ? null : /^\d{1,2}$/.test(age.trim()) && Number(age) >= 2 ? Number(age) : NaN;
  const minutesValue = minutes.trim() === '' ? null : /^\d{1,3}$/.test(minutes.trim()) && Number(minutes) >= MIN_LESSON_MINUTES && Number(minutes) <= MAX_LESSON_MINUTES ? Number(minutes) : NaN;
  const tooLarge = totals.lessons > MAX_LESSONS || totals.activities > maxActivities;
  const hasInput = files.length > 0 || url.trim() !== '' || text.trim() !== '' || topic.trim() !== '' || instructions.trim() !== '';
  const ready = sizes != null && !tooLarge && subjectTypes.some((type) => types.has(type)) && hasInput && !Number.isNaN(ageValue) && !Number.isNaN(minutesValue) && (courseId == null || tree.data != null);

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

  function toggleType(type: AiType, on: boolean) {
    setTypes(() => {
      const next = new Set(types);
      if (on) next.add(type);
      else next.delete(type);
      return next;
    });
  }

  async function createOutline() {
    if (!ready || sizes == null) return;
    setSubmitted(true);
    const created = await start.mutateAsync({
      title,
      priorKnowledge,
      lessonMinutes: minutesValue,
      topic,
      objective,
      instructions,
      subject,
      level,
      learnerAge: ageValue,
      language,
      sourceText: text,
      sourceUrl: url,
      files,
      sizes,
      types: subjectTypes.filter((type) => types.has(type)),
      courseId,
      moduleId: targetModule?.id,
    }).catch((error: unknown) => {
      setSubmitted(false);
      throw error;
    });
    if (leftEarly.current) {
      cancelAiJob(created.id);
      return;
    }
    router.replace(`${pathname}?job=${created.id}`, { scroll: false });
  }

  function restart() {
    setSubmitted(false);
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
        {courseId ? (
          <>
            <Link href={`/admin/courses/${courseId}`} className="underline-offset-2 hover:underline">
              {tree.data?.title}
            </Link>
            <span aria-hidden="true">›</span>
          </>
        ) : null}
        <b className="font-semibold text-ink">{t(courseId ? 'append.crumb' : 'crumb')}</b>
      </nav>
      <h1 className="mt-3 text-2xl font-semibold">{t(courseId ? 'append.title' : 'title')}</h1>
      <p className="mt-1 max-w-[62ch] text-sm text-muted">{t(courseId ? 'append.subtitle' : 'subtitle')}</p>
      {courseId && tree.isError ? (
        <LoadError error={tree.error} onRetry={() => tree.refetch()} className="mt-3" />
      ) : null}

      <ol className="mt-4 flex flex-wrap gap-x-6 gap-y-1 text-sm">
        {(['source', 'outline', 'generate'] as const).map((name, index) => (
          <li key={name} aria-current={index === step ? 'step' : undefined} className={index === step ? 'font-semibold text-ink' : 'text-muted'}>
            {t(courseId && name === 'generate' ? 'append.stepGenerate' : `steps.${name}`)}
          </li>
        ))}
      </ol>

      <div className="mt-6">
        {phase === 'wrong' && formVisible ? (
          <div className="mb-6">
            <Notice tone="warning">{job.isError ? errorText(job.error) : t('wrongJob')}</Notice>
          </div>
        ) : null}
        {outlineFailure ? (
          <div className="mb-6">
            <Notice tone="error">{tJob.has(outlineFailure) ? tJob(outlineFailure) : tJob('FAILED')}</Notice>
          </div>
        ) : null}

        {waiting ? (
          <OutliningPanel
            jobId={phase === 'outlining' ? jobId : null}
            // Cỡ khoá chỉ đúng khi form còn là của lần bấm này: mở lại trang qua `?job=` thì form về mặc định, không nói số sai.
            lessons={start.isIdle && jobId != null ? 0 : totals.lessons}
            activities={totals.activities}
            onStopped={restart}
          />
        ) : null}

        {/* Trước "Tạo bài tập": đây là lúc còn đổi được nguồn mà chưa tốn lượt soạn cả khoá. */}
        {phase === 'edit' && data?.sourceCut?.length ? (
          <div className="mb-4 flex flex-col items-start gap-2">
            <SourceCutNotice cuts={data.sourceCut} />
            {/* Ô nguồn đang ẩn ở bước sửa dàn bài: phải có đường quay lại để đổi tài liệu. */}
            <Button onClick={restart}>{t('changeSource')}</Button>
          </div>
        ) : null}

        {phase === 'edit' && data?.outline ? (
          <OutlineEditor
            key={data.id}
            jobId={data.id}
            outline={data.outline}
            maxActivities={maxActivities}
            copy={courseId ? { hideTitle: true, lockModuleTitle: data.targetModuleId != null, hint: t(data.targetModuleId ? 'append.hintLessons' : 'append.hintChapters'), once: t('append.once') } : undefined}
          />
        ) : null}

        {phase === 'generating' && data ? <CourseJobPanel job={data} onRestart={restart} restartLabel={t('newOutline')} /> : null}

        <div className={formVisible ? 'grid gap-8 lg:grid-cols-[minmax(0,5fr)_minmax(0,7fr)]' : 'hidden'}>
          <section aria-labelledby="aic-source">
            <h2 id="aic-source" className="text-base font-semibold">
              {t('source.title')}
            </h2>
            <p className="mt-1 text-sm text-muted">{t('source.hint')}</p>
            <div className="mt-3">
              <SourceFilesField files={files} onChange={setFiles} label={tSrc('file')} disabled={running} />
            </div>
            <TextField className="mt-4" label={tSrc('url')} hint={tSrc('urlHint')} type="url" inputMode="url" value={url} onChange={(e) => setUrl(e.target.value)} disabled={running} />
            <label htmlFor="aic-text" className="mb-2 mt-4 block text-sm font-medium">
              {tSrc('text')}
            </label>
            <textarea id="aic-text" rows={5} className={TEXTAREA} value={text} maxLength={status.data.sourceMaxChars} onChange={(e) => setText(e.target.value)} disabled={running} />
            <TextFullHint value={text} max={status.data.sourceMaxChars} />
          </section>

          <section aria-labelledby="aic-request">
            <h2 id="aic-request" className="text-base font-semibold">
              {t('request.title')}
            </h2>
            {courseId ? (
              <>
                <label htmlFor="aic-target" className="mb-2 mt-3 block text-sm font-medium">
                  {t('append.target')}
                </label>
                <select id="aic-target" className={SELECT} value={targetModule?.id ?? ''} disabled={running} onChange={(e) => setModuleId(e.target.value)}>
                  <option value="">{t('append.newChapters')}</option>
                  {modules.map((module) => (
                    <option key={module.id} value={module.id}>
                      {t('append.intoChapter', { title: module.title ?? '' })}
                    </option>
                  ))}
                </select>
                <p className="mt-1.5 text-xs text-muted">{t('append.targetHint')}</p>
              </>
            ) : (
              <TextField className="mt-3" label={t('request.courseTitle')} hint={t('request.courseTitleHint')} maxLength={200} value={title} onChange={(e) => setTitle(e.target.value)} disabled={running} />
            )}
            <TextField className="mt-4" label={t(courseId ? 'append.topic' : 'request.topic')} hint={t('request.topicHint')} maxLength={300} value={topic} onChange={(e) => setTopic(e.target.value)} disabled={running} />
            <TextField className="mt-4" label={t(courseId ? 'append.objective' : 'request.objective')} maxLength={1000} value={objective} onChange={(e) => setObjective(e.target.value)} disabled={running} />
            {courseId ? null : (
              <div className="mt-4">
                <SubjectPicker value={subject} onChange={pickSubject} disabled={running} />
              </div>
            )}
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
            <TextField className="mt-4" label={t('request.priorKnowledge')} hint={t('request.priorKnowledgeHint')} maxLength={500} value={priorKnowledge} onChange={(e) => setPriorKnowledge(e.target.value)} disabled={running} />
            <TextField
              className="mt-4"
              label={t('request.lessonMinutes')}
              type="number"
              inputMode="numeric"
              min={MIN_LESSON_MINUTES}
              max={MAX_LESSON_MINUTES}
              value={minutes}
              onChange={(e) => setMinutes(e.target.value)}
              error={Number.isNaN(minutesValue) ? t('request.lessonMinutesInvalid', { min: MIN_LESSON_MINUTES, max: MAX_LESSON_MINUTES }) : undefined}
              disabled={running}
            />
            <label htmlFor="aic-instructions" className="mb-2 mt-4 block text-sm font-medium">
              {t('request.instructions')}
            </label>
            <textarea id="aic-instructions" rows={3} className={TEXTAREA} maxLength={2000} value={instructions} onChange={(e) => setInstructions(e.target.value)} disabled={running} />
            <div className="mt-4">
              <label htmlFor="aic-language" className="mb-2 block text-sm font-medium">
                {t('request.language')}
              </label>
              <select id="aic-language" className={SELECT} value={language} disabled={running} onChange={(e) => setLanguage(e.target.value as ContentLanguage)}>
                <option value="auto">{t(courseId ? 'append.languageAuto' : subject === 'LANGUAGE' ? 'request.languages.autoEnglish' : 'request.languages.auto')}</option>
                <option value="en">{t('request.languages.en')}</option>
                <option value="vi">{t('request.languages.vi')}</option>
              </select>
              <p className="mt-1.5 text-xs text-muted">{t(courseId ? 'append.languageHint' : subject === 'LANGUAGE' ? 'request.languageHintEnglish' : 'request.languageHint')}</p>
            </div>

            <CourseSizeField value={size} onChange={setSize} maxActivities={maxActivities} disabled={running} oneModule={targetModule != null} legend={courseId ? t('append.size') : undefined} />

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
                <ErrorNotice error={start.error} />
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
