'use client';

import { useTranslations } from 'next-intl';
import { usePathname, useRouter } from 'next/navigation';
import { useId, useState, type ComponentProps, type ReactNode } from 'react';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import {
  MAX_LESSONS,
  MAX_PER_LEVEL,
  OBJECTIVE_MAX,
  TITLE_MAX,
  TOPIC_MAX,
  addPlan,
  fromDraft,
  outlineProblem,
  outlineTotals,
  removeLesson,
  removeModule,
  removePlan,
  setLesson,
  setModuleTitle,
  setOutlineTitle,
  setPlan,
  toDraft,
  typesOf,
  useStartContent,
  type DraftLesson,
  type DraftModule,
  type DraftOutline,
  type Outline,
} from './aiCourse';

const FIELD =
  'block h-10 w-full min-w-0 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none transition-colors placeholder:text-muted focus-visible:border-accent focus-visible:outline-2 focus-visible:outline-accent aria-invalid:border-negative';

/** Ô phụ (mục tiêu bài học): chữ nhỏ và nhạt hơn ô tên để không lẫn với tên bài học ngay trên nó. */
const FIELD_SMALL =
  'block h-9 w-full min-w-0 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-sm text-muted outline-none transition-colors placeholder:text-muted focus-visible:border-accent focus-visible:text-ink focus-visible:outline-2 focus-visible:outline-accent';

const TEXT_BUTTON = 'inline-flex min-h-11 items-center rounded-[var(--radius-control)] px-2 text-sm font-medium focus-visible:outline-2 focus-visible:outline-accent disabled:cursor-not-allowed disabled:opacity-40';

/** Ô nhập có nhãn đọc được cho trình đọc màn hình (nhãn nhìn thấy sẽ lặp "Tên bài học" ở từng dòng); nhãn gồm cả vị trí để phân biệt các ô giống nhau. */
function Field({ label, invalid, small, ...input }: { label: string; invalid?: boolean; small?: boolean } & Omit<ComponentProps<'input'>, 'id' | 'aria-label' | 'className'>) {
  const id = useId();
  return (
    <>
      <label htmlFor={id} className="sr-only">
        {label}
      </label>
      <input id={id} aria-invalid={invalid || undefined} className={small ? FIELD_SMALL : FIELD} {...input} />
    </>
  );
}

/**
 * Bước 2 của "tạo cả khoá": xem và sửa dàn bài AI lập (chương, bài học, kế hoạch bài tập). Chỉ sửa cấu trúc: đổi tên, xoá, thêm bài tập, đổi loại,
 * sửa chủ đề (không kéo thả: thứ tự sửa được ở Studio sau khi tạo khoá). Luật của api (`CourseOutlines`) kiểm ngay ở đây để nút "Tạo bài tập" không
 * bị 400. Loại bài chọn được là các loại có trong dàn bài AI lập (đã qua lựa chọn ở bước 1), nên api không từ chối loại nào.
 *
 * Phần gửi đi nằm ở {@link OutlineForm} (dùng chung với bộ soạn khung mẫu khoá học của Moov admin, C2); ở đây chỉ nối nó với job sinh bài.
 */
export function OutlineEditor({ jobId, outline, maxActivities, copy }: { jobId: string; outline: Outline; maxActivities: number; copy?: OutlineCopy }) {
  const router = useRouter();
  const pathname = usePathname();
  const start = useStartContent(jobId);
  const t = useTranslations('centerAdmin.aiCourse.editor');
  // Bài kiểm tra cuối mỗi chương (Nhóm 12): bật thì mỗi chương có thêm một đề CHECKPOINT do AI soạn từ nội dung chương.
  const [examOn, setExamOn] = useState(false);
  const [examQuestions, setExamQuestions] = useState('5');
  const questions = Number.parseInt(examQuestions, 10);
  const examValid = !examOn || (Number.isInteger(questions) && questions >= 1 && questions <= 20);
  return (
    <OutlineForm
      copy={copy}
      extra={
        <div className="flex flex-col gap-2 border-t border-control pt-3">
          <label className="flex items-start gap-2 text-sm font-medium">
            <input type="checkbox" className="mt-0.5 size-4 accent-[var(--color-accent)]" checked={examOn} disabled={start.isPending} onChange={(e) => setExamOn(e.target.checked)} />
            {t('chapterExam.label')}
          </label>
          {examOn ? (
            <div>
              <label htmlFor="chapter-exam-questions" className="block text-xs text-muted">
                {t('chapterExam.questions')}
              </label>
              <input
                id="chapter-exam-questions"
                type="number"
                inputMode="numeric"
                min={1}
                max={20}
                value={examQuestions}
                disabled={start.isPending}
                aria-invalid={!examValid || undefined}
                onChange={(e) => setExamQuestions(e.target.value)}
                className="mt-1 block h-9 w-24 rounded-[var(--radius-control)] border border-control bg-surface px-2 text-base outline-none focus-visible:border-accent focus-visible:outline-2 focus-visible:outline-accent"
              />
              <p className="mt-1 text-xs text-muted">{examValid ? t('chapterExam.hint') : t('chapterExam.invalid')}</p>
            </div>
          ) : null}
        </div>
      }
      extraInvalid={!examValid}
      outline={outline}
      maxActivities={maxActivities}
      types={typesOf(outline)}
      pending={start.isPending}
      error={start.isError ? start.error : null}
      reset={start.reset}
      submit={async (edited) => {
        const created = await start.mutateAsync({ outline: edited, chapterExamQuestions: examOn ? questions : null });
        router.replace(`${pathname}?job=${created.id}`, { scroll: false });
      }}
    />
  );
}

/**
 * Chữ tuỳ chỉnh của {@link OutlineForm}: mặc định là chữ của bước "tạo cả khoá bằng AI".
 *
 * @param once dòng nhắc dưới nút; null để bỏ
 */
export type OutlineCopy = { hideTitle?: boolean; lockModuleTitle?: boolean; titleLabel?: string; title?: string; hint?: string; actionTitle?: string; submit?: string; pending?: string; once?: string | null };

/**
 * Bộ sửa khung chương, bài học, gợi ý bài tập, không biết gì về nơi gửi: `submit` do người dùng component nối (sinh bài bằng AI, lưu mẫu khoá học).
 * Component khởi tạo state MỘT lần từ `outline` (người dùng nên đặt `key` theo nguồn): sửa dở không bị dữ liệu tải lại ghi đè.
 *
 * @param types các loại bài chọn được cho một gợi ý
 * @param allowEmpty khung không có gợi ý bài tập vẫn hợp lệ (mẫu khoá học); dàn bài để AI sinh bài thì phải có ít nhất một
 */
export function OutlineForm({
  outline,
  maxActivities,
  types: typeOptions,
  allowEmpty = false,
  submit,
  pending,
  error,
  reset,
  copy = {},
  extra,
  extraInvalid = false,
}: {
  /** Phần tuỳ chọn thêm trên nút gửi (bài kiểm tra cuối chương); `extraInvalid` khoá nút khi phần đó chưa hợp lệ. */
  extra?: ReactNode;
  extraInvalid?: boolean;
  outline: Outline;
  maxActivities: number;
  types: string[];
  allowEmpty?: boolean;
  submit: (outline: Outline) => Promise<unknown>;
  pending: boolean;
  error: unknown;
  reset: () => void;
  copy?: OutlineCopy;
}) {
  const t = useTranslations('centerAdmin.aiCourse.editor');
  const tType = useTranslations('centerAdmin.activityType');
  const errorText = useErrorMessage();
  const [draft, setDraft] = useState<DraftOutline>(() => toDraft(outline));
  const types = typeOptions;

  const totals = outlineTotals(draft);
  const problem = outlineProblem(draft, maxActivities, allowEmpty);
  const full = totals.activities >= maxActivities;

  function edit(fn: (d: DraftOutline) => DraftOutline) {
    reset();
    setDraft(fn);
  }

  async function generate() {
    if (problem != null) return;
    await submit(fromDraft(draft));
  }

  return (
    <div className="grid gap-6 lg:grid-cols-[minmax(0,1fr)_20rem] lg:items-start">
      <div className="flex min-w-0 flex-col gap-4">
        <div>
          <h2 className="text-base font-semibold">{copy.title ?? t('title')}</h2>
          <p className="mt-1 text-sm text-muted">{copy.hint ?? t('hint')}</p>
        </div>
        <div className={copy.hideTitle ? 'hidden' : undefined}>
          <label htmlFor="outline-title" className="mb-2 block text-sm font-medium">
            {copy.titleLabel ?? t('courseTitle')}
          </label>
          <input id="outline-title" className={FIELD} maxLength={TITLE_MAX} value={draft.title} aria-invalid={draft.title.trim() === '' || undefined} onChange={(e) => edit((d) => setOutlineTitle(d, e.target.value))} />
          {draft.description.trim() !== '' ? <p className="mt-1.5 text-[13px] text-muted">{draft.description}</p> : null}
        </div>
        <p className="text-sm text-muted" aria-live="polite">
          {t('totals', { modules: totals.modules, lessons: totals.lessons, activities: totals.activities })}
        </p>
        <ul className="flex flex-col gap-4">
          {draft.modules.map((module, index) => (
            <ModuleCard
              key={module.k}
              module={module}
              index={index}
              onlyModule={draft.modules.length === 1}
              lockTitle={copy.lockModuleTitle}
              types={types}
              canAdd={!full}
              edit={edit}
              tType={(type) => (tType.has(type) ? tType(type) : type)}
            />
          ))}
        </ul>
      </div>

      <aside className="flex flex-col gap-3 rounded-[var(--radius-card)] bg-raised p-4 lg:sticky lg:top-4" aria-labelledby="outline-action">
        <h2 id="outline-action" className="text-base font-semibold">
          {copy.actionTitle ?? t('actionTitle')}
        </h2>
        <dl className="grid grid-cols-[1fr_auto] gap-x-4 gap-y-1 text-sm">
          <dt className="text-muted">{t('modules')}</dt>
          <dd className="text-right font-medium tabular-nums">{totals.modules}</dd>
          <dt className="text-muted">{t('lessons')}</dt>
          <dd className={`text-right font-medium tabular-nums ${totals.lessons > MAX_LESSONS ? 'text-negative' : ''}`}>
            {totals.lessons}/{MAX_LESSONS}
          </dd>
          <dt className="text-muted">{t('activities')}</dt>
          <dd className={`text-right font-medium tabular-nums ${totals.activities > maxActivities ? 'text-negative' : ''}`}>
            {totals.activities}/{maxActivities}
          </dd>
        </dl>
        {problem ? (
          <p role="alert" className="text-sm font-medium text-negative">
            {t(`problem.${problem}`, { maxLessons: MAX_LESSONS, maxActivities })}
          </p>
        ) : null}
        {extra}
        {error ? <Notice tone="error">{errorText(error)}</Notice> : null}
        <Button variant="primary" pending={pending} disabled={problem != null || extraInvalid} onClick={() => void generate().catch(() => undefined)}>
          {pending ? (copy.pending ?? t('generating')) : (copy.submit ?? t('generate'))}
        </Button>
        {copy.once === null ? null : <p className="text-xs text-muted">{copy.once ?? t('once')}</p>}
      </aside>
    </div>
  );
}

function ModuleCard({
  module,
  index,
  onlyModule,
  lockTitle,
  types,
  canAdd,
  edit,
  tType,
}: {
  lockTitle?: boolean;
  module: DraftModule;
  index: number;
  onlyModule: boolean;
  types: string[];
  canAdd: boolean;
  edit: (fn: (d: DraftOutline) => DraftOutline) => void;
  tType: (type: string) => string;
}) {
  const t = useTranslations('centerAdmin.aiCourse.editor');
  const n = index + 1;
  return (
    <li className="rounded-[var(--radius-card)] border border-control bg-surface">
      <div className="flex items-center gap-2 px-4 pt-3">
        <div className="min-w-0 flex-1">
          <Field label={t('moduleTitle', { n })} placeholder={t('moduleTitle', { n })} maxLength={TITLE_MAX} value={module.title} readOnly={lockTitle} invalid={module.title.trim() === ''} onChange={(e) => edit((d) => setModuleTitle(d, module.k, e.target.value))} />
        </div>
        <button
          type="button"
          disabled={onlyModule}
          onClick={() => edit((d) => removeModule(d, module.k))}
          aria-label={t('removeModule', { n })}
          className={`${TEXT_BUTTON} text-negative hover:bg-pill-negative-bg`}
        >
          {t('remove')}
        </button>
      </div>
      <ul className="mt-3 flex flex-col gap-3 px-4 pb-4">
        {module.lessons.map((lesson, lessonIndex) => (
          <LessonCard key={lesson.k} moduleKey={module.k} lesson={lesson} label={`${n}.${lessonIndex + 1}`} onlyLesson={module.lessons.length === 1} types={types} canAdd={canAdd} edit={edit} tType={tType} />
        ))}
      </ul>
    </li>
  );
}

function LessonCard({
  moduleKey,
  lesson,
  label,
  onlyLesson,
  types,
  canAdd,
  edit,
  tType,
}: {
  moduleKey: string;
  lesson: DraftLesson;
  label: string;
  onlyLesson: boolean;
  types: string[];
  canAdd: boolean;
  edit: (fn: (d: DraftOutline) => DraftOutline) => void;
  tType: (type: string) => string;
}) {
  const t = useTranslations('centerAdmin.aiCourse.editor');
  const selectBase = FIELD;
  return (
    <li className="rounded-[var(--radius-control)] bg-raised p-3">
      <div className="flex items-center gap-2">
        <div className="min-w-0 flex-1">
          <Field label={t('lessonTitle', { n: label })} placeholder={t('lessonTitle', { n: label })} maxLength={TITLE_MAX} value={lesson.title} invalid={lesson.title.trim() === ''} onChange={(e) => edit((d) => setLesson(d, moduleKey, lesson.k, { title: e.target.value }))} />
        </div>
        <button
          type="button"
          disabled={onlyLesson}
          onClick={() => edit((d) => removeLesson(d, moduleKey, lesson.k))}
          aria-label={t('removeLesson', { n: label })}
          title={onlyLesson ? t('lastLesson') : undefined}
          className={`${TEXT_BUTTON} text-negative hover:bg-pill-negative-bg`}
        >
          {t('remove')}
        </button>
      </div>
      <div className="mt-2">
        <Field small label={t('objective', { n: label })} placeholder={t('objectivePlaceholder')} maxLength={OBJECTIVE_MAX} value={lesson.objective} onChange={(e) => edit((d) => setLesson(d, moduleKey, lesson.k, { objective: e.target.value }))} />
      </div>
      <ul className="mt-3 flex flex-col gap-2">
        {lesson.plan.map((entry, entryIndex) => {
          const id = `${lesson.k}-${entry.k}`;
          return (
            <li key={entry.k} className="grid grid-cols-[minmax(0,1fr)_auto] items-center gap-2 sm:grid-cols-[11rem_minmax(0,1fr)_auto]">
              <div className="sm:order-none">
                <label htmlFor={`${id}-type`} className="sr-only">
                  {t('planType', { n: label, i: entryIndex + 1 })}
                </label>
                <select id={`${id}-type`} className={selectBase} value={entry.type} onChange={(e) => edit((d) => setPlan(d, moduleKey, lesson.k, entry.k, { type: e.target.value }))}>
                  {(types.includes(entry.type) ? types : [entry.type, ...types]).map((type) => (
                    <option key={type} value={type}>
                      {tType(type)}
                    </option>
                  ))}
                </select>
              </div>
              <div className="order-last col-span-2 sm:order-none sm:col-span-1">
                <Field label={t('planTopic', { n: label, i: entryIndex + 1 })} placeholder={t('topicPlaceholder')} maxLength={TOPIC_MAX} value={entry.topic} invalid={entry.topic.trim() === ''} onChange={(e) => edit((d) => setPlan(d, moduleKey, lesson.k, entry.k, { topic: e.target.value }))} />
              </div>
              <button
                type="button"
                onClick={() => edit((d) => removePlan(d, moduleKey, lesson.k, entry.k))}
                aria-label={t('removePlan', { n: label, i: entryIndex + 1 })}
                className={`${TEXT_BUTTON} text-negative hover:bg-pill-negative-bg`}
              >
                {t('remove')}
              </button>
            </li>
          );
        })}
      </ul>
      <button
        type="button"
        disabled={!canAdd || lesson.plan.length >= MAX_PER_LEVEL}
        onClick={() => edit((d) => addPlan(d, moduleKey, lesson.k, types[0] ?? 'MCQ'))}
        aria-label={t('addPlanLabel', { n: label })}
        className={`${TEXT_BUTTON} mt-2 text-accent-ink hover:bg-accent-soft`}
      >
        {t('addPlan')}
      </button>
    </li>
  );
}
