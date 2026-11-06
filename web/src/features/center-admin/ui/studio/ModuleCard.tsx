'use client';

import { useTranslations } from 'next-intl';
import { useState } from 'react';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { StatusPill } from '@/shared/ui/StatusPill';
import { ActivityList } from './ActivityList';
import { InlineForm } from './InlineForm';
import { SortableItem, SortableList } from './SortableList';

export type ModuleNode = components['schemas']['ModuleNode'];
export type LessonNode = components['schemas']['LessonNode'];

export const LESSON_KINDS = ['STANDARD', 'EXAM'] as const;
const TITLE_MAX = 200;

type Props = {
  courseId: string;
  module: ModuleNode;
  /** Tay cầm kéo module, do danh sách module đưa xuống. */
  handle: React.ReactNode;
  pending: boolean;
  onRename: (title: string) => void;
  onDelete: () => void;
  onAddLesson: (title: string, kind: string) => void;
  onUpdateLesson: (lessonId: string, title: string, kind: string) => void;
  onDeleteLesson: (lessonId: string) => void;
  onReorderLessons: (ids: string[]) => void;
  onDeleteActivity: (activityId: string) => void;
  onReorderActivities: (lessonId: string, ids: string[]) => void;
};

/** Một module: tên, các bài học kéo thả được, thêm bài. Xoá hai bước để bấm nhầm không mất cả module. */
export function ModuleCard({ courseId, module, handle, pending, onRename, onDelete, onAddLesson, onUpdateLesson, onDeleteLesson, onReorderLessons, onDeleteActivity, onReorderActivities }: Props) {
  const t = useTranslations('centerAdmin.studio');
  const lessons = module.lessons ?? [];
  const [renaming, setRenaming] = useState(false);
  const [confirmDelete, setConfirmDelete] = useState(false);
  const [editingLesson, setEditingLesson] = useState<string | null>(null);
  const [addingLesson, setAddingLesson] = useState(false);
  const [newKind, setNewKind] = useState<string>('STANDARD');
  const [editKind, setEditKind] = useState<string>('STANDARD');

  return (
    <section className="rounded-[var(--radius-card)] border border-border bg-surface">
      <header className="flex items-center gap-1 border-b border-rule px-2 py-1">
        {handle}
        {renaming ? (
          <div className="min-w-0 flex-1 py-1">
            <InlineForm
              label={t('moduleTitle')}
              initial={module.title}
              maxLength={TITLE_MAX}
              submitLabel={t('save')}
              pending={pending}
              autoFocus
              onSubmit={(title) => {
                onRename(title);
                setRenaming(false);
              }}
              onCancel={() => setRenaming(false)}
            />
          </div>
        ) : (
          <>
            <h3 className="min-w-0 flex-1 truncate text-base font-semibold">{module.title}</h3>
            <Button variant="ghost" className="h-11" onClick={() => setRenaming(true)}>
              {t('rename')}
            </Button>
            {confirmDelete ? (
              <>
                <Button
                  variant="danger"
                  className="h-11"
                  pending={pending}
                  onClick={() => {
                    setConfirmDelete(false);
                    onDelete();
                  }}
                >
                  {t('confirmDeleteModule', { title: module.title ?? '', count: lessons.length })}
                </Button>
                <Button className="h-11" onClick={() => setConfirmDelete(false)}>
                  {t('cancel')}
                </Button>
              </>
            ) : (
              <Button variant="ghost" className="h-11 text-negative" onClick={() => setConfirmDelete(true)}>
                {t('delete')}
              </Button>
            )}
          </>
        )}
      </header>

      <div className="px-2 py-2">
        {lessons.length === 0 ? <p className="px-2 py-2 text-sm text-muted">{t('lessonsEmpty')}</p> : null}
        <SortableList ids={lessons.map((lesson) => lesson.id ?? '')} onReorder={onReorderLessons}>
          <ul className="flex flex-col">
            {lessons.map((lesson) => {
              const id = lesson.id ?? '';
              return (
                <SortableItem key={id} id={id} title={lesson.title ?? ''}>
                  {(lessonHandle) => (
                    <>
                    <div className="flex items-center gap-1 rounded-[var(--radius-control)] bg-surface">
                      {lessonHandle}
                      {editingLesson === id ? (
                        <div className="min-w-0 flex-1 py-1">
                          <InlineForm
                            label={t('lessonTitle')}
                            initial={lesson.title}
                            maxLength={TITLE_MAX}
                            submitLabel={t('save')}
                            pending={pending}
                            autoFocus
                            extra={<KindSelect value={editKind} onChange={setEditKind} />}
                            onSubmit={(title) => {
                              onUpdateLesson(id, title, editKind);
                              setEditingLesson(null);
                            }}
                            onCancel={() => setEditingLesson(null)}
                          />
                        </div>
                      ) : (
                        <>
                          <span className="min-w-0 flex-1 truncate text-sm">{lesson.title}</span>
                          {lesson.kind === 'EXAM' ? <StatusPill tone="accent">{t('kind.EXAM')}</StatusPill> : null}
                          <Button
                            variant="ghost"
                            className="h-11"
                            onClick={() => {
                              setEditKind(lesson.kind ?? 'STANDARD');
                              setEditingLesson(id);
                            }}
                          >
                            {t('rename')}
                          </Button>
                          <Button variant="ghost" className="h-11 text-negative" onClick={() => onDeleteLesson(id)}>
                            {t('delete')}
                          </Button>
                        </>
                      )}
                    </div>
                    <ActivityList
                      courseId={courseId}
                      lessonId={id}
                      activities={lesson.activities ?? []}
                      pending={pending}
                      onDelete={onDeleteActivity}
                      onReorder={(ids) => onReorderActivities(id, ids)}
                    />
                    </>
                  )}
                </SortableItem>
              );
            })}
          </ul>
        </SortableList>

        <div className="mt-2 px-2">
          {addingLesson ? (
            <InlineForm
              label={t('lessonTitle')}
              maxLength={TITLE_MAX}
              submitLabel={t('addLesson')}
              pending={pending}
              autoFocus
              extra={<KindSelect value={newKind} onChange={setNewKind} />}
              onSubmit={(title) => {
                onAddLesson(title, newKind);
                setAddingLesson(false);
              }}
              onCancel={() => setAddingLesson(false)}
            />
          ) : (
            <Button onClick={() => setAddingLesson(true)}>{t('addLesson')}</Button>
          )}
        </div>
      </div>
    </section>
  );
}

function KindSelect({ value, onChange }: { value: string; onChange: (kind: string) => void }) {
  const t = useTranslations('centerAdmin.studio');
  return (
    <select
      aria-label={t('lessonKind')}
      value={value}
      onChange={(event) => onChange(event.target.value)}
      className="h-10 rounded-[var(--radius-control)] border border-control bg-surface px-2 text-base"
    >
      {LESSON_KINDS.map((kind) => (
        <option key={kind} value={kind}>
          {t(`kind.${kind}`)}
        </option>
      ))}
    </select>
  );
}
