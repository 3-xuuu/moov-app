'use client';

import { useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { usePathname, useRouter, useSearchParams } from 'next/navigation';
import { useRef, useState } from 'react';
import { isActivityType, type ActivityType } from '@/features/activities/editor/model';
import { api } from '@/shared/api/http';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useShellCrumb } from '@/shared/ui/shellCrumb';
import { StatusPill } from '@/shared/ui/StatusPill';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { courseStatus, examHref, findLesson, sectionNames, useCourseEdit, useCourseTree, type CourseTree } from '../courseTree';
import { CapstoneToggle } from '../CapstoneToggle';
import { PublishCourseButton } from '../CourseCountries';
import { LessonActions } from '../LessonActions';
import { aiTypesFor, useAiStatus } from '../ai/aiGenerate';
import { subjectOf } from '@/shared/courseSubjects';
import { HintsAllButton } from '../HintsAllButton';
import { PracticeSetSetting } from '../PracticeSetSetting';
import { listeningAudioHref } from '../ListeningAudioDialog';
import { PublishError } from '../PublishError';
import { PracticeGapsBanner } from '../practiceGaps';
import { ActivityListPanel } from './ActivityListPanel';
import { ActivityProperties, type SaveState } from './ActivityProperties';
import { BlockPalette } from './BlockPalette';
import { useIsCertExam } from '../useExamRole';
import { LessonCanvas } from './LessonCanvas';
import { TemplatePlanPanel } from './TemplatePlanPanel';

type Panel = 'list' | 'canvas' | 'props';
const PANELS: Panel[] = ['list', 'canvas', 'props'];

/**
 * Trình soạn bài học 3 cột (Figma V6-03): trái là bảng Khối và danh sách bài tập, giữa là canvas xem trước đúng như học sinh thấy,
 * phải là thuộc tính của bài đang chọn. Soạn tới đâu tự lưu nháp tới đó; xuất bản ngay ở thanh trên. Điện thoại: ba cột thành ba
 * tab. Đề thi soạn ở màn riêng (`ExamComposerScreen`), màn này chỉ cho bài học thường. Bài đang chọn nằm trên URL (`?activity=`).
 */
export function LessonEditorScreen({ courseId, lessonId }: { courseId: string; lessonId: string }) {
  const t = useTranslations('centerAdmin.lessonEditor');
  const tStudio = useTranslations('centerAdmin.studio');
  const tCommon = useTranslations('common');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const router = useRouter();
  const pathname = usePathname();
  const params = useSearchParams();
  const tree = useCourseTree(courseId);
  const ai = useAiStatus();
  const { key, run, startPublish, publishedVersion, publishing, busy, error } = useCourseEdit(courseId);
  // Mở thẳng một bài mới khi đi từ "Thêm câu" của màn soạn đề (`?add=MCQ&section=Listening`).
  const [adding, setAdding] = useState<ActivityType | null>(() => {
    const type = params.get('add');
    return isActivityType(type) ? type : null;
  });
  const [newSection] = useState(() => params.get('section') ?? '');
  // Tên điền sẵn cho bài mới khi bấm một gợi ý "Làm theo mẫu" (chủ đề của gợi ý).
  const [newTitle, setNewTitle] = useState('');
  // Bài vừa tạo xong: chọn nó ngay, không đợi URL đổi (nếu không màn nháy sang bài đầu tiên rồi mới tới bài mới).
  const [createdId, setCreatedId] = useState<string | null>(null);
  // Đang xoá cả bài học: form đang mở không được lưu nốt lúc đóng (sẽ ghi lên bài học không còn).
  const leaving = useRef(false);
  // Vào từ "Thêm câu" của màn soạn đề thì mở sẵn cột thuộc tính (điện thoại): đó là chỗ điền câu mới.
  const [panel, setPanel] = useState<Panel>(() => (isActivityType(params.get('add')) ? 'props' : 'canvas'));
  const [saveState, setSaveState] = useState<SaveState>({ kind: 'idle' });
  useShellCrumb(tree.data?.title);
  // Đề thi chứng chỉ nhận bài dự án (K5c phần B). Hook đứng trước các return sớm; chỉ hỏi api khi bài học là đề thi.
  const certExam = useIsCertExam(courseId, lessonId, findLesson(tree.data, lessonId)?.lesson.kind === 'EXAM');

  if (tree.isPending) return <p className="text-sm text-muted">{tCommon('loading')}</p>;
  if (tree.isError || !tree.data) {
    return (
      <div className="flex flex-col items-start gap-3">
        <Notice tone="error">{tree.isError ? errorText(tree.error) : t('loadFailed')}</Notice>
        <Button onClick={() => tree.refetch()}>{tCommon('retry')}</Button>
      </div>
    );
  }
  const course = tree.data;
  const found = findLesson(course, lessonId);
  const back = `/admin/courses/${courseId}`;
  if (!found) {
    return (
      <div className="flex flex-col items-start gap-3">
        <Notice tone="error">{t('lessonNotFound')}</Notice>
        <Link href={back} className="text-sm font-medium text-accent-ink underline-offset-2 hover:underline">
          {t('backToCourse')}
        </Link>
      </div>
    );
  }
  const { module, lesson } = found;
  // Đề thi cũng soạn ở đây (có ô Phần và loại Bài viết); màn soạn đề lo giờ làm bài, các phần và thứ tự.
  const exam = lesson.kind === 'EXAM';
  const activities = lesson.activities ?? [];
  const requested = params.get('activity');
  // Bài đang chọn: theo URL nếu còn tồn tại; chưa chọn thì bài đầu (trừ khi đang soạn một bài mới).
  const selectedId = adding
    ? null
    : createdId && activities.some((activity) => activity.id === createdId)
      ? createdId
      : requested && activities.some((activity) => activity.id === requested)
        ? requested
        : (activities[0]?.id ?? null);
  const selectedIndex = selectedId ? activities.findIndex((activity) => activity.id === selectedId) : -1;
  const lessonNumber = (module.lessons ?? []).findIndex((entry) => entry.id === lessonId) + 1;
  const status = courseStatus(course);

  /** Chuyển sang bài khác khi bài đang soạn còn thay đổi không lưu được (sai nội dung, lỗi lưu) thì phải hỏi: nó sẽ mất. */
  function canLeave(): boolean {
    return (saveState.kind !== 'invalid' && saveState.kind !== 'error') || window.confirm(t('discardChanges'));
  }

  function select(id: string) {
    if (id !== selectedId && !canLeave()) return;
    setSaveState({ kind: 'idle' });
    setCreatedId(null);
    setAdding(null);
    router.replace(`${pathname}?${new URLSearchParams({ activity: id }).toString()}`, { scroll: false });
    setPanel('props');
  }

  function startAdd(type: ActivityType, title = '') {
    if (!canLeave()) return;
    setSaveState({ kind: 'idle' });
    setNewTitle(title);
    setAdding(type);
    setPanel('props');
  }

  async function reorder(ids: string[]) {
    // Huỷ lần tải lại đang chạy (về sau sẽ đè thứ tự vừa kéo), hiện thứ tự mới ngay rồi gửi lên.
    await queryClient.cancelQueries({ queryKey: key });
    queryClient.setQueryData<CourseTree>(key, (current) => {
      if (!current) return current;
      return {
        ...current,
        modules: (current.modules ?? []).map((m) => ({
          ...m,
          lessons: (m.lessons ?? []).map((l) => {
            if (l.id !== lessonId) return l;
            const byId = new Map((l.activities ?? []).map((a) => [a.id, a]));
            return { ...l, activities: ids.flatMap((id) => byId.get(id) ?? []) };
          }),
        })),
      };
    });
    void run(() => api.put<CourseTree>(`/api/admin/courses/${courseId}/lessons/${lessonId}/activities/order`, { ids }));
  }

  function remove(id: string) {
    // Sau khi xoá chọn bài kế (hay bài trước nếu xoá bài cuối).
    const index = activities.findIndex((activity) => activity.id === id);
    const next = activities[index + 1]?.id ?? activities[index - 1]?.id;
    // Chuyển chọn sang bài kế TRƯỚC khi xoá: sau khi xoá cây mới về là bài đang chọn không còn, màn sẽ nháy sang bài đầu tiên.
    setSaveState({ kind: 'idle' });
    router.replace(next ? `${pathname}?${new URLSearchParams({ activity: next }).toString()}` : pathname, { scroll: false });
    void run(() => api.del<CourseTree>(`/api/admin/courses/${courseId}/activities/${id}`));
  }

  const savedText =
    saveState.kind === 'saving'
      ? t('saving')
      : saveState.kind === 'saved'
        ? t('saved', { time: format.dateTime(saveState.at, { hour: '2-digit', minute: '2-digit' }) })
        : saveState.kind === 'invalid'
          ? t('notSaved', { message: saveState.message })
          : saveState.kind === 'error'
            ? t('saveFailed', { message: saveState.message })
            : '';

  return (
    <div>
      <div className="flex flex-wrap items-center gap-x-3 gap-y-2">
        <nav aria-label={t('breadcrumb')} className="flex min-w-0 flex-1 flex-wrap items-center gap-x-2 gap-y-1 text-sm text-muted">
          <Link href={back} className="underline-offset-2 hover:underline">
            {course.title}
          </Link>
          <span aria-hidden="true">›</span>
          <span>{t('chapterLabel', { module: module.title ?? '' })}</span>
          <span aria-hidden="true">›</span>
          <b className="font-semibold text-ink">{t('lessonLabel', { n: lessonNumber, title: lesson.title ?? '' })}</b>
        </nav>
        {exam ? (
          <Link
            href={examHref(courseId, lessonId, selectedIndex >= 0 ? (activities[selectedIndex]?.section ?? '') : newSection)}
            className="text-sm font-medium text-accent-ink underline-offset-2 hover:underline"
          >
            {t('backToExam')}
          </Link>
        ) : null}
        {ai.data?.available && !exam ? <HintsAllButton courseId={courseId} lessonId={lessonId} activities={activities} busy={busy} run={run} /> : null}
        {ai.data?.available ? (
          <Link href={`${pathname}/ai`} className="inline-flex h-10 items-center rounded-[var(--radius-control)] border border-control bg-surface px-4 text-sm font-medium text-ink hover:bg-raised">
            {t('createWithAi')}
          </Link>
        ) : null}
        {ai.data?.available && aiTypesFor(lesson.kind, subjectOf(course.subject)).includes('LISTENING') ? (
          <Link href={`${pathname}/ai?type=LISTENING`} className="inline-flex min-h-11 items-center rounded-[var(--radius-control)] border border-control bg-surface px-4 text-sm font-medium text-ink hover:bg-raised">
            {t('listeningWithAi')}
          </Link>
        ) : null}
        {activities.some((activity) => activity.type === 'LISTENING') ? (
          <Link href={listeningAudioHref(courseId, lessonId)} className="inline-flex min-h-11 items-center rounded-[var(--radius-control)] border border-control bg-surface px-4 text-sm font-medium text-ink hover:bg-raised">
            {t('listeningAudioMany')}
          </Link>
        ) : null}
        <StatusPill tone={status === 'published' ? 'positive' : status === 'changed' ? 'warning' : 'neutral'}>{tStudio(`status.${status}`, { version: course.publishedVersion ?? 0 })}</StatusPill>
        <span
          role="status"
          aria-live="polite"
          className={`text-[13px] ${saveState.kind === 'invalid' ? 'text-pill-warning-ink' : saveState.kind === 'error' ? 'text-negative' : 'text-muted'}`}
        >
          {savedText}
        </span>
        <PublishCourseButton courseId={courseId} published={course.publishedAt != null} label={tStudio('publish')} pending={publishing} disabled={busy || status === 'published'} onPublish={startPublish} />
      </div>
      <div className="mt-1">
        <LessonActions
          courseId={courseId}
          lessonId={lessonId}
          title={lesson.title ?? ''}
          kind={lesson.kind ?? 'STANDARD'}
          timeLimitMinutes={lesson.timeLimitMinutes ?? undefined}
          activityCount={activities.length}
          busy={busy}
          run={run}
          onDeletingChange={(deleting) => {
            leaving.current = deleting;
          }}
          onDeleted={() => router.push(back)}
        />
        <PracticeSetSetting courseId={courseId} lessonId={lessonId} />
        {lesson.kind !== 'EXAM' ? <CapstoneToggle courseId={courseId} lessonId={lessonId} onChanged={() => void queryClient.invalidateQueries({ queryKey: key })} /> : null}
      </div>
      <div className="mt-3 flex flex-col gap-3 empty:hidden">
        {publishedVersion != null ? <Notice tone="success">{tStudio('published', { version: publishedVersion })}</Notice> : null}
        {error ? <PublishError error={error} courseId={courseId} tree={course} /> : null}
        <PracticeGapsBanner courseId={courseId} lessonId={lessonId} />
      </div>

      <div role="tablist" aria-label={t('panels')} className="mt-4 grid grid-cols-3 gap-1 rounded-[9px] bg-raised p-[3px] lg:hidden">
        {PANELS.map((value) => (
          <button
            key={value}
            type="button"
            role="tab"
            aria-selected={panel === value}
            onClick={() => setPanel(value)}
            className={`h-10 rounded-[7px] text-[13px] font-semibold focus-visible:outline-2 focus-visible:outline-accent ${panel === value ? 'bg-surface text-ink shadow-sm' : 'text-muted'}`}
          >
            {t(`tabs.${value}`)}
          </button>
        ))}
      </div>

      <div className="mt-4 grid items-start gap-5 lg:grid-cols-[240px_minmax(0,1fr)_380px] xl:grid-cols-[260px_minmax(0,1fr)_440px]">
        <div className={`flex min-w-0 flex-col gap-6 ${panel === 'list' ? '' : 'hidden'} lg:flex`}>
          <BlockPalette exam={exam} certExam={certExam} subject={tree.data?.subject} activeType={adding} disabled={busy} onAdd={(type) => startAdd(type)} />
          <TemplatePlanPanel plan={lesson.plan ?? []} activities={activities} disabled={busy} onPick={(entry) => isActivityType(entry.type) && startAdd(entry.type, entry.topic)} />
          <ActivityListPanel courseId={courseId} lessonId={lessonId} activities={activities} selectedId={selectedId} disabled={busy} onSelect={select} onReorder={(ids) => void reorder(ids)} />
        </div>
        <div className={`min-w-0 ${panel === 'canvas' ? '' : 'hidden'} lg:block`}>
          <LessonCanvas courseId={courseId} activityId={selectedId} index={selectedIndex + 1} total={activities.length} />
        </div>
        <div className={`min-w-0 rounded-[var(--radius-card)] border border-border bg-surface p-4 ${panel === 'props' ? '' : 'hidden'} lg:block`}>
          {adding || selectedId ? (
            <ActivityProperties
              // Gợi ý khác thì dựng lại form để tên điền sẵn đổi theo.
              key={adding ? `new:${adding}:${newTitle}` : 'edit'}
              courseId={courseId}
              lessonId={lessonId}
              exam={exam}
              sections={sectionNames(activities)}
              initialSection={newSection}
              initialTitle={newTitle}
              mode={adding ? { kind: 'new', type: adding } : { kind: 'edit', id: selectedId ?? '' }}
              busy={busy}
              onSaveState={setSaveState}
              skipFlush={() => leaving.current}
              onCreated={(id) => {
                setCreatedId(id);
                setAdding(null);
                router.replace(`${pathname}?${new URLSearchParams({ activity: id }).toString()}`, { scroll: false });
              }}
              onDelete={() => remove(selectedId ?? '')}
              onDiscard={() => {
                setSaveState({ kind: 'idle' });
                setAdding(null);
              }}
            />
          ) : (
            <p className="text-sm text-muted">{t('selectHint')}</p>
          )}
        </div>
      </div>
    </div>
  );
}
