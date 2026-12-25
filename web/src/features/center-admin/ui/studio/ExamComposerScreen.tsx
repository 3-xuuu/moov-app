'use client';

import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useState, type FormEvent, type ReactNode } from 'react';
import { isActivityType, isGraded, typesFor } from '@/features/activities/editor/model';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { useShellCrumb } from '@/shared/ui/shellCrumb';
import { ArrowDownIcon, ArrowUpIcon, PlusIcon } from '@/shared/ui/icons';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { ActivityRow } from './ActivityRow';
import { PublishCourseButton } from './CourseCountries';
import { ExamConfigPanel, examConfigKey } from './ExamConfigPanel';
import { ExamRulesPanel } from './ExamRulesPanel';
import { LessonActions } from './LessonActions';
import { PracticeSetSetting } from './PracticeSetSetting';
import { PublishError } from './PublishError';
import { PracticeGapsBanner } from './practiceGaps';
import { InlineForm } from './InlineForm';
import { useIsCertExam } from './useExamRole';
import { SortableItem, SortableList } from './SortableList';
import {
  SECTION_MAX,
  courseStatus,
  examSections,
  fetchCourseTree,
  findLesson,
  questionCount,
  useCourseEdit,
  useCourseTree,
  type ActivityNode,
  type CourseTree,
  type ExamSection,
} from './courseTree';

const MINUTES_MIN = 1;
const MINUTES_MAX = 300;

/** Khoá của một phần trong state màn hình: tên phần, phần không tên là chuỗi rỗng (như `ExamService` gom). */
const keyOf = (name: string | null) => name ?? '';
const pointsOf = (activities: ActivityNode[]) => activities.filter((a) => isActivityType(a.type) && isGraded(a.type)).reduce((sum, a) => sum + (a.points ?? 0), 0);

type Props = {
  courseId: string;
  lessonId: string;
  /** Phần mở sẵn (`?section=`): `null` là không chỉ định (mở phần đầu), chuỗi rỗng là phần không tên. */
  initialSection: string | null;
};

/**
 * Soạn đề thi (Figma V6-06; plan mục 4.8): giờ làm bài, các phần (kỹ năng) và câu của từng phần. Phần không phải dữ liệu riêng ở
 * api: nó là ô `section` của từng bài tập, phòng thi gom theo tên. Nên "thêm phần" chỉ là đặt tên cho câu sắp thêm; phần chưa có
 * câu nào chỉ sống trên màn hình này. Thứ tự hiện ở đây là thứ tự học sinh thấy: đổi chỗ câu hay phần gửi lại thứ tự cả bài học,
 * xếp theo phần (gom luôn câu cùng phần đang nằm rải rác). Phần không tên gọi "Phần N" như phòng thi.
 *
 * Khác Figma: không chia "Part" trong phần, thang điểm cố định. Giờ riêng từng phần, ngân hàng câu và bốc đề, luật thi (điều kiện đạt theo % hay số câu đúng, số lần thi,
 * giờ chờ, đảo câu, lúc xem đáp án) ở hai bảng bên dưới; không đặt luật thì thi lại thoải mái, đáp án hiện sau khi nộp.
 */
export function ExamComposerScreen({ courseId, lessonId, initialSection }: Props) {
  const t = useTranslations('centerAdmin.exam');
  const tStudio = useTranslations('centerAdmin.studio');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  // Cùng khoá truy vấn với ExamRulesPanel nên chỉ một lượt tải; hai thẻ "Số lần làm" và "Hiện đáp án" đọc luật đang lưu thay vì ghi chữ cố định.
  const examConfig = useQuery({ queryKey: examConfigKey(courseId, lessonId), queryFn: () => api.get<components['schemas']['Config']>(`/api/admin/courses/${courseId}/lessons/${lessonId}/exam-config`) });
  const rules = examConfig.data?.rules;
  const answersMode = (['AFTER_SUBMIT', 'AFTER_PASS', 'AFTER_LAST_ATTEMPT', 'NEVER'] as const).find((mode) => mode === rules?.showAnswers) ?? 'AFTER_SUBMIT';
  const router = useRouter();
  const course = useCourseTree(courseId);
  // Thanh trên: "Khoá học & Studio / <tên đề>".
  useShellCrumb(findLesson(course.data, lessonId)?.lesson.title);
  const { key, run, startPublish, publishedVersion, editing, publishing, busy, error } = useCourseEdit(courseId);
  const [selected, setSelected] = useState<string | null>(initialSection);
  // Phần mới chưa có câu chỉ sống ở đây. Quay về từ màn soạn câu mà không lưu thì `?section=` giữ lại phần đó.
  const [drafts, setDrafts] = useState<string[]>(initialSection ? [initialSection] : []);

  const back = (
    <Link href={`/admin/courses/${courseId}`} className="text-sm text-muted underline-offset-2 hover:underline">
      {t('back')}
    </Link>
  );
  // Chỉ chặn màn hình ở lần tải đầu: lần tải lại nền bị lỗi vẫn giữ dữ liệu cũ.
  if (!course.data) {
    if (!course.isError) return <p className="text-sm text-muted">{tCommon('loading')}</p>;
    return (
      <div className="flex flex-col items-start gap-3">
        {back}
        <Notice tone="error">{errorText(course.error)}</Notice>
        <Button onClick={() => course.refetch()}>{tCommon('retry')}</Button>
      </div>
    );
  }
  const tree = course.data;
  const found = findLesson(tree, lessonId);
  if (!found || found.lesson.kind !== 'EXAM') {
    return (
      <div className="flex flex-col items-start gap-3">
        {back}
        <Notice tone="error">{found ? t('notExam') : t('notFound')}</Notice>
      </div>
    );
  }

  const { lesson, module: parent } = found;
  const activities = lesson.activities ?? [];
  const saved = examSections(activities);
  const pending = drafts.filter((name) => !saved.some((s) => keyOf(s.name) === name)).map((name): ExamSection => ({ name, activities: [] }));
  // Đề trống: vẫn có một phần không tên để thêm câu ngay, không bắt đặt tên phần trước.
  const sections: ExamSection[] = saved.length + pending.length > 0 ? [...saved, ...pending] : [{ name: null, activities: [] }];
  const current = sections.find((s) => keyOf(s.name) === selected) ?? sections[0];
  const status = courseStatus(tree);
  const graded = activities.filter((a) => isActivityType(a.type) && isGraded(a.type));
  const sectionLabel = (section: ExamSection) => section.name ?? t('unnamed', { n: sections.indexOf(section) + 1 });

  /** Gửi thứ tự mới của cả bài học: các phần đã lưu nối nhau theo thứ tự đang hiện. Hiện ngay rồi mới gửi; không đổi gì thì thôi. */
  async function saveOrder(next: ExamSection[]) {
    const ids = next.flatMap((s) => s.activities.map((a) => a.id ?? ''));
    if (ids.join() === activities.map((a) => a.id ?? '').join()) return;
    await queryClient.cancelQueries({ queryKey: key });
    queryClient.setQueryData<CourseTree>(key, (old) => {
      if (!old) return old;
      const byId = new Map(activities.map((a) => [a.id, a]));
      return {
        ...old,
        modules: (old.modules ?? []).map((m) => ({
          ...m,
          lessons: (m.lessons ?? []).map((l) => (l.id === lessonId ? { ...l, activities: ids.flatMap((id) => byId.get(id) ?? []) } : l)),
        })),
      };
    });
    await run(() => api.put<CourseTree>(`/api/admin/courses/${courseId}/lessons/${lessonId}/activities/order`, { ids }));
  }

  /** Đổi chỗ trong các phần ĐÃ LƯU (phần chưa có câu không có chỗ trong thứ tự của bài học). */
  function moveSection(from: number, to: number) {
    const next = [...saved];
    const [item] = next.splice(from, 1);
    if (!item) return;
    next.splice(to, 0, item);
    void saveOrder(next);
  }

  function reorderInSection(section: ExamSection, ids: string[]) {
    const byId = new Map(section.activities.map((a) => [a.id ?? '', a]));
    const reordered = ids.flatMap((id) => byId.get(id) ?? []);
    void saveOrder(saved.map((s) => (s === section ? { ...s, activities: reordered } : s)));
  }

  function addSection(name: string) {
    // Trùng tên phần đã có thì chỉ mở phần đó (phòng thi gom theo tên).
    if (!sections.some((s) => keyOf(s.name) === name)) setDrafts((list) => [...list, name]);
    setSelected(name);
  }

  /**
   * Giờ làm bài: api đòi cả tên bài học (PATCH chung với đổi tên). Đọc lại cây ngay trước khi gửi để không ghi đè tên mà người khác
   * vừa đổi bằng tên cũ trong cache.
   */
  function saveMinutes(minutes: number): Promise<boolean> {
    return run(async () => {
      const fresh = await queryClient.fetchQuery({ queryKey: key, queryFn: () => fetchCourseTree(courseId), staleTime: 0 });
      const title = findLesson(fresh, lessonId)?.lesson.title ?? lesson.title;
      return api.patch<CourseTree>(`/api/admin/courses/${courseId}/lessons/${lessonId}`, { title, kind: 'EXAM', timeLimitMinutes: minutes });
    });
  }

  return (
    <div>
      {back}
      <div className="mt-2 flex flex-wrap items-start gap-x-6 gap-y-3">
        <div className="min-w-0 flex-1">
          <div className="flex flex-wrap items-center gap-2.5">
            <h1 className="text-2xl leading-8 font-semibold tracking-[-0.01em]">{lesson.title}</h1>
            <StatusPill tone="accent">{tStudio('kind.EXAM')}</StatusPill>
            <StatusPill tone={status === 'published' ? 'positive' : status === 'changed' ? 'warning' : 'neutral'}>
              {tStudio(`status.${status}`, { version: tree.publishedVersion ?? 0 })}
            </StatusPill>
          </div>
          <p className="mt-1 text-sm text-muted">{t('subtitle', { course: tree.title ?? '', module: parent.title ?? '' })}</p>
          <LessonActions
            courseId={courseId}
            lessonId={lessonId}
            title={lesson.title ?? ''}
            kind="EXAM"
            timeLimitMinutes={lesson.timeLimitMinutes ?? undefined}
            activityCount={(lesson.activities ?? []).length}
            busy={busy}
            run={run}
            onDeleted={() => router.push(`/admin/courses/${courseId}`)}
          />
        </div>
        <PublishCourseButton courseId={courseId} published={tree.publishedAt != null} label={t('publish')} pending={publishing} disabled={busy || status === 'published'} onPublish={startPublish} />
      </div>
      <PracticeSetSetting courseId={courseId} lessonId={lessonId} />

      <div className="mt-4 flex flex-col gap-4">
        {publishedVersion != null ? <Notice tone="success">{tStudio('published', { version: publishedVersion })}</Notice> : null}
        {error ? <PublishError error={error} courseId={courseId} tree={tree} /> : null}
        <PracticeGapsBanner courseId={courseId} lessonId={lessonId} />

        <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
          <TimeCard key={lesson.timeLimitMinutes ?? 0} minutes={lesson.timeLimitMinutes ?? null} pending={editing} disabled={busy} onSave={saveMinutes} />
          <StatCard label={t('stat.points')} value={t('pointsValue', { n: pointsOf(activities) })} detail={t('stat.pointsDetail', { n: graded.length })} />
          <StatCard
            label={t('stat.attempts')}
            value={rules?.maxAttempts != null ? t('stat.attemptsN', { n: rules.maxAttempts }) : t('stat.attemptsValue')}
            detail={rules ? t(`stat.attemptsCounted.${rules.scoreCounts === 'LAST' ? 'LAST' : 'BEST'}`) : t('stat.attemptsDetail')}
          />
          <StatCard
            label={t('stat.answers')}
            value={t(`stat.answersOpt.${answersMode}`)}
            detail={t(`stat.answersDetailOpt.${answersMode}`)}
          />
        </div>

        <ExamRulesPanel courseId={courseId} lessonId={lessonId} activities={activities} onSaved={() => void queryClient.invalidateQueries({ queryKey: key })} />

        <ExamConfigPanel
          courseId={courseId}
          lessonId={lessonId}
          sectionNames={saved.map((s) => s.name).filter((name): name is string => name !== null)}
          hasGeneralActivities={saved.some((s) => s.name === null)}
          onSaved={() => void queryClient.invalidateQueries({ queryKey: key })}
        />

        <div className="grid items-start gap-6 lg:grid-cols-[300px_minmax(0,1fr)]">
          <div className="flex flex-col gap-3">
            <nav aria-label={t('sections')}>
              <ol className="flex flex-col gap-2">
                {sections.map((section, index) => {
                  const active = section === current;
                  return (
                    <li key={keyOf(section.name)}>
                      <button
                        type="button"
                        aria-current={active ? 'true' : undefined}
                        onClick={() => setSelected(keyOf(section.name))}
                        className={`flex min-h-16 w-full items-center gap-3 rounded-[var(--radius-card)] border bg-surface px-4 py-3 text-left transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${
                          active ? 'border-primary ring-1 ring-primary' : 'border-border hover:bg-raised/50'
                        }`}
                      >
                        <span className={`num flex size-9 shrink-0 items-center justify-center rounded-full text-sm font-semibold ${active ? 'bg-primary text-white' : 'bg-raised text-ink'}`}>{index + 1}</span>
                        <span className="min-w-0 flex-1">
                          <span className="block truncate font-semibold">{sectionLabel(section)}</span>
                          <span className="block text-[13px] text-muted">
                            {section.activities.length === 0
                              ? t('sectionEmptyShort')
                              : t('sectionMeta', { questions: questionCount(section.activities), points: pointsOf(section.activities) })}
                          </span>
                        </span>
                      </button>
                    </li>
                  );
                })}
              </ol>
            </nav>
            <AddSection onAdd={addSection} />
            <p className="rounded-[var(--radius-card)] bg-pill-warning-bg px-4 py-3 text-[13px] text-pill-warning-ink">{t('writingNote')}</p>
          </div>

          {current ? (
            <SectionPanel
              key={keyOf(current.name)}
              courseId={courseId}
              lessonId={lessonId}
              section={current}
              label={sectionLabel(current)}
              savedIndex={saved.indexOf(current)}
              savedCount={saved.length}
              pending={busy}
              onMove={moveSection}
              onReorder={(ids) => reorderInSection(current, ids)}
              onDelete={(activityId) => void run(() => api.del<CourseTree>(`/api/admin/courses/${courseId}/activities/${activityId}`))}
            />
          ) : null}
        </div>
      </div>
    </div>
  );
}

function StatCard({ label, value, detail, action }: { label: string; value: string; detail?: string; action?: ReactNode }) {
  return (
    <div className="rounded-[var(--radius-card)] border border-border bg-surface px-4 py-3.5">
      <div className="flex items-start justify-between gap-2">
        <p className="text-[13px] text-muted">{label}</p>
        {action}
      </div>
      <p className="num mt-1 text-lg font-semibold">{value}</p>
      {detail ? <p className="mt-0.5 text-xs text-muted">{detail}</p> : null}
    </div>
  );
}

/** Giờ làm bài của cả đề (api: 1–300 phút). Sửa tại chỗ; chờ lưu xong mới đóng, lỗi thì giữ form để sửa lại. */
function TimeCard({ minutes, pending, disabled, onSave }: { minutes: number | null; pending: boolean; disabled: boolean; onSave: (minutes: number) => Promise<boolean> }) {
  const t = useTranslations('centerAdmin.exam');
  const [editing, setEditing] = useState(false);
  const [value, setValue] = useState(minutes == null ? '' : String(minutes));
  const [invalid, setInvalid] = useState(false);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const n = Number(value.trim());
    if (!/^\d+$/.test(value.trim()) || n < MINUTES_MIN || n > MINUTES_MAX) return setInvalid(true);
    setInvalid(false);
    if (await onSave(n)) setEditing(false);
  }

  function cancel() {
    // Bỏ số đang gõ dở: lần mở sau bắt đầu từ giờ đang lưu.
    setValue(minutes == null ? '' : String(minutes));
    setInvalid(false);
    setEditing(false);
  }

  if (!editing) {
    return (
      <StatCard
        label={t('stat.time')}
        value={minutes == null ? '—' : t('minutes', { n: minutes })}
        detail={t('stat.timeDetail')}
        action={
          <button
            type="button"
            disabled={disabled}
            onClick={() => setEditing(true)}
            className="-my-1 rounded-[var(--radius-control)] px-2 py-1 text-[13px] font-medium text-accent-ink underline-offset-2 hover:underline disabled:opacity-40"
          >
            {t('changeTime')}
          </button>
        }
      />
    );
  }
  return (
    <form onSubmit={submit} className="col-span-2 rounded-[var(--radius-card)] border border-primary bg-surface px-4 py-3.5 lg:col-span-1">
      <label htmlFor="exam-minutes" className="text-[13px] text-muted">
        {t('stat.time')}
      </label>
      <div className="mt-1 flex items-center gap-2">
        <input
          id="exam-minutes"
          inputMode="numeric"
          autoFocus
          value={value}
          maxLength={3}
          aria-invalid={invalid || undefined}
          aria-describedby="exam-minutes-hint"
          onChange={(event) => setValue(event.target.value)}
          className="num h-10 w-20 rounded-[var(--radius-control)] border border-control bg-surface px-3 text-base outline-none focus:border-accent focus:ring-2 focus:ring-accent-track aria-invalid:border-negative"
        />
        <span className="text-sm text-muted">{t('minutesUnit')}</span>
      </div>
      <p id="exam-minutes-hint" className={`mt-1 text-xs ${invalid ? 'text-negative' : 'text-muted'}`}>
        {t('minutesHint', { min: MINUTES_MIN, max: MINUTES_MAX })}
      </p>
      <div className="mt-2 flex gap-2">
        <Button type="submit" variant="primary" pending={pending} disabled={disabled && !pending}>
          {t('saveTime')}
        </Button>
        <Button onClick={cancel}>{t('cancel')}</Button>
      </div>
    </form>
  );
}

function AddSection({ onAdd }: { onAdd: (name: string) => void }) {
  const t = useTranslations('centerAdmin.exam');
  const [open, setOpen] = useState(false);
  if (!open) {
    return (
      <button
        type="button"
        onClick={() => setOpen(true)}
        className="flex min-h-11 items-center justify-center gap-2 rounded-[var(--radius-card)] border border-dashed border-control px-4 text-sm font-medium text-accent-ink hover:bg-raised/50 focus-visible:outline-2 focus-visible:outline-accent"
      >
        <PlusIcon />
        {t('addSection')}
      </button>
    );
  }
  return (
    <div className="rounded-[var(--radius-card)] border border-border bg-surface p-3">
      <InlineForm
        label={t('sectionName')}
        maxLength={SECTION_MAX}
        submitLabel={t('addSectionSubmit')}
        pending={false}
        autoFocus
        onSubmit={(name) => {
          onAdd(name);
          setOpen(false);
        }}
        onCancel={() => setOpen(false)}
      />
      <p className="mt-2 text-xs text-muted">{t('sectionNameHint')}</p>
    </div>
  );
}

type PanelProps = {
  courseId: string;
  lessonId: string;
  section: ExamSection;
  label: string;
  /** Vị trí trong các phần đã lưu; -1 là phần chưa có câu (không đổi chỗ được). */
  savedIndex: number;
  savedCount: number;
  pending: boolean;
  onMove: (from: number, to: number) => void;
  onReorder: (ids: string[]) => void;
  onDelete: (activityId: string) => void;
};

/** Một phần: câu kéo thả đổi thứ tự, mở câu để sửa, xoá hai bước, thêm câu theo loại (phần đang mở điền sẵn vào câu mới). */
function SectionPanel({ courseId, lessonId, section, label, savedIndex, savedCount, pending, onMove, onReorder, onDelete }: PanelProps) {
  const certExam = useIsCertExam(courseId, lessonId, true);
  const t = useTranslations('centerAdmin.exam');
  const tStudio = useTranslations('centerAdmin.studio');
  const tType = useTranslations('centerAdmin.activityType');
  const router = useRouter();
  const [newType, setNewType] = useState<string>('MCQ');
  const empty = section.activities.length === 0;
  const control = 'flex size-11 items-center justify-center rounded-[var(--radius-control)] text-muted hover:bg-raised focus-visible:outline-2 focus-visible:outline-accent disabled:opacity-30';

  function add() {
    // Luôn gửi `section` (rỗng là phần không tên): màn soạn câu quay về đúng phần này.
    const query = new URLSearchParams({ add: newType, section: section.name ?? '' });
    router.push(`/admin/courses/${courseId}/lessons/${lessonId}?${query.toString()}`);
  }

  return (
    <section aria-labelledby="exam-section-title" className="rounded-[var(--radius-card)] border border-border bg-surface p-4 sm:p-5">
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
        <h2 id="exam-section-title" className="min-w-0 flex-1 truncate text-base font-semibold">
          {t('sectionTitle', { name: label, n: questionCount(section.activities) })}
        </h2>
        <span className="num text-sm text-muted">{t('pointsValue', { n: pointsOf(section.activities) })}</span>
        <span className="flex">
          <button type="button" className={control} aria-label={t('moveSectionUp', { name: label })} disabled={pending || savedIndex <= 0} onClick={() => onMove(savedIndex, savedIndex - 1)}>
            <ArrowUpIcon />
          </button>
          <button
            type="button"
            className={control}
            aria-label={t('moveSectionDown', { name: label })}
            disabled={pending || savedIndex < 0 || savedIndex >= savedCount - 1}
            onClick={() => onMove(savedIndex, savedIndex + 1)}
          >
            <ArrowDownIcon />
          </button>
        </span>
      </div>

      {empty ? (
        <p className="mt-4 rounded-[var(--radius-control)] border border-dashed border-control px-4 py-6 text-center text-sm text-muted">{t('sectionEmpty')}</p>
      ) : (
        <SortableList ids={section.activities.map((a) => a.id ?? '')} onReorder={onReorder} disabled={pending}>
          <ul className="mt-3 flex flex-col gap-2">
            {section.activities.map((activity) => (
              <SortableItem key={activity.id} id={activity.id ?? ''} title={activity.title ?? ''}>
                {(handle) => <ActivityRow courseId={courseId} lessonId={lessonId} activity={activity} handle={handle} pending={pending} onDelete={onDelete} exam className="bg-raised/50" />}
              </SortableItem>
            ))}
          </ul>
        </SortableList>
      )}

      <div className="mt-4 flex flex-wrap items-center gap-2 border-t border-rule pt-4">
        <select
          aria-label={tStudio('activityType')}
          value={newType}
          onChange={(event) => setNewType(event.target.value)}
          className="h-10 rounded-[var(--radius-control)] border border-control bg-surface px-2 text-base"
        >
          {typesFor(true, certExam).map((type) => (
            <option key={type} value={type}>
              {tType(type)}
            </option>
          ))}
        </select>
        <Button onClick={add}>{t('addQuestion')}</Button>
      </div>
      <p className="mt-2 text-xs text-muted">{t('renameHint')}</p>
    </section>
  );
}
