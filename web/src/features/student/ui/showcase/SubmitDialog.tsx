'use client';

import { useTranslations } from 'next-intl';
import { useState } from 'react';
import { isKind } from '@/features/showcase/kinds';
import { FormDialog } from '@/shared/ui/FormDialog';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { KID_INPUT } from '../hub/styles';
import { useShowcaseMine, useSubmittable, useSubmitShowcase, type ShowcaseMine } from './showcase';

const TITLE_MAX = 40;
/** Api đếm theo ký tự Unicode (code point), nên ô nhập cũng đếm vậy (emoji là một ký tự, không phải hai). */
const clip = (value: string) => Array.from(value).slice(0, TITLE_MAX).join('');

/**
 * "Chia sẻ dự án": em chọn một bài dự án ở khoá của mình (Xưởng App, Sân khấu Khối, Sân khấu Bé) và đặt tên tác phẩm. Api gửi BẢN CHỤP của dự án đã lưu; chưa lưu thì 409 `PROJECT_NOT_SAVED`.
 * Gửi lại cùng một bài thay bản cũ (giáo viên duyệt lại). Tên là ô chữ DUY NHẤT của phòng trưng bày (1 đến 40 ký tự, api kiểm số điện thoại, email, link).
 */
export function SubmitDialog({ onClose, onSubmitted }: { onClose: () => void; onSubmitted: (item: ShowcaseMine) => void }) {
  const t = useTranslations('showcase.student');
  const errorText = useErrorMessage();
  const projects = useSubmittable(true);
  const mine = useShowcaseMine();
  const submit = useSubmitShowcase();
  const [activityId, setActivityId] = useState<string | null>(null);
  const [title, setTitle] = useState('');
  // Tên do em gõ tay thì đổi bài không ghi đè; chưa gõ thì tên theo bài đang chọn.
  const [edited, setEdited] = useState(false);
  const list = (projects.data ?? []).filter((project) => project.activityId && isKind(project.kind));
  const picked = list.find((project) => project.activityId === activityId) ?? null;
  const already = picked ? (mine.data ?? []).some((item) => item.activityId === picked.activityId) : false;
  const trimmed = title.trim();

  function pick(id: string) {
    setActivityId(id);
    const project = list.find((candidate) => candidate.activityId === id);
    if (project && !edited) setTitle(clip(project.title ?? ''));
  }

  return (
    <FormDialog
      title={t('shareTitle')}
      description={t('shareDesc')}
      submitLabel={t('shareSubmit')}
      cancelLabel={t('cancel')}
      pending={submit.isPending}
      submitDisabled={picked === null || !picked.saved || trimmed === ''}
      error={submit.isError ? errorText(submit.error) : null}
      onCancel={onClose}
      onSubmit={() => {
        if (!picked || !picked.saved || !picked.courseId || !picked.activityId || trimmed === '') return;
        submit.mutate({ courseId: picked.courseId, activityId: picked.activityId, title: trimmed }, { onSuccess: onSubmitted });
      }}
    >
      {projects.isPending ? (
        <p className="text-sm text-muted">{t('loading')}</p>
      ) : projects.isError ? (
        <Notice tone="error">{errorText(projects.error)}</Notice>
      ) : list.length === 0 ? (
        <Notice tone="info">{t('noProjects')}</Notice>
      ) : (
        <>
          <fieldset className="flex flex-col gap-1">
            <legend className="mb-1 text-sm font-medium">{t('pick')}</legend>
            {list.map((project) => (
              <label key={project.activityId} className={`flex min-h-11 items-center gap-3 rounded-lg border border-control px-3 py-2 ${project.saved ? 'cursor-pointer hover:bg-raised' : 'opacity-60'}`}>
                <input
                  type="radio"
                  name="project"
                  disabled={!project.saved}
                  checked={activityId === project.activityId}
                  onChange={() => pick(project.activityId ?? '')}
                  className="size-5 accent-[var(--accent)]"
                />
                <span className="min-w-0 flex-1">
                  <span className="block font-semibold">{project.title}</span>
                  <span className="block text-xs text-muted">
                    {project.courseTitle} · {isKind(project.kind) ? t(`kind.${project.kind}`) : ''}
                    {project.saved ? '' : ` · ${t('notSaved')}`}
                  </span>
                </span>
              </label>
            ))}
          </fieldset>
          <div>
            <label htmlFor="showcase-title" className="mb-1 block text-sm font-medium">
              {t('titleLabel')}
            </label>
            <input
              id="showcase-title"
              value={title}
              onChange={(event) => {
                setTitle(clip(event.target.value));
                setEdited(true);
              }}
              autoComplete="off"
              aria-describedby="showcase-title-hint"
              className={KID_INPUT}
            />
            <p id="showcase-title-hint" className="mt-1.5 text-xs text-muted">
              {t('titleHint', { max: TITLE_MAX })}
            </p>
          </div>
          {already ? <Notice tone="warning">{t('resubmitHint')}</Notice> : null}
          {picked === null || trimmed === '' ? <p className="text-xs text-muted">{t('needPick')}</p> : null}
        </>
      )}
    </FormDialog>
  );
}
