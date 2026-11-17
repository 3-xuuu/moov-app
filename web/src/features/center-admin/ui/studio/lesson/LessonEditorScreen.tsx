'use client';

import { useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { usePathname, useRouter, useSearchParams } from 'next/navigation';
import { useState } from 'react';
import type { ActivityType } from '@/features/activities/editor/model';
import { api } from '@/shared/api/http';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useShellCrumb } from '@/shared/ui/shellCrumb';
import { StatusPill } from '@/shared/ui/StatusPill';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { courseStatus, examHref, findLesson, useCourseEdit, useCourseTree, type CourseTree } from '../courseTree';
import { ActivityListPanel } from './ActivityListPanel';
import { ActivityProperties, type SaveState } from './ActivityProperties';
import { BlockPalette } from './BlockPalette';
import { LessonCanvas } from './LessonCanvas';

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
  const { key, run, startPublish, publishedVersion, publishing, busy, error } = useCourseEdit(courseId);
  const [adding, setAdding] = useState<ActivityType | null>(null);
  const [panel, setPanel] = useState<Panel>('canvas');
  const [saveState, setSaveState] = useState<SaveState>({ kind: 'idle' });
  useShellCrumb(tree.data?.title);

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
  // Đề thi có màn soạn riêng (giờ làm bài, các phần): đưa sang đó thay vì mở trình soạn bài thường.
  if (lesson.kind === 'EXAM') {
    return (
      <div className="flex flex-col items-start gap-3">
        <Notice tone="info">{t('examElsewhere')}</Notice>
        <Link href={examHref(courseId, lessonId, '')} className="text-sm font-medium text-accent-ink underline-offset-2 hover:underline">
          {tStudio('openExam')}
        </Link>
      </div>
    );
  }

  const activities = lesson.activities ?? [];
  const requested = params.get('activity');
  // Bài đang chọn: theo URL nếu còn tồn tại; chưa chọn thì bài đầu (trừ khi đang soạn một bài mới).
  const selectedId = adding ? null : requested && activities.some((activity) => activity.id === requested) ? requested : (activities[0]?.id ?? null);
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
    setAdding(null);
    router.replace(`${pathname}?${new URLSearchParams({ activity: id }).toString()}`, { scroll: false });
    setPanel('props');
  }

  function startAdd(type: ActivityType) {
    if (!canLeave()) return;
    setSaveState({ kind: 'idle' });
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
        <StatusPill tone={status === 'published' ? 'positive' : status === 'changed' ? 'warning' : 'neutral'}>{tStudio(`status.${status}`, { version: course.publishedVersion ?? 0 })}</StatusPill>
        <span
          role="status"
          aria-live="polite"
          className={`text-[13px] ${saveState.kind === 'invalid' ? 'text-pill-warning-ink' : saveState.kind === 'error' ? 'text-negative' : 'text-muted'}`}
        >
          {savedText}
        </span>
        <Button variant="primary" pending={publishing} disabled={busy || status === 'published'} onClick={startPublish}>
          {tStudio('publish')}
        </Button>
      </div>
      <div className="mt-3 flex flex-col gap-3 empty:hidden">
        {publishedVersion != null ? <Notice tone="success">{tStudio('published', { version: publishedVersion })}</Notice> : null}
        {error ? <Notice tone="error">{errorText(error)}</Notice> : null}
      </div>

      <div role="tablist" aria-label={t('panels')} className="mt-4 grid grid-cols-3 gap-1 rounded-[9px] bg-raised p-[3px] lg:hidden">
        {PANELS.map((value) => (
          <button
            key={value}
            type="button"
            role="tab"
            aria-selected={panel === value}
            onClick={() => setPanel(value)}
            className={`h-10 rounded-[7px] text-[13px] font-semibold focus-visible:outline-2 focus-visible:outline-accent ${panel === value ? 'bg-surface text-ink shadow-[0_1px_2px_rgba(15,23,42,0.12)]' : 'text-muted'}`}
          >
            {t(`tabs.${value}`)}
          </button>
        ))}
      </div>

      <div className="mt-4 grid items-start gap-5 lg:grid-cols-[240px_minmax(0,1fr)_380px] xl:grid-cols-[260px_minmax(0,1fr)_440px]">
        <div className={`flex min-w-0 flex-col gap-6 ${panel === 'list' ? '' : 'hidden'} lg:flex`}>
          <BlockPalette activeType={adding} disabled={busy} onAdd={startAdd} />
          <ActivityListPanel activities={activities} selectedId={selectedId} disabled={busy} onSelect={select} onReorder={(ids) => void reorder(ids)} />
        </div>
        <div className={`min-w-0 ${panel === 'canvas' ? '' : 'hidden'} lg:block`}>
          <LessonCanvas courseId={courseId} activityId={selectedId} index={selectedIndex + 1} total={activities.length} />
        </div>
        <div className={`min-w-0 rounded-[var(--radius-card)] border border-border bg-surface p-4 ${panel === 'props' ? '' : 'hidden'} lg:block`}>
          {adding || selectedId ? (
            <ActivityProperties
              courseId={courseId}
              lessonId={lessonId}
              mode={adding ? { kind: 'new', type: adding } : { kind: 'edit', id: selectedId ?? '' }}
              busy={busy}
              onSaveState={setSaveState}
              onCreated={(id) => {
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
