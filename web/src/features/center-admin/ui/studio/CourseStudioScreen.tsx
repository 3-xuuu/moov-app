'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState, type FormEvent } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { TextField } from '@/shared/ui/TextField';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { WORLDS } from '@/shared/worlds';
import { useAdminSession } from '../AdminContext';
import { InlineForm } from './InlineForm';
import { ModuleCard } from './ModuleCard';
import { SortableItem, SortableList } from './SortableList';

type CourseTree = components['schemas']['CourseTree'];
type PublishResult = components['schemas']['PublishResult'];

const TITLE_MAX = 200;
const DESCRIPTION_MAX = 2000;

/**
 * Studio (plan mục 4.8, tuần 3): soạn cây Module > Bài học, kéo thả đổi thứ tự, xuất bản. Mọi thao tác ghi trả về cả
 * cây mới và thay thế cache một lần, nên màn hình luôn khớp với server dù có người khác cùng sửa.
 */
export function CourseStudioScreen({ courseId }: { courseId: string }) {
  const session = useAdminSession();
  const t = useTranslations('centerAdmin.studio');
  const tCommon = useTranslations('common');
  const tWorld = useTranslations('student.worlds');
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const key = ['admin', 'course', courseId] as const;
  const [notice, setNotice] = useState<string | null>(null);
  const [addingModule, setAddingModule] = useState(false);

  const course = useQuery({ queryKey: key, queryFn: () => api.get<CourseTree>(`/api/admin/courses/${courseId}`) });

  // Một mutation chung cho mọi lần sửa: mỗi lần gọi truyền vào lời gọi api trả về cây mới.
  const edit = useMutation({
    mutationFn: (call: () => Promise<CourseTree>) => call(),
    onSuccess: (tree) => queryClient.setQueryData(key, tree),
    // Thứ tự vừa kéo là lạc quan (đã hiện trên màn hình): lỗi bất kỳ thì tải lại để màn hình khớp server.
    onError: () => void queryClient.invalidateQueries({ queryKey: key }),
  });

  const publish = useMutation({
    mutationFn: () => api.post<PublishResult>(`/api/admin/courses/${courseId}/publish`),
    onSuccess: (result) => {
      setNotice(t('published', { version: result.version ?? 0 }));
      void queryClient.invalidateQueries({ queryKey: key });
    },
  });

  function run(call: () => Promise<CourseTree>) {
    setNotice(null);
    publish.reset();
    edit.mutate(call);
  }

  async function reorder(kind: 'modules' | 'lessons' | 'activities', ids: string[], parentId?: string) {
    // Huỷ lần tải lại đang chạy: nó về sau thứ tự vừa kéo sẽ đè bản cũ lên màn hình.
    await queryClient.cancelQueries({ queryKey: key });
    // Hiện thứ tự mới ngay, rồi gửi lên server.
    queryClient.setQueryData<CourseTree>(key, (tree) => {
      if (!tree) return tree;
      const byId = (list: { id?: string }[] | undefined) => new Map((list ?? []).map((item) => [item.id, item]));
      if (kind === 'modules') {
        const modules = byId(tree.modules);
        return { ...tree, modules: ids.flatMap((id) => modules.get(id) ?? []) };
      }
      if (kind === 'activities') {
        return {
          ...tree,
          modules: (tree.modules ?? []).map((module) => ({
            ...module,
            lessons: (module.lessons ?? []).map((lesson) => {
              if (lesson.id !== parentId) return lesson;
              const activities = byId(lesson.activities);
              return { ...lesson, activities: ids.flatMap((id) => activities.get(id) ?? []) };
            }),
          })),
        };
      }
      return {
        ...tree,
        modules: (tree.modules ?? []).map((module) => {
          if (module.id !== parentId) return module;
          const lessons = byId(module.lessons);
          return { ...module, lessons: ids.flatMap((id) => lessons.get(id) ?? []) };
        }),
      };
    });
    const path =
      kind === 'modules'
        ? `/api/admin/courses/${courseId}/modules/order`
        : kind === 'lessons'
          ? `/api/admin/courses/${courseId}/modules/${parentId}/lessons/order`
          : `/api/admin/courses/${courseId}/lessons/${parentId}/activities/order`;
    run(() => api.put<CourseTree>(path, { ids }));
  }

  if (course.isPending) return <p className="text-sm text-muted">{tCommon('loading')}</p>;
  if (course.isError || !course.data) {
    return (
      <div className="flex flex-col items-start gap-3">
        <Notice tone="error">{course.isError ? errorText(course.error) : t('loadFailed')}</Notice>
        <Button onClick={() => course.refetch()}>{tCommon('retry')}</Button>
      </div>
    );
  }

  const tree = course.data;
  const modules = tree.modules ?? [];
  const busy = edit.isPending || publish.isPending;
  const status = tree.publishedVersion == null ? 'draft' : tree.hasUnpublishedChanges ? 'changed' : 'published';
  const error = edit.isError ? edit.error : publish.isError ? publish.error : null;

  function saveCourse(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    // world để trống = giữ nguyên (api không có cách bỏ chọn): chỉ gửi khi đã chọn một thế giới.
    const world = String(form.get('world') ?? '') || undefined;
    run(() => api.patch<CourseTree>(`/api/admin/courses/${courseId}`, { title: String(form.get('title')).trim(), description: String(form.get('description')), world }));
  }

  return (
    <div className="max-w-[880px]">
      <Link href="/admin/courses" className="text-sm text-muted underline-offset-2 hover:underline">
        {t('back')}
      </Link>

      <div className="mt-2 flex flex-wrap items-center gap-3">
        <h1 className="min-w-0 flex-1 text-2xl leading-8 font-semibold tracking-[-0.01em]">{tree.title}</h1>
        <StatusPill tone={status === 'published' ? 'positive' : status === 'changed' ? 'warning' : 'neutral'}>
          {t(`status.${status}`, { version: tree.publishedVersion ?? 0 })}
        </StatusPill>
        <Button variant="primary" pending={publish.isPending} disabled={busy || status === 'published'} onClick={() => { setNotice(null); edit.reset(); publish.mutate(); }}>
          {t('publish')}
        </Button>
      </div>
      <p className="mt-1 text-sm text-muted">{t('publishHint')}</p>

      <div className="mt-4 flex flex-col gap-4">
        {notice ? <Notice tone="success">{notice}</Notice> : null}
        {error ? <Notice tone="error">{errorText(error)}</Notice> : null}

        {/* Chỉ chủ trung tâm MOOV đưa khoá vào kho, và chỉ khoá đã xuất bản (api: LIBRARY_MOOV_ONLY, COURSE_NOT_PUBLISHED). */}
        {session.isMoov && session.role === 'OWNER' && tree.publishedVersion != null ? (
          <section aria-labelledby="library-title" className="flex flex-wrap items-center gap-3 rounded-[var(--radius-card)] border border-border bg-surface p-5">
            <div className="min-w-0 flex-1">
              <h2 id="library-title" className="font-semibold">
                {t('library.title')}
              </h2>
              <p className="mt-0.5 text-sm text-muted">{tree.library ? t('library.listed') : t('library.notListed')}</p>
            </div>
            <Button
              variant={tree.library ? 'secondary' : 'primary'}
              disabled={busy}
              onClick={() => run(() => api.put<CourseTree>(`/api/admin/courses/${courseId}/library`, { listed: !tree.library }))}
            >
              {tree.library ? t('library.unlist') : t('library.list')}
            </Button>
          </section>
        ) : null}

        <form key={`${tree.title}|${tree.description}|${tree.world}`} onSubmit={saveCourse} className="rounded-[var(--radius-card)] border border-border bg-surface p-5">
          <TextField label={t('courseTitle')} name="title" defaultValue={tree.title} maxLength={TITLE_MAX} required autoComplete="off" />
          <div className="mt-4">
            <label htmlFor="course-description" className="mb-2 block text-sm font-medium">
              {t('courseDescription')}
            </label>
            <textarea
              id="course-description"
              name="description"
              defaultValue={tree.description ?? ''}
              maxLength={DESCRIPTION_MAX}
              rows={3}
              className="block w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 py-2 text-base outline-none focus:border-accent focus:ring-2 focus:ring-accent-track"
            />
          </div>
          <div className="mt-4">
            <label htmlFor="course-world" className="mb-2 block text-sm font-medium">
              {t('courseWorld')}
            </label>
            <select
              id="course-world"
              name="world"
              defaultValue={tree.world ?? ''}
              aria-describedby="course-world-hint"
              className="h-11 w-full max-w-xs rounded-[var(--radius-control)] border border-control bg-surface px-2 text-base"
            >
              {tree.world ? null : <option value="">{t('courseWorldAuto')}</option>}
              {WORLDS.map((world) => (
                <option key={world.slug} value={world.slug}>
                  {tWorld(world.slug)}
                </option>
              ))}
            </select>
            <p id="course-world-hint" className="mt-1.5 text-sm text-muted">
              {t('courseWorldHint')}
            </p>
          </div>
          <div className="mt-4 flex justify-end">
            <Button type="submit" pending={edit.isPending}>
              {t('saveCourse')}
            </Button>
          </div>
        </form>

        <h2 className="text-base font-semibold">{t('modules')}</h2>
        {modules.length === 0 ? (
          <p className="rounded-[var(--radius-card)] border border-dashed border-control px-4 py-3 text-sm text-muted">{t('modulesEmpty')}</p>
        ) : null}
        <SortableList ids={modules.map((module) => module.id ?? '')} onReorder={(ids) => reorder('modules', ids)}>
          <ul className="flex flex-col gap-3">
            {modules.map((module) => {
              const id = module.id ?? '';
              return (
                <SortableItem key={id} id={id} title={module.title ?? ''}>
                  {(handle) => (
                    <ModuleCard
                      courseId={courseId}
                      module={module}
                      handle={handle}
                      pending={busy}
                      onRename={(title) => run(() => api.patch<CourseTree>(`/api/admin/courses/${courseId}/modules/${id}`, { title }))}
                      onDelete={() => run(() => api.del<CourseTree>(`/api/admin/courses/${courseId}/modules/${id}`))}
                      onAddLesson={(title, kind) => run(() => api.post<CourseTree>(`/api/admin/courses/${courseId}/modules/${id}/lessons`, { title, kind }))}
                      onUpdateLesson={(lessonId, title, kind) => run(() => api.patch<CourseTree>(`/api/admin/courses/${courseId}/lessons/${lessonId}`, { title, kind }))}
                      onDeleteLesson={(lessonId) => run(() => api.del<CourseTree>(`/api/admin/courses/${courseId}/lessons/${lessonId}`))}
                      onReorderLessons={(ids) => reorder('lessons', ids, id)}
                      onDeleteActivity={(activityId) => run(() => api.del<CourseTree>(`/api/admin/courses/${courseId}/activities/${activityId}`))}
                      onReorderActivities={(lessonId, ids) => reorder('activities', ids, lessonId)}
                    />
                  )}
                </SortableItem>
              );
            })}
          </ul>
        </SortableList>

        {addingModule ? (
          <InlineForm
            label={t('moduleTitle')}
            maxLength={TITLE_MAX}
            submitLabel={t('addModule')}
            pending={busy}
            autoFocus
            onSubmit={(title) => {
              run(() => api.post<CourseTree>(`/api/admin/courses/${courseId}/modules`, { title }));
              setAddingModule(false);
            }}
            onCancel={() => setAddingModule(false)}
          />
        ) : (
          <div>
            <Button onClick={() => setAddingModule(true)}>{t('addModule')}</Button>
          </div>
        )}
      </div>
    </div>
  );
}
