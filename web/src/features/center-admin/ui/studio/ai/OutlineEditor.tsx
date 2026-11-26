'use client';

import { useTranslations } from 'next-intl';
import { usePathname, useRouter } from 'next/navigation';
import { useId, useState, type ComponentProps } from 'react';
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
 */
export function OutlineEditor({ jobId, outline, maxActivities }: { jobId: string; outline: Outline; maxActivities: number }) {
  const t = useTranslations('centerAdmin.aiCourse.editor');
  const tType = useTranslations('centerAdmin.activityType');
  const errorText = useErrorMessage();
  const router = useRouter();
  const pathname = usePathname();
  const start = useStartContent(jobId);
  // Khởi tạo một lần từ dàn bài của job (component được `key` theo mã job): sửa dở không bị job hỏi lại ghi đè.
  const [draft, setDraft] = useState<DraftOutline>(() => toDraft(outline));
  const [types] = useState(() => typesOf(outline));

  const totals = outlineTotals(draft);
  const problem = outlineProblem(draft, maxActivities);
  const full = totals.activities >= maxActivities;

  function edit(fn: (d: DraftOutline) => DraftOutline) {
    start.reset();
    setDraft(fn);
  }

  async function generate() {
    if (problem != null) return;
    const created = await start.mutateAsync(fromDraft(draft));
    router.replace(`${pathname}?job=${created.id}`, { scroll: false });
  }

  return (
    <div className="grid gap-6 lg:grid-cols-[minmax(0,1fr)_20rem] lg:items-start">
      <div className="flex min-w-0 flex-col gap-4">
        <div>
          <h2 className="text-base font-semibold">{t('title')}</h2>
          <p className="mt-1 text-sm text-muted">{t('hint')}</p>
        </div>
        <div>
          <label htmlFor="outline-title" className="mb-2 block text-sm font-medium">
            {t('courseTitle')}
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
          {t('actionTitle')}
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
        {start.isError ? <Notice tone="error">{errorText(start.error)}</Notice> : null}
        <Button variant="primary" pending={start.isPending} disabled={problem != null} onClick={() => void generate().catch(() => undefined)}>
          {start.isPending ? t('generating') : t('generate')}
        </Button>
        <p className="text-xs text-muted">{t('once')}</p>
      </aside>
    </div>
  );
}

function ModuleCard({
  module,
  index,
  onlyModule,
  types,
  canAdd,
  edit,
  tType,
}: {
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
          <Field label={t('moduleTitle', { n })} placeholder={t('moduleTitle', { n })} maxLength={TITLE_MAX} value={module.title} invalid={module.title.trim() === ''} onChange={(e) => edit((d) => setModuleTitle(d, module.k, e.target.value))} />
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
