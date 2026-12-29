'use client';

import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { usePathname, useRouter, useSearchParams } from 'next/navigation';
import { useRef, useState } from 'react';
import { Button } from '@/shared/ui/Button';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { LoadError } from '@/shared/ui/LoadError';
import { Notice } from '@/shared/ui/Notice';
import { TextField } from '@/shared/ui/TextField';
import { useShellCrumb } from '@/shared/ui/shellCrumb';
import { useLeaveGuard } from '@/shared/useLeaveGuard';
import { subjectOf } from '@/shared/courseSubjects';
import { type CourseTree, useCourseTree } from '../courseTree';
import { bankSize, cancelAiJob, DEFAULT_COURSE_MAX_ACTIVITIES, useCourseJob, useStartExam, type ExamRulesInput } from './aiCourse';
import { aiTypesFor, useAiStatus, type AiType, type ContentLanguage } from './aiGenerate';
import { CourseJobPanel } from './CourseJobPanel';
import { defaultParts, ExamPartsEditor, type PartDraft, mixedScales } from './ExamPartsEditor';
import { TextFullHint } from './SourceCutNotice';
import { SourceFilesField } from './SourceFilesField';

const SELECT =
  'block h-10 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none transition-colors focus-visible:border-accent focus-visible:outline-2 focus-visible:outline-accent disabled:opacity-60';
const TEXTAREA =
  'block w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 py-2 text-base outline-none transition-colors placeholder:text-muted focus-visible:border-accent focus-visible:outline-2 focus-visible:outline-accent';

/** Câu AI soạn cho đề thi phải chấm tự động được: bỏ bài viết (khớp `StudioCourseService.examTypes`; `aiTypesFor('EXAM')` đã chỉ còn 8 loại của ai-service). */
const NOT_FOR_EXAMS: readonly AiType[] = ['WRITING'];
const DEFAULT_TYPES: readonly AiType[] = ['MCQ', 'FILL_BLANK', 'MATCH', 'ORDER', 'NUMERIC'];

const num = (value: string, fallback: number) => {
  const n = Number.parseInt(value, 10);
  return Number.isFinite(n) ? n : fallback;
};

/** Loại bài không có chữ để ra câu hỏi (api cũng bỏ, `ExamChapterSource`). */
const NO_TEXT_TYPES = ['APP_BUILDER', 'BLOCK_STAGE', 'BLOCK_JR', 'CODE_GRID'];

const hasMaterial = (module: NonNullable<CourseTree['modules']>[number]) =>
  (module.lessons ?? []).some((lesson) => lesson.kind !== 'EXAM' && (lesson.activities ?? []).some((activity) => !NO_TEXT_TYPES.includes(activity.type ?? '')));

function toggled(current: Set<string>, id: string) {
  const next = new Set(current);
  if (next.has(id)) next.delete(id);
  else next.add(id);
  return next;
}

/**
 * AI tạo trọn một đề thi (Nhóm 12, lát X): giáo viên chọn chương, nhập chủ đề hay nguồn, số câu mỗi lần thi, hệ số ngân hàng câu, tỉ lệ độ khó, giờ làm bài và luật thi.
 * AI soạn ngân hàng câu ở nền (job EXAM, mã job trên URL `?job=` nên tải lại trang không mất); xong thì bấm "Tạo đề" để dựng MỘT bài học đề thi nháp kèm luật bốc theo độ khó.
 * Đề mở ra ở màn soạn đề để giáo viên sửa, rồi xuất bản như mọi đề.
 */
export function AiExamScreen({ courseId }: { courseId: string }) {
  const t = useTranslations('centerAdmin.aiExam');
  const tType = useTranslations('centerAdmin.activityType');
  const tLeave = useTranslations('centerAdmin.aiLeave');
  const tCommon = useTranslations('common');
  const router = useRouter();
  const pathname = usePathname();
  const params = useSearchParams();
  const tree = useCourseTree(courseId);
  const status = useAiStatus();
  const start = useStartExam();
  const jobId = params.get('job');
  const job = useCourseJob(jobId);
  useShellCrumb(tree.data?.title);

  const [moduleId, setModuleId] = useState('');
  const [certificate, setCertificate] = useState(false);
  const [chapters, setChapters] = useState<Set<string>>(new Set());
  const [title, setTitle] = useState('');
  const [topic, setTopic] = useState('');
  const [instructions, setInstructions] = useState('');
  const [text, setText] = useState('');
  const [url, setUrl] = useState('');
  const [files, setFiles] = useState<File[]>([]);
  const [language, setLanguage] = useState<ContentLanguage>('auto');
  const [perAttempt, setPerAttempt] = useState('10');
  const [bankFactor, setBankFactor] = useState('2');
  const [easy, setEasy] = useState('30');
  const [medium, setMedium] = useState('50');
  const [hard, setHard] = useState('20');
  const [minutes, setMinutes] = useState('30');
  const [types, setTypes] = useState<Set<AiType>>(new Set(DEFAULT_TYPES));
  // null là đề không chia phần.
  const [parts, setParts] = useState<PartDraft[] | null>(null);
  const [rulesOn, setRulesOn] = useState(true);
  const [passMode, setPassMode] = useState<ExamRulesInput['passMode']>('PERCENT');
  const [passScore, setPassScore] = useState('70');
  const [passCount, setPassCount] = useState('7');
  const [maxAttempts, setMaxAttempts] = useState('');
  const [waitHours, setWaitHours] = useState('0');
  const [showAnswers, setShowAnswers] = useState<ExamRulesInput['showAnswers']>('AFTER_SUBMIT');
  const [shuffleQuestions, setShuffleQuestions] = useState(true);
  const [shuffleOptions, setShuffleOptions] = useState(true);

  const running = start.isPending || (jobId != null && job.isPending) || job.data?.status === 'PENDING' || job.data?.status === 'RUNNING';
  // AI đang soạn thì không được rời trang: hỏi lại, và rời thì dừng job (cùng luật với các màn AI khác).
  const leftEarly = useRef(false);
  useLeaveGuard(running, tLeave('warning'), () => {
    if (jobId) cancelAiJob(jobId);
    else leftEarly.current = true;
  });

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
  const back = `/admin/courses/${courseId}`;
  if (!status.data?.available) {
    return (
      <div className="flex flex-col items-start gap-3">
        <Notice tone="info">{t('unavailable')}</Notice>
        <Link href={back} className="text-sm font-medium text-accent-ink underline-offset-2 hover:underline">
          {t('backToCourse')}
        </Link>
      </div>
    );
  }

  const modules = course.modules ?? [];
  const askable = modules.filter(hasMaterial).map((module) => module.id ?? '');
  // Đề chứng chỉ: mọi chương có chữ, đặt ở cuối chương cuối, luật mặc định (api tự làm đúng như vậy).
  const chosenChapters = certificate ? askable : askable.filter((id) => chapters.has(id));
  const ownRules = rulesOn && !certificate;
  // Chưa chọn nơi đặt đề thì đặt ở chương cuối trong các chương lấy nội dung (đề tổng hợp nằm sau bài đã học).
  const chosenModule = certificate ? (modules.at(-1)?.id ?? '') : moduleId || chosenChapters.at(-1) || modules[0]?.id || '';
  const examTypes = aiTypesFor('EXAM', subjectOf(course.subject)).filter((type) => !NOT_FOR_EXAMS.includes(type));
  const speaking = aiTypesFor('STANDARD', subjectOf(course.subject)).includes('SPEAKING');
  // Đề chia phần nhận thêm bài viết và đọc to, không chỉ loại chấm tự động.
  const partTypes: AiType[] = [...aiTypesFor('EXAM', subjectOf(course.subject)), ...(speaking ? (['SPEAKING'] as const) : [])];
  const timed = parts != null && parts.some((part) => part.minutes.trim() !== '');
  const totalMinutes = timed ? parts.reduce((sum, part) => sum + num(part.minutes, 0), 0) : num(minutes, 0);
  const per = parts ? parts.reduce((sum, part) => sum + num(part.questions, 0), 0) : num(perAttempt, 0);
  const factor = num(bankFactor, 2);
  const mixSum = num(easy, 0) + num(medium, 0) + num(hard, 0);
  const total = bankSize({ perAttempt: per, bankFactor: factor });
  const maxTotal = status.data.examMaxQuestions ?? status.data.courseMaxActivities ?? DEFAULT_COURSE_MAX_ACTIVITIES;
  const attempts = maxAttempts.trim() === '' ? null : num(maxAttempts, 0);
  const hasInput = chosenChapters.length > 0 || files.length > 0 || url.trim() !== '' || text.trim() !== '' || topic.trim() !== '' || instructions.trim() !== '';

  // Cùng luật với api (`StudioCourseService.requestExam`): chặn nút thay vì để api trả 400.
  let problem: string | null = null;
  if (title.trim() === '') problem = 'title';
  else if (chosenModule === '') problem = 'module';
  else if (!hasInput) problem = 'source';
  else if (parts?.some((part) => part.name.trim() === '') || new Set(parts?.map((part) => part.name.trim())).size !== (parts?.length ?? 0)) problem = 'partName';
  else if (parts?.some((part) => part.types.length === 0)) problem = 'partTypes';
  else if (parts?.some((part) => num(part.questions, 0) < 1)) problem = 'partQuestions';
  else if (timed && parts.some((part) => num(part.minutes, 0) < 1)) problem = 'partMinutes';
  else if (parts && mixedScales(parts)) problem = 'writingScale';
  else if (per < 1 || per > 100) problem = 'perAttempt';
  else if (total > maxTotal) problem = 'tooLarge';
  else if (mixSum !== 100) problem = 'mix';
  else if (!parts && types.size === 0) problem = 'types';
  else if (totalMinutes < 1 || totalMinutes > 300) problem = 'minutes';
  else if (ownRules && passMode === 'PERCENT' && (num(passScore, 0) < 1 || num(passScore, 0) > 100)) problem = 'passScore';
  else if (ownRules && passMode === 'CORRECT_COUNT' && (num(passCount, 0) < 1 || num(passCount, 0) > per)) problem = 'passCount';
  else if (ownRules && attempts != null && (attempts < 1 || attempts > 20)) problem = 'attempts';
  else if (ownRules && showAnswers === 'AFTER_LAST_ATTEMPT' && attempts == null) problem = 'lastAttempt';

  function toggleType(type: AiType) {
    setTypes((current) => {
      const next = new Set(current);
      if (next.has(type)) next.delete(type);
      else next.add(type);
      return next;
    });
  }

  function submit() {
    if (problem) return;
    start.mutate(
      {
        courseId,
        moduleId: chosenModule,
        moduleIds: chosenChapters,
        certificate,
        title,
        topic,
        instructions,
        sourceText: text,
        sourceUrl: url,
        files,
        language,
        perAttempt: per,
        bankFactor: factor,
        easyPercent: num(easy, 0),
        mediumPercent: num(medium, 0),
        hardPercent: num(hard, 0),
        types: examTypes.filter((type) => types.has(type)),
        minutes: timed ? totalMinutes : num(minutes, 30),
        parts: (parts ?? []).map((part) => ({
          name: part.name.trim(),
          types: partTypes.filter((type) => part.types.includes(type)),
          questions: num(part.questions, 0),
          minutes: timed ? num(part.minutes, 0) : null,
          writingTask: part.types.includes('WRITING') && part.writingTask ? part.writingTask : null,
        })),
        rules: ownRules
          ? { passScore: passMode === 'PERCENT' ? num(passScore, 70) : 70, maxAttempts: attempts, waitHours: num(waitHours, 0), passMode, passCount: passMode === 'CORRECT_COUNT' ? num(passCount, 1) : null, shuffleQuestions, shuffleOptions, showAnswers, scoreCounts: 'BEST' }
          : null,
      },
      {
        onSuccess: (created) => {
          if (leftEarly.current) {
            cancelAiJob(created.id);
            return;
          }
          router.replace(`${pathname}?job=${created.id}`, { scroll: false });
        },
      },
    );
  }

  function restart() {
    start.reset();
    router.replace(pathname, { scroll: false });
  }

  const wrongJob = job.data != null && job.data.kind !== 'EXAM';
  const showJob = jobId != null && job.data != null && !wrongJob;

  return (
    <div className="mx-auto flex max-w-3xl flex-col gap-5">
      <div>
        <Link href={back} className="text-sm text-muted underline-offset-2 hover:underline">
          {t('backToCourse')}
        </Link>
        <h1 className="mt-2 text-2xl leading-8 font-semibold tracking-[-0.01em]">{t('title')}</h1>
        <p className="mt-1 text-sm text-muted">{t('subtitle')}</p>
      </div>

      {wrongJob ? <Notice tone="info">{t('wrongJob')}</Notice> : null}
      {job.isError && jobId ? <LoadError error={job.error} onRetry={() => job.refetch()} /> : null}

      {showJob && job.data ? (
        <CourseJobPanel job={job.data} onRestart={restart} restartLabel={t('restart')} />
      ) : (
        <form
          className="flex flex-col gap-6"
          onSubmit={(event) => {
            event.preventDefault();
            submit();
          }}
        >
          <section className="rounded-[var(--radius-card)] border border-control bg-surface p-4">
            <h2 className="text-base font-semibold">{t('about.title')}</h2>
            <TextField className="mt-3" label={t('about.name')} maxLength={200} value={title} onChange={(e) => setTitle(e.target.value)} disabled={running} />
            <label className="mt-3 flex min-h-11 items-center gap-3 text-sm font-medium">
              <input type="checkbox" className="size-5 shrink-0 accent-[var(--color-accent)]" checked={certificate} disabled={running} onChange={(e) => setCertificate(e.target.checked)} />
              {t('about.certificate')}
            </label>
            {certificate ? <p className="text-xs text-muted">{t('about.certificateHint')}</p> : null}
            <label htmlFor="exam-module" className="mt-3 block text-sm font-medium">
              {t('about.module')}
            </label>
            <select id="exam-module" className={`${SELECT} mt-1`} value={chosenModule} disabled={running || certificate} onChange={(e) => setModuleId(e.target.value)}>
              {modules.map((module) => (
                <option key={module.id} value={module.id}>
                  {module.title}
                </option>
              ))}
            </select>
            <TextField className="mt-3" label={t('about.minutes')} type="number" inputMode="numeric" min={1} max={300} value={timed ? String(totalMinutes) : minutes} onChange={(e) => setMinutes(e.target.value)} disabled={running || timed} />
          </section>

          <section className="rounded-[var(--radius-card)] border border-control bg-surface p-4">
            <h2 className="text-base font-semibold">{t('source.title')}</h2>
            <p className="mt-1 text-sm text-muted">{t('source.hint')}</p>
            <fieldset className="mt-3">
              <legend className="text-sm font-medium">{t('source.chapters')}</legend>
              <p className="mt-1 text-xs text-muted">{t('source.chaptersHint')}</p>
              {askable.length > 1 && !certificate ? (
                <Button variant="ghost" className="mt-1" disabled={running} onClick={() => setChapters(new Set(chosenChapters.length === askable.length ? [] : askable))}>
                  {chosenChapters.length === askable.length ? t('source.clearChapters') : t('source.allChapters')}
                </Button>
              ) : null}
              <ul className="mt-2 flex flex-col gap-2">
                {modules.map((module) => {
                  const id = module.id ?? '';
                  const empty = !askable.includes(id);
                  return (
                    <li key={id}>
                      <label className="flex min-h-11 items-center gap-3 rounded-[var(--radius-control)] border border-control bg-surface px-3 py-2 text-sm has-enabled:cursor-pointer has-enabled:hover:bg-raised">
                        <input
                          type="checkbox"
                          className="size-5 shrink-0 accent-[var(--color-accent)]"
                          checked={chosenChapters.includes(id)}
                          disabled={running || certificate || empty}
                          onChange={() => setChapters((current) => toggled(current, id))}
                        />
                        <span className="min-w-0 flex-1 break-words">{module.title}</span>
                        {empty ? <span className="text-xs text-muted">{t('source.emptyChapter')}</span> : null}
                      </label>
                    </li>
                  );
                })}
              </ul>
              {chosenChapters.length > per && per > 0 ? <p className="mt-1.5 text-xs text-muted">{t('source.fewQuestions')}</p> : null}
            </fieldset>
            <TextField className="mt-3" label={t('source.topic')} maxLength={300} value={topic} onChange={(e) => setTopic(e.target.value)} disabled={running} />
            <label htmlFor="exam-instructions" className="mt-3 block text-sm font-medium">
              {t('source.instructions')}
            </label>
            <textarea id="exam-instructions" rows={3} className={`${TEXTAREA} mt-1`} maxLength={1000} value={instructions} onChange={(e) => setInstructions(e.target.value)} disabled={running} />
            <label htmlFor="exam-text" className="mt-3 block text-sm font-medium">
              {t('source.text')}
            </label>
            <textarea id="exam-text" rows={4} className={`${TEXTAREA} mt-1`} maxLength={status.data.sourceMaxChars} value={text} onChange={(e) => setText(e.target.value)} disabled={running} />
            <TextFullHint value={text} max={status.data.sourceMaxChars} />
            <TextField className="mt-3" label={t('source.url')} type="url" inputMode="url" value={url} onChange={(e) => setUrl(e.target.value)} disabled={running} />
            <p className="mt-3 mb-1 text-sm font-medium">{t('source.file')}</p>
            <SourceFilesField files={files} onChange={setFiles} label={t('source.file')} disabled={running} />
            <label htmlFor="exam-language" className="mt-3 block text-sm font-medium">
              {t('source.language')}
            </label>
            <select id="exam-language" className={`${SELECT} mt-1`} value={language} disabled={running} onChange={(e) => setLanguage(e.target.value as ContentLanguage)}>
              <option value="auto">{t('source.languageAuto')}</option>
              <option value="en">English</option>
              <option value="vi">Tiếng Việt</option>
            </select>
          </section>

          <section className="rounded-[var(--radius-card)] border border-control bg-surface p-4">
            <h2 className="text-base font-semibold">{t('bank.title')}</h2>
            <p className="mt-1 text-sm text-muted">{t('bank.hint')}</p>
            <label className="mt-3 flex min-h-11 items-center gap-3 text-sm font-medium">
              <input
                type="checkbox"
                className="size-5 shrink-0 accent-[var(--color-accent)]"
                checked={parts != null}
                disabled={running}
                onChange={(e) => setParts(e.target.checked ? defaultParts(partTypes, (id) => t(`parts.preset.${id}`)) : null)}
              />
              {t('parts.toggle')}
            </label>
            {parts ? <ExamPartsEditor parts={parts} available={partTypes} disabled={running} onChange={setParts} /> : null}
            <div className="mt-3 grid grid-cols-1 gap-3 sm:grid-cols-2">
              {parts ? null : (
                <TextField label={t('bank.perAttempt')} type="number" inputMode="numeric" min={1} max={100} value={perAttempt} onChange={(e) => setPerAttempt(e.target.value)} disabled={running} />
              )}
              <div>
                <label htmlFor="exam-factor" className="block text-sm font-medium">
                  {t('bank.factor')}
                </label>
                <select id="exam-factor" className={`${SELECT} mt-1`} value={bankFactor} disabled={running} onChange={(e) => setBankFactor(e.target.value)}>
                  <option value="1">{t('bank.factorOption', { n: 1 })}</option>
                  <option value="2">{t('bank.factorOption', { n: 2 })}</option>
                  <option value="3">{t('bank.factorOption', { n: 3 })}</option>
                </select>
              </div>
            </div>
            <p className="mt-2 text-sm">{t('bank.total', { total, per })}</p>
            <h3 className="mt-4 text-sm font-medium">{t('bank.mix')}</h3>
            <div className="mt-1 grid grid-cols-3 gap-3">
              <TextField label={t('bank.easy')} type="number" inputMode="numeric" min={0} max={100} value={easy} onChange={(e) => setEasy(e.target.value)} disabled={running} />
              <TextField label={t('bank.medium')} type="number" inputMode="numeric" min={0} max={100} value={medium} onChange={(e) => setMedium(e.target.value)} disabled={running} />
              <TextField label={t('bank.hard')} type="number" inputMode="numeric" min={0} max={100} value={hard} onChange={(e) => setHard(e.target.value)} disabled={running} />
            </div>
            <p className={`mt-1 text-xs ${mixSum === 100 ? 'text-muted' : 'text-negative'}`}>{t('bank.mixSum', { sum: mixSum })}</p>
            <fieldset className="mt-4" disabled={running} hidden={parts != null}>
              <legend className="text-sm font-medium">{t('bank.types')}</legend>
              <div className="mt-2 flex flex-wrap gap-2">
                {examTypes.map((type) => (
                  <label key={type} className="inline-flex items-center gap-2 rounded-[var(--radius-control)] border border-control bg-surface px-3 py-1.5 text-sm">
                    <input type="checkbox" checked={types.has(type)} onChange={() => toggleType(type)} />
                    {tType.has(type) ? tType(type) : type}
                  </label>
                ))}
              </div>
            </fieldset>
          </section>

          <section className="rounded-[var(--radius-card)] border border-control bg-surface p-4">
            {certificate ? (
              <>
                <h2 className="text-base font-semibold">{t('rules.title')}</h2>
                <p className="mt-1 text-sm text-muted">{t('rules.certificate')}</p>
              </>
            ) : (
              <>
                <label className="flex items-center gap-2 text-base font-semibold">
                  <input type="checkbox" checked={rulesOn} onChange={(e) => setRulesOn(e.target.checked)} disabled={running} />
                  {t('rules.title')}
                </label>
                <p className="mt-1 text-sm text-muted">{t('rules.hint')}</p>
                {rulesOn ? (
                  <div className="mt-3 grid grid-cols-1 gap-3 sm:grid-cols-2">
                    <div>
                      <label htmlFor="exam-passmode" className="block text-sm font-medium">
                        {t('rules.passMode')}
                      </label>
                      <select id="exam-passmode" className={`${SELECT} mt-1`} value={passMode} disabled={running} onChange={(e) => setPassMode(e.target.value as ExamRulesInput['passMode'])}>
                        <option value="PERCENT">{t('rules.percent')}</option>
                        <option value="CORRECT_COUNT">{t('rules.count')}</option>
                      </select>
                    </div>
                    {passMode === 'PERCENT' ? (
                      <TextField label={t('rules.passScore')} type="number" inputMode="numeric" min={1} max={100} value={passScore} onChange={(e) => setPassScore(e.target.value)} disabled={running} />
                    ) : (
                      <TextField label={t('rules.passCount', { per })} type="number" inputMode="numeric" min={1} max={per} value={passCount} onChange={(e) => setPassCount(e.target.value)} disabled={running} />
                    )}
                    <TextField label={t('rules.attempts')} hint={t('rules.attemptsHint')} type="number" inputMode="numeric" min={1} max={20} value={maxAttempts} onChange={(e) => setMaxAttempts(e.target.value)} disabled={running} />
                    <TextField label={t('rules.wait')} type="number" inputMode="numeric" min={0} max={720} value={waitHours} onChange={(e) => setWaitHours(e.target.value)} disabled={running} />
                    <div>
                      <label htmlFor="exam-show" className="block text-sm font-medium">
                        {t('rules.show')}
                      </label>
                      <select id="exam-show" className={`${SELECT} mt-1`} value={showAnswers} disabled={running} onChange={(e) => setShowAnswers(e.target.value as ExamRulesInput['showAnswers'])}>
                        <option value="AFTER_SUBMIT">{t('rules.showAfterSubmit')}</option>
                        <option value="AFTER_PASS">{t('rules.showAfterPass')}</option>
                        <option value="AFTER_LAST_ATTEMPT">{t('rules.showAfterLast')}</option>
                        <option value="NEVER">{t('rules.showNever')}</option>
                      </select>
                    </div>
                    <div className="flex flex-col justify-end gap-2 text-sm">
                      <label className="inline-flex items-center gap-2">
                        <input type="checkbox" checked={shuffleQuestions} onChange={(e) => setShuffleQuestions(e.target.checked)} disabled={running} />
                        {t('rules.shuffleQuestions')}
                      </label>
                      <label className="inline-flex items-center gap-2">
                        <input type="checkbox" checked={shuffleOptions} onChange={(e) => setShuffleOptions(e.target.checked)} disabled={running} />
                        {t('rules.shuffleOptions')}
                      </label>
                    </div>
                  </div>
                ) : null}
              </>
            )}
          </section>

          {problem && hasInput ? <Notice tone="warning">{t(`problem.${problem}`, { total, max: maxTotal, per })}</Notice> : null}
          {start.isError ? <ErrorNotice error={start.error} /> : null}
          <div className="flex flex-wrap items-center gap-3">
            <Button type="submit" variant="primary" pending={start.isPending} disabled={problem != null || running}>
              {start.isPending ? t('starting') : t('start')}
            </Button>
            <span className="text-xs text-muted">{t('startHint')}</span>
          </div>
        </form>
      )}
    </div>
  );
}
