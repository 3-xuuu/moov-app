'use client';

import { useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { usePathname, useRouter, useSearchParams } from 'next/navigation';
import { useMemo, useRef, useState } from 'react';
import { Button } from '@/shared/ui/Button';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { LoadError } from '@/shared/ui/LoadError';
import { Notice } from '@/shared/ui/Notice';
import { FailureActions, NoRetryNote, OFF_TOPIC, useFailureText } from './FailureActions';
import { GenerateWait } from './GenerateWait';
import { RetryTypeSelect, TYPE_ERRORS, useRetryTypes } from './RetryType';
import { TextField } from '@/shared/ui/TextField';
import { AI_TALK_TASKS } from '@/features/activities/talk/talkTasks';
import { AI_WRITABLE_TASKS } from '@/features/activities/writing/aiTasks';
import { useShellCrumb } from '@/shared/ui/shellCrumb';
import { useLeaveGuard } from '@/shared/useLeaveGuard';
import { findLesson, useCourseTree } from '../courseTree';
import { subjectOf } from '@/shared/courseSubjects';
import { cancelAiJob, useRetryJob } from './aiCourse';
import { aiTypesFor, ENGLISH_ONLY_TYPES, FILE_ACCEPT, type ContentLanguage, fileProblem, markJobSaved, summarize, useAiJob, useAiStatus, useOwnCourses, useSaveDrafts, useStartGenerate, type AiDraft, type AiType } from './aiGenerate';
import { SourceCutNotice, TextFullHint } from './SourceCutNotice';

// Mã khoá, bài học đọc từ URL đi thẳng vào đường dẫn api: chỉ nhận dạng uuid, để `?course=../x` không đổi được đích của lệnh gọi.
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const safeId = (value: string | null) => (value != null && UUID.test(value) ? value : '');

const SELECT =
  'block h-10 w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none transition-colors focus-visible:border-accent focus-visible:outline-2 focus-visible:outline-accent disabled:opacity-60';

const TEXTAREA =
  'block w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 py-2 text-base outline-none transition-colors placeholder:text-muted focus-visible:border-accent focus-visible:outline-2 focus-visible:outline-accent';

/**
 * Tạo bài học bằng AI (Figma V6-04): 1. Nguồn (file, link hay chữ dán), 2. Yêu cầu (chủ đề, hướng dẫn, loại và số bài), 3. Duyệt đề xuất
 * (chọn bản nháp rồi lưu một lần vào bài học). AI chạy ở nền (job); mã job nằm trên URL (`?job=`) nên tải lại trang không mất. Bản nháp chưa lưu
 * thì chưa vào bài học: giáo viên sửa sau khi lưu, ở trình soạn bài thường.
 */
export function AiGenerateScreen({ courseId: fixedCourse, lessonId: fixedLesson }: { courseId?: string; lessonId?: string }) {
  const t = useTranslations('centerAdmin.aiGenerate');
  const tType = useTranslations('centerAdmin.activityType');
  const tTask = useTranslations('centerAdmin.writings.ai');
  const tTalk = useTranslations('centerAdmin.talk');
  const tLeave = useTranslations('centerAdmin.aiLeave');
  const tCommon = useTranslations('common');
  const router = useRouter();
  const pathname = usePathname();
  const params = useSearchParams();
  // Đích (khoá, bài học): cố định khi vào từ trình soạn bài; vào từ trang Khoá học thì chọn ở ô "Thêm vào" và nằm trên URL (`?course=&lesson=`).
  const picking = fixedCourse == null || fixedLesson == null;
  const courseId = fixedCourse ?? safeId(params.get('course'));
  const lessonId = fixedLesson ?? safeId(params.get('lesson'));
  const tree = useCourseTree(courseId, courseId !== '');
  const courses = useOwnCourses(picking);
  const status = useAiStatus();
  const start = useStartGenerate();
  const client = useQueryClient();
  const save = useSaveDrafts(courseId, lessonId);
  const jobId = params.get('job');
  const job = useAiJob(jobId);
  const fileInput = useRef<HTMLInputElement>(null);

  const [file, setFile] = useState<File | null>(null);
  const [fileError, setFileError] = useState<ReturnType<typeof fileProblem>>(null);
  const [url, setUrl] = useState('');
  const [text, setText] = useState('');
  const [topic, setTopic] = useState('');
  const [instructions, setInstructions] = useState('');
  const [section, setSection] = useState('');
  const [writingTask, setWritingTask] = useState('');
  const [talkTask, setTalkTask] = useState('');
  const [language, setLanguage] = useState<ContentLanguage>('auto');
  // Đi từ nút "AI soạn bài nghe" (`?type=LISTENING`) thì chọn sẵn đúng một bài nghe.
  const [counts, setCounts] = useState<Record<AiType, number>>(() => {
    const listening = params.get('type') === 'LISTENING';
    return { MCQ: listening ? 0 : 2, FILL_BLANK: listening ? 0 : 1, MATCH: 0, ORDER: 0, FLASHCARD: 0, CONTENT: 0, NUMERIC: 0, PASSAGE: 0, LISTENING: listening ? 1 : 0, DIALOGUE: 0, WRITING: 0, SPEAKING: 0, TALK: 0, CODE_GRID: 0, CODE_TEXT: 0, APP_BUILDER: 0, BLOCK_STAGE: 0, BLOCK_JR: 0 };
  });
  // Bản nháp bị bỏ chọn (mặc định chọn hết); lưu theo chỉ số nên không mất khi job hỏi lại.
  const [unchecked, setUnchecked] = useState<Set<string>>(new Set());
  // Tiêu đề giáo viên sửa tại chỗ (theo chỉ số bản nháp) và bản nháp đang mở ô sửa. Nội dung bài sửa ở trình soạn bài sau khi lưu.
  const [titles, setTitles] = useState<Record<string, string>>({});
  const [editing, setEditing] = useState<number | null>(null);
  useShellCrumb(tree.data?.title);
  const retry = useRetryJob(jobId);
  const retryTypes = useRetryTypes(jobId);
  const failureText = useFailureText();
  const topicField = useRef<HTMLInputElement>(null);

  // Khoá theo cả mã job: bấm Back về job cũ thì không dính tiêu đề đã sửa của job mới.
  const titleKey = (index: number) => `${jobId ?? ''}:${index}`;
  const maxItems = status.data?.maxItems ?? 5;
  const lesson = tree.data ? findLesson(tree.data, lessonId)?.lesson : undefined;
  const exam = lesson?.kind === 'EXAM';
  // Khoá môn tiếng Anh: "tự động" là tiếng Anh, không theo chữ nguồn (cùng luật với `StudioJobService`).
  const english = subjectOf(tree.data?.subject) === 'LANGUAGE';
  const lessonTypes = aiTypesFor(lesson?.kind, subjectOf(tree.data?.subject));
  // Chỉ tính các dạng đang hiện cho loại bài học này: số đã chọn ở dạng bị ẩn (đổi sang bài học khác loại) không được chặn nút Tạo hay ăn vào trần.
  const total = lessonTypes.reduce((sum, type) => sum + counts[type], 0);
  const back = `/admin/courses/${courseId}/lessons/${lessonId}`;
  const hasInput = file != null || url.trim() !== '' || text.trim() !== '' || topic.trim() !== '' || instructions.trim() !== '';
  // `job.isPending` (có mã job, chưa có dữ liệu) cũng là đang chạy: nếu không, nút Tạo bài sáng lại trong lúc job mới chưa tải xong và bấm đúp ra 409.
  const running = start.isPending || (jobId != null && job.isPending) || job.data?.status === 'PENDING' || job.data?.status === 'RUNNING';
  // AI đang sinh bài thì không được rời trang: hỏi lại, và rời thì dừng job. Rời khi lời gọi tạo job còn đang bay (chưa có mã job) thì dừng ngay khi job được tạo.
  const leftEarly = useRef(false);
  useLeaveGuard(running, tLeave('warning'), () => {
    if (jobId) cancelAiJob(jobId);
    else leftEarly.current = true;
  });
  // Chỉ nhận bản nháp của job thuộc bài học này: `?job=` của bài khác thì không cho lưu vào đây.
  // Đã lưu rồi (mở lại từ chuông thông báo) cũng không: lưu lần nữa là nhân đôi bài.
  const drafts = useMemo(() => (job.data?.status === 'DONE' && job.data.lessonId === lessonId && !job.data.saved ? job.data.drafts : []), [job.data, lessonId]);
  const chosen = drafts.filter((d) => !unchecked.has(titleKey(d.index))).map((d) => ({ ...d, title: (titles[titleKey(d.index)] ?? d.title).trim() || d.title }));

  if (status.isPending || (!picking && tree.isPending) || (picking && courses.isPending)) return <p className="text-sm text-muted">{tCommon('loading')}</p>;
  if (!picking && (tree.isError || !tree.data || !lesson)) {
    return (
      <div className="flex flex-col items-start gap-3">
        {tree.isError ? <LoadError error={tree.error} onRetry={() => tree.refetch()} /> : <Notice tone="error">{t('lessonNotFound')}</Notice>}
        <Link href={`/admin/courses/${courseId}`} className="text-sm font-medium text-accent-ink underline-offset-2 hover:underline">
          {t('backToCourse')}
        </Link>
      </div>
    );
  }
  if (!status.data?.available) {
    return (
      <div className="flex flex-col items-start gap-3">
        <Notice tone="info">{t('unavailable')}</Notice>
        <Link href={picking ? '/admin/courses' : back} className="text-sm font-medium text-accent-ink underline-offset-2 hover:underline">
          {picking ? t('backToCourses') : t('backToLesson')}
        </Link>
      </div>
    );
  }

  function chooseTarget(course: string, lessonValue: string) {
    const next = new URLSearchParams();
    if (course) next.set('course', course);
    if (lessonValue) next.set('lesson', lessonValue);
    setUnchecked(new Set());
    save.reset();
    router.replace(next.size > 0 ? `${pathname}?${next.toString()}` : pathname, { scroll: false });
  }

  function pickFile(file: File | null) {
    const problem = file ? fileProblem(file) : null;
    setFileError(problem);
    // Xoá giá trị ô file: không thì chọn lại đúng file vừa bỏ sẽ không phát sự kiện change.
    if (fileInput.current) fileInput.current.value = '';
    setFile(problem ? null : file);
  }

  function setCount(type: AiType, delta: number) {
    setCounts((current) => {
      const next = Math.max(0, current[type] + delta);
      const others = lessonTypes.reduce((sum, key) => sum + (key === type ? 0 : current[key]), 0);
      return next + others > maxItems ? current : { ...current, [type]: next };
    });
  }

  async function generate() {
    // Trần có thể thấp hơn mặc định 3 bài của form (setting ai.studio_max_items hạ xuống): cắt bớt thay vì gửi lên để nhận 400.
    let room = maxItems;
    const types = lessonTypes.flatMap((type) => {
      const n = Math.min(counts[type], room);
      room -= n;
      return Array<AiType>(n).fill(type);
    });
    if (types.length === 0) return;
    setUnchecked(new Set());
    save.reset();
    setTitles({});
    setEditing(null);
    const created = await start.mutateAsync({ courseId, lessonId, types, topic, instructions, sourceText: text, sourceUrl: url, section: exam ? section : '', writingTask: types.includes('WRITING') ? writingTask : '', talkTask: types.includes('TALK') ? talkTask : '', language, file });
    if (leftEarly.current) {
      cancelAiJob(created.id);
      return;
    }
    const next = new URLSearchParams({ job: created.id });
    if (picking) {
      next.set('course', courseId);
      next.set('lesson', lessonId);
    }
    router.replace(`${pathname}?${next.toString()}`, { scroll: false });
  }

  async function saveChosen(picked: AiDraft[]) {
    await save.mutateAsync(picked);
    if (jobId) await markJobSaved(client, jobId);
    // Bỏ `?job=` khỏi lịch sử trước khi đi: bấm Back mà còn job thì bản nháp đã lưu hiện lại và lưu lần nữa sẽ nhân đôi bài.
    router.replace(pathname, { scroll: false });
    router.push(back);
  }

  const failure = job.data?.status === 'FAILED' ? (job.data.errorCode ?? 'FAILED') : null;
  const retryable = (job.data?.failed ?? []).filter((failed) => failed.retryable && failed.errorReason !== OFF_TOPIC);
  // Cả job hỏng thì không soạn lại được từng bài: chủ đề gợi ý điền vào ô chủ đề để giáo viên tạo lượt mới.
  const failureTopics = failure && job.data?.lessonId === lessonId ? [...new Set(job.data.failed.flatMap((failed) => failed.suggestedTopics ?? []))].slice(0, 4) : [];
  // Có nút chủ đề thì câu báo phải nói về đúng chuyện chủ đề, dù bài hỏng đầu tiên có lý do khác.
  const failureReason = failureTopics.length > 0 ? OFF_TOPIC : job.data?.failed.find((failed) => failed.errorCode === failure && failed.errorReason)?.errorReason;

  function fillTopic(value: string) {
    setTopic(value);
    // Trên điện thoại ô chủ đề nằm khuất phía trên: đưa focus về đó để giáo viên thấy chữ đã điền.
    topicField.current?.focus();
  }

  return (
    <div>
      <nav aria-label={t('breadcrumb')} className="flex flex-wrap items-center gap-x-2 gap-y-1 text-sm text-muted">
        {picking ? (
          <Link href="/admin/courses" className="underline-offset-2 hover:underline">
            {t('coursesCrumb')}
          </Link>
        ) : (
          <>
            <Link href={`/admin/courses/${courseId}`} className="underline-offset-2 hover:underline">
              {tree.data?.title}
            </Link>
            <span aria-hidden="true">›</span>
            <Link href={back} className="underline-offset-2 hover:underline">
              {lesson?.title}
            </Link>
          </>
        )}
        <span aria-hidden="true">›</span>
        <b className="font-semibold text-ink">{t('crumb')}</b>
      </nav>
      <h1 className="mt-3 text-2xl font-semibold">{t('title')}</h1>
      <p className="mt-1 max-w-[62ch] text-sm text-muted">{t('subtitle')}</p>

      <div className="mt-6 grid gap-8 lg:grid-cols-[minmax(0,5fr)_minmax(0,7fr)]">
        <div className="flex flex-col gap-8">
          <section aria-labelledby="ai-source">
            <h2 id="ai-source" className="text-base font-semibold">
              {t('source.title')}
            </h2>
            <div className="mt-3 rounded-[var(--radius-card)] border border-dashed border-control bg-surface p-4">
              <input
                ref={fileInput}
                type="file"
                accept={FILE_ACCEPT}
                className="sr-only"
                aria-label={t('source.file')}
                onChange={(event) => pickFile(event.target.files?.[0] ?? null)}
              />
              {file ? (
                <p className="text-sm">
                  <b className="font-semibold">{file.name}</b> <span className="text-muted">· {t('source.size', { mb: (file.size / 1024 / 1024).toFixed(1) })}</span>
                </p>
              ) : (
                <p className="text-sm text-muted">{t('source.fileHint')}</p>
              )}
              <div className="mt-3 flex gap-2">
                <Button onClick={() => fileInput.current?.click()} disabled={running}>
                  {file ? t('source.change') : t('source.choose')}
                </Button>
                {file ? (
                  <Button variant="ghost" onClick={() => pickFile(null)} disabled={running}>
                    {t('source.remove')}
                  </Button>
                ) : null}
              </div>
              {fileError ? <p className="mt-2 text-xs text-negative">{t(fileError === 'size' ? 'source.fileTooLarge' : fileError === 'notPdf' ? 'source.fileNotPdf' : 'source.fileInvalid')}</p> : null}
            </div>
            <TextField className="mt-4" label={t('source.url')} hint={t('source.urlHint')} type="url" inputMode="url" value={url} onChange={(e) => setUrl(e.target.value)} disabled={running} />
            <label htmlFor="ai-text" className="mb-2 mt-4 block text-sm font-medium">
              {t('source.text')}
            </label>
            <textarea id="ai-text" rows={4} className={TEXTAREA} value={text} maxLength={status.data.sourceMaxChars} onChange={(e) => setText(e.target.value)} disabled={running} />
            <TextFullHint value={text} max={status.data.sourceMaxChars} />
          </section>

          <section aria-labelledby="ai-request">
            <h2 id="ai-request" className="text-base font-semibold">
              {t('request.title')}
            </h2>
            {picking ? (
              <div className="mt-3 flex flex-col gap-3">
                <div>
                  <label htmlFor="ai-course" className="mb-2 block text-sm font-medium">
                    {t('request.course')}
                  </label>
                  <select id="ai-course" className={SELECT} value={courseId} disabled={running} onChange={(e) => chooseTarget(e.target.value, '')}>
                    <option value="">{t('request.pickCourse')}</option>
                    {(courses.data?.items ?? []).map((course) => (
                      <option key={course.id} value={course.id}>
                        {course.title}
                      </option>
                    ))}
                  </select>
                  {courses.isError ? <LoadError error={courses.error} onRetry={() => courses.refetch()} /> : null}
                  {courses.isSuccess && (courses.data?.items ?? []).length === 0 ? <p className="mt-1.5 text-xs text-muted">{t('request.noCourses')}</p> : null}
                </div>
                {courseId !== '' ? (
                  <div>
                    <label htmlFor="ai-lesson" className="mb-2 block text-sm font-medium">
                      {t('request.lesson')}
                    </label>
                    {tree.isError ? (
                      <LoadError error={tree.error} onRetry={() => tree.refetch()} />
                    ) : (
                      <select id="ai-lesson" className={SELECT} value={lessonId} disabled={running || !tree.data} onChange={(e) => chooseTarget(courseId, e.target.value)}>
                        <option value="">{t('request.pickLesson')}</option>
                        {(tree.data?.modules ?? []).flatMap((module) =>
                          (module.lessons ?? []).map((entry) => (
                            <option key={entry.id} value={entry.id}>
                              {module.title} · {entry.title}
                            </option>
                          )),
                        )}
                      </select>
                    )}
                    {tree.data && (tree.data.modules ?? []).every((m) => (m.lessons ?? []).length === 0) ? <p className="mt-1.5 text-xs text-muted">{t('request.noLessons')}</p> : null}
                    {tree.data && lessonId !== '' && !lesson ? <p className="mt-1.5 text-xs text-negative">{t('lessonNotFound')}</p> : null}
                  </div>
                ) : null}
              </div>
            ) : (
              <p className="mt-1 text-sm text-muted">{t('request.addTo', { lesson: lesson?.title ?? '' })}</p>
            )}
            <TextField ref={topicField} className="mt-3" label={t('request.topic')} maxLength={300} value={topic} onChange={(e) => setTopic(e.target.value)} disabled={running} />
            <label htmlFor="ai-instructions" className="mb-2 mt-4 block text-sm font-medium">
              {t('request.instructions')}
            </label>
            <textarea id="ai-instructions" rows={3} className={TEXTAREA} maxLength={2000} value={instructions} onChange={(e) => setInstructions(e.target.value)} disabled={running} />
            <div className="mt-4">
              <label htmlFor="ai-language" className="mb-2 block text-sm font-medium">
                {t('request.language')}
              </label>
              <select id="ai-language" className={SELECT} value={language} disabled={running} onChange={(e) => setLanguage(e.target.value as ContentLanguage)}>
                <option value="auto">{t(english ? 'request.languages.autoEnglish' : 'request.languages.auto')}</option>
                <option value="en">{t('request.languages.en')}</option>
                <option value="vi">{t('request.languages.vi')}</option>
              </select>
              <p className="mt-1.5 text-xs text-muted">{t(english ? 'request.languageHintEnglish' : 'request.languageHint')}</p>
            </div>
            {exam ? <TextField className="mt-4" label={t('request.section')} maxLength={60} value={section} onChange={(e) => setSection(e.target.value)} disabled={running} /> : null}
            <fieldset className="mt-4">
              <legend className="mb-2 text-sm font-medium">{t('request.types', { count: total, max: maxItems })}</legend>
              <ul className="flex flex-col gap-2">
                {lessonTypes.map((type) => (
                  <li key={type} className="flex items-center justify-between gap-3 rounded-[var(--radius-control)] border border-control bg-surface px-3 py-2">
                    <span className="text-sm">{tType(type)}</span>
                    <span className="flex items-center gap-2">
                      <button
                        type="button"
                        aria-label={t('request.less', { type: tType(type) })}
                        disabled={running || counts[type] === 0}
                        onClick={() => setCount(type, -1)}
                        className="size-9 rounded-[var(--radius-control)] border border-control text-lg leading-none hover:bg-raised disabled:opacity-40 focus-visible:outline-2 focus-visible:outline-accent"
                      >
                        −
                      </button>
                      <output aria-live="polite" className="w-5 text-center text-sm font-semibold tabular-nums">
                        {counts[type]}
                      </output>
                      <button
                        type="button"
                        aria-label={t('request.more', { type: tType(type) })}
                        disabled={running || total >= maxItems}
                        onClick={() => setCount(type, 1)}
                        className="size-9 rounded-[var(--radius-control)] border border-control text-lg leading-none hover:bg-raised disabled:opacity-40 focus-visible:outline-2 focus-visible:outline-accent"
                      >
                        +
                      </button>
                    </span>
                  </li>
                ))}
              </ul>
            </fieldset>
            {lessonTypes.includes('WRITING') && counts.WRITING > 0 ? (
              <div className="mt-4">
                <label htmlFor="ai-writing-task" className="mb-2 block text-sm font-medium">
                  {t('request.writingTask')}
                </label>
                <select id="ai-writing-task" className={SELECT} value={writingTask} disabled={running} onChange={(e) => setWritingTask(e.target.value)}>
                  <option value="">{t('request.writingTaskNone')}</option>
                  {AI_WRITABLE_TASKS.map((item) => (
                    <option key={`${item.rubric}/${item.taskType}`} value={`${item.rubric}/${item.taskType}`}>
                      {tTask(`rubric.${item.rubric}`)} · {tTask(`taskType.${item.taskType}`)}
                    </option>
                  ))}
                </select>
                <p className="mt-1.5 text-xs text-muted">{t('request.writingTaskHint')}</p>
              </div>
            ) : null}
            {lessonTypes.includes('TALK') && counts.TALK > 0 ? (
              <div className="mt-4">
                <label htmlFor="ai-talk-task" className="mb-2 block text-sm font-medium">
                  {t('request.talkTask')}
                </label>
                <select id="ai-talk-task" className={SELECT} value={talkTask} disabled={running} onChange={(e) => setTalkTask(e.target.value)}>
                  <option value="">{t('request.talkTaskNone')}</option>
                  {AI_TALK_TASKS.map((item) => (
                    <option key={`${item.rubric}/${item.taskType}`} value={`${item.rubric}/${item.taskType}`}>
                      {tTalk(`rubricNames.${item.rubric}`)} · {tTalk(`taskType.${item.taskType}`)}
                    </option>
                  ))}
                </select>
                <p className="mt-1.5 text-xs text-muted">{t('request.talkTaskHint')}</p>
              </div>
            ) : null}
            {ENGLISH_ONLY_TYPES.some((type) => lessonTypes.includes(type) && counts[type] > 0) ? <p className="mt-4 text-xs text-muted">{t('request.englishOnly')}</p> : null}
            {start.isError ? (
              <div className="mt-3">
                <ErrorNotice error={start.error} />
              </div>
            ) : null}
            <Button className="mt-4" variant="primary" pending={running} disabled={total === 0 || !hasInput || fileError !== null || !lesson} onClick={() => void generate().catch(() => undefined)}>
              {running ? t('generating') : t('generate')}
            </Button>
          </section>
        </div>

        <section aria-labelledby="ai-review" aria-live="polite">
          {job.data?.lessonId === lessonId && job.data.sourceCut?.length ? (
            <div className="mb-3">
              <SourceCutNotice cuts={job.data.sourceCut} />
            </div>
          ) : null}
          <div className="flex items-center justify-between gap-3">
            <h2 id="ai-review" className="text-base font-semibold">
              {t('review.title')}
            </h2>
            {drafts.length > 0 ? (
              <div className="flex items-center gap-3 text-sm">
                <span className="text-muted">{t('review.chosen', { n: chosen.length, total: drafts.length })}</span>
                <button
                  type="button"
                  className="font-medium text-accent-ink underline-offset-2 hover:underline"
                  onClick={() => setUnchecked(chosen.length === drafts.length ? new Set(drafts.map((d) => titleKey(d.index))) : new Set())}
                >
                  {chosen.length === drafts.length ? t('review.clearAll') : t('review.selectAll')}
                </button>
              </div>
            ) : null}
          </div>

          {!jobId && !start.isPending ? <p className="mt-3 rounded-[var(--radius-card)] border border-dashed border-control p-6 text-sm text-muted">{t('review.empty')}</p> : null}
          {job.data?.saved && job.data.lessonId === lessonId ? (
            <div className="mt-3 flex flex-col items-start gap-3">
              <Notice tone="info">{t('review.alreadySaved')}</Notice>
              <Link href={back} className="text-sm font-medium text-accent-ink underline-offset-2 hover:underline">
                {t('backToLesson')}
              </Link>
            </div>
          ) : null}
          {running ? <GenerateWait job={job.data?.lessonId === lessonId ? job.data : undefined} requested={total} /> : null}
          {job.isError && !job.data ? (
            <LoadError error={job.error} onRetry={() => job.refetch()} className="mt-3" />
          ) : null}
          {failure ? (
            <div className="mt-3">
              <Notice tone="error">
                {failureText(failure, failureReason)}
                {!failureReason && TYPE_ERRORS.includes(failure) ? <span className="mt-1 block">{t('review.tryOtherType')}</span> : null}
              </Notice>
              {failureTopics.length > 0 ? (
                <div className="mt-2 flex flex-wrap gap-2">
                  {failureTopics.map((value) => (
                    <Button key={value} className="!h-auto min-h-10 max-w-full py-1.5 text-left" disabled={running} onClick={() => fillTopic(value)}>
                      {t('failureHelp.fillTopic', { topic: value })}
                    </Button>
                  ))}
                  {!file && !url.trim() && !text.trim() ? <p className="basis-full text-xs text-muted">{t('failureHelp.sourceMissing')}</p> : null}
                </div>
              ) : null}
            </div>
          ) : null}

          {drafts.length > 0 ? (
            <>
              {job.data && job.data.failed.length > 0 ? (
                <div className="mt-3">
                  <Notice tone="warning">{t('review.someFailed', { n: job.data.failed.length })}</Notice>
                  <ul aria-label={t('review.failedList')} className="mt-2 flex flex-col divide-y divide-control rounded-[var(--radius-card)] border border-control bg-surface">
                    {job.data.failed.map((failed) => {
                      const name = t('review.failedItem', { n: failed.index + 1, type: tType.has(failed.type) ? tType(failed.type) : failed.type });
                      const busy = running || retry.isPending || save.isPending;
                      return (
                        <li key={failed.index} className="flex flex-wrap items-start justify-between gap-x-3 gap-y-2 px-4 py-2.5">
                          <span className="min-w-0 flex-1 basis-48">
                            <span className="block text-sm font-medium">{name}</span>
                            <span className="mt-0.5 block text-xs text-negative">{failureText(failed.errorCode, failed.errorReason)}</span>
                            <NoRetryNote item={failed} />
                          </span>
                          {failed.retryable && failed.errorReason !== OFF_TOPIC ? (
                            <span className="flex max-w-full flex-wrap items-center justify-end gap-2">
                              <RetryTypeSelect item={failed} name={name} value={retryTypes.typeOf(failed)} disabled={busy} onChange={(type) => retryTypes.pick(failed.index, type)} />
                              <Button variant="ghost" aria-label={t('review.retryItem', { name })} disabled={busy} onClick={() => retry.mutate({ items: [failed.index], types: retryTypes.changes([failed]) })}>
                                {t('review.retry')}
                              </Button>
                            </span>
                          ) : null}
                          <FailureActions item={failed} name={name} disabled={busy} onRetry={retry.mutate} />
                        </li>
                      );
                    })}
                  </ul>
                  {retryable.length > 0 ? (
                    <div className="mt-2 flex flex-wrap items-center gap-3">
                      <Button pending={retry.isPending} disabled={running || save.isPending} onClick={() => retry.mutate({ types: retryTypes.changes(retryable) })}>
                        {t('review.retryFailed', { n: retryable.length })}
                      </Button>
                      <span className="text-xs text-muted">{t('review.retryHint')}</span>
                    </div>
                  ) : null}
                  {retry.isError ? (
                    <div className="mt-2">
                      <ErrorNotice error={retry.error} />
                    </div>
                  ) : null}
                </div>
              ) : null}
              <ul className="mt-3 flex flex-col divide-y divide-control rounded-[var(--radius-card)] border border-control bg-surface">
                {drafts.map((draft) => {
                  const detail = summarize(draft.type, draft.content);
                  const id = `ai-draft-${draft.index}`;
                  return (
                    <li key={draft.index}>
                      <label htmlFor={id} className="flex cursor-pointer items-start gap-3 px-4 py-3 hover:bg-raised">
                        <input
                          id={id}
                          type="checkbox"
                          className="mt-1 size-5 shrink-0 accent-[var(--color-accent)]"
                          checked={!unchecked.has(titleKey(draft.index))}
                          onChange={(event) =>
                            setUnchecked((current) => {
                              const next = new Set(current);
                              if (event.target.checked) next.delete(titleKey(draft.index));
                              else next.add(titleKey(draft.index));
                              return next;
                            })
                          }
                        />
                        <span className="min-w-0 flex-1">
                          <span className="block text-[11px] font-semibold uppercase tracking-wide text-muted">{tType(draft.type)}</span>
                          {editing === draft.index ? null : <span className="block text-sm font-medium">{titles[titleKey(draft.index)] ?? draft.title}</span>}
                          {detail ? <span className="mt-0.5 block line-clamp-2 text-[13px] text-muted">{detail}</span> : null}
                        </span>
                      </label>
                      <div className="flex items-center gap-2 px-4 pb-3 pl-[3.25rem]">
                        {editing === draft.index ? (
                          <>
                            <input
                              aria-label={t('review.titleLabel')}
                              autoFocus
                              maxLength={200}
                              value={titles[titleKey(draft.index)] ?? draft.title}
                              onChange={(e) => setTitles((current) => ({ ...current, [titleKey(draft.index)]: e.target.value }))}
                              onKeyDown={(e) => e.key === 'Enter' && setEditing(null)}
                              className="h-9 min-w-0 flex-1 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-sm outline-none focus-visible:border-accent focus-visible:outline-2 focus-visible:outline-accent"
                            />
                            <button type="button" className="text-sm font-medium text-accent-ink underline-offset-2 hover:underline" onClick={() => setEditing(null)}>
                              {t('review.editDone')}
                            </button>
                          </>
                        ) : (
                          <button type="button" className="text-sm font-medium text-accent-ink underline-offset-2 hover:underline" onClick={() => setEditing(draft.index)}>
                            {t('review.edit')}
                          </button>
                        )}
                      </div>
                    </li>
                  );
                })}
              </ul>
              {save.isError ? (
                <div className="mt-3">
                  <ErrorNotice error={save.error} />
                </div>
              ) : null}
              <div className="mt-4 flex flex-wrap items-center gap-3">
                <Button variant="primary" pending={save.isPending} disabled={chosen.length === 0 || retry.isPending} onClick={() => void saveChosen(chosen).catch(() => undefined)}>
                  {t('review.save', { n: chosen.length })}
                </Button>
                <Button
                  disabled={running || total === 0 || !hasInput || !lesson}
                  onClick={() => {
                    // Tạo lại bỏ các tiêu đề đã sửa, lựa chọn và tốn thêm một lượt trong hạn mức ngày: hỏi trước khi mất công sửa.
                    if ((Object.keys(titles).length > 0 || unchecked.size > 0) && !window.confirm(t('review.confirmRegenerate'))) return;
                    void generate().catch(() => undefined);
                  }}
                >
                  {t('review.regenerate')}
                </Button>
                <span className="text-xs text-muted">{t('review.saveHint')}</span>
              </div>
            </>
          ) : null}
        </section>
      </div>
    </div>
  );
}
