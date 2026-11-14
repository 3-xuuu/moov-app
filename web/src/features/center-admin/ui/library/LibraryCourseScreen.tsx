'use client';

/* eslint-disable @next/next/no-img-element -- ảnh hành tinh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import Link from 'next/link';
import { useState } from 'react';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { StatusPill } from '@/shared/ui/StatusPill';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { planetImage, worldOfCourse } from '@/shared/worlds';
import { useAdminSession } from '../AdminContext';
import { useLibraryCourse, useLibraryMembership } from './queries';

/**
 * Một khoá trong kho: thông tin, sườn bản xuất bản mới nhất (chặng, bài, đề thi) với link xem trước từng bài, và thêm vào app
 * hay gỡ khỏi app (OWNER, không phải trung tâm MOOV). Khoá Moov đã rút khỏi kho thì không mời thêm lại. Gỡ phải hỏi lại: không phát được mã mới, học sinh đã kích hoạt vẫn học tới hết hạn (plan mục 4.8).
 */
export function LibraryCourseScreen({ courseId }: { courseId: string }) {
  const t = useTranslations('centerAdmin.library');
  const tWorld = useTranslations('student.worlds');
  const session = useAdminSession();
  const errorText = useErrorMessage();
  const detail = useLibraryCourse(courseId);
  const { add, remove } = useLibraryMembership(courseId);
  const [confirming, setConfirming] = useState(false);

  const back = (
    <Link href="/admin/library" className="text-sm text-muted underline-offset-2 hover:underline">
      {t('back')}
    </Link>
  );
  if (detail.isPending) return <p className="text-sm text-muted">…</p>;
  if (detail.isError) {
    return (
      <div className="flex flex-col items-start gap-3">
        {back}
        <Notice tone="error">{errorText(detail.error)}</Notice>
      </div>
    );
  }

  const course = detail.data.course;
  const modules = detail.data.outline?.modules ?? [];
  const world = worldOfCourse(courseId, course?.world);
  const added = course?.added === true;
  const listed = course?.listed === true;
  // Trung tâm MOOV soạn kho chứ không thêm khoá kho vào app (api: LIBRARY_OWN_CENTER); mở thẳng đường dẫn thì chỉ xem.
  const isOwner = session.role === 'OWNER' && !session.isMoov;
  const actionError = add.isError ? add.error : remove.isError ? remove.error : null;

  return (
    <div className="flex max-w-[960px] flex-col gap-5">
      {back}
      <section className="flex flex-col gap-5 rounded-[var(--radius-card)] border border-border bg-surface p-5 sm:flex-row sm:items-center">
        <img src={planetImage(world)} alt="" width={120} height={120} className="size-[120px] shrink-0 object-contain" />
        <div className="min-w-0 flex-1">
          <p className="text-xs font-semibold text-muted">{tWorld(world.slug)}</p>
          <h1 className="text-2xl leading-8 font-bold">{course?.title}</h1>
          {course?.description ? <p className="mt-1 text-sm whitespace-pre-line text-muted">{course.description}</p> : null}
          <p className="num mt-2 text-sm text-muted">{t('counts', { lessons: course?.lessons ?? 0, exams: course?.exams ?? 0 })}</p>
        </div>
        <div className="flex shrink-0 flex-col items-start gap-2 sm:items-end">
          {added ? <StatusPill tone="positive">{t('added')}</StatusPill> : null}
          {!added && !listed ? <p className="max-w-56 text-sm text-muted sm:text-right">{t('unlisted')}</p> : null}
          {isOwner && !added && listed ? (
            <Button variant="primary" pending={add.isPending} onClick={() => add.mutate()}>
              {t('add')}
            </Button>
          ) : null}
          {isOwner && added && !confirming ? (
            <Button variant="danger" onClick={() => setConfirming(true)}>
              {t('remove')}
            </Button>
          ) : null}
        </div>
      </section>

      {confirming ? (
        <section role="alertdialog" aria-labelledby="remove-title" className="rounded-[var(--radius-card)] border border-border bg-surface p-5">
          <h2 id="remove-title" className="font-semibold">
            {t('removeTitle', { title: course?.title ?? '' })}
          </h2>
          <p className="mt-1 text-sm text-muted">{t('removeText')}</p>
          <div className="mt-4 flex gap-2">
            <Button
              variant="danger"
              pending={remove.isPending}
              onClick={() => remove.mutate(undefined, { onSuccess: () => setConfirming(false) })}
            >
              {t('removeConfirm')}
            </Button>
            <Button variant="ghost" autoFocus onClick={() => setConfirming(false)}>
              {t('removeCancel')}
            </Button>
          </div>
        </section>
      ) : null}
      {actionError ? <Notice tone="error">{errorText(actionError)}</Notice> : null}

      <section aria-labelledby="outline-title" className="flex flex-col gap-4">
        <h2 id="outline-title" className="text-lg font-semibold">
          {t('outline')}
        </h2>
        {modules.map((module) => (
          <div key={module.id} className="rounded-[var(--radius-card)] border border-border bg-surface">
            <h3 className="border-b border-border px-5 py-3 font-semibold">{module.title}</h3>
            <ul>
              {(module.lessons ?? []).map((lesson) => (
                <li key={lesson.id} className="flex items-center gap-3 border-b border-rule px-5 py-3 last:border-b-0">
                  <span className="min-w-0 flex-1">
                    <span className="block truncate text-sm font-medium">{lesson.title}</span>
                    <span className="block text-xs text-muted">
                      {lesson.kind === 'EXAM'
                        ? t('examMeta', { minutes: lesson.timeLimitMinutes ?? 0, count: lesson.activities?.length ?? 0 })
                        : t('lessonMeta', { count: lesson.activities?.length ?? 0 })}
                    </span>
                  </span>
                  {/* Đề thi không xem trước được: api không phát từng bài của đề ngoài phòng thi (409 EXAM_ONLY, AGENTS.md mục Studio). */}
                  {lesson.kind === 'EXAM' ? null : (
                    <Link
                      href={`/admin/library/${courseId}/lessons/${lesson.id}`}
                      aria-label={t('previewNamed', { title: lesson.title ?? '' })}
                      className="inline-flex min-h-10 shrink-0 items-center text-sm font-semibold text-accent hover:underline"
                    >
                      {t('preview')}
                    </Link>
                  )}
                </li>
              ))}
            </ul>
          </div>
        ))}
      </section>
    </div>
  );
}
