'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useId, useState } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { BTN_NAVY, BTN_ORANGE, FOCUS, KID_INPUT } from '../hub/styles';
import { lessonPath } from './model';

type State = components['schemas']['CapstoneState'];
const CRITERIA = ['idea', 'technique', 'creativity', 'presentation'] as const;

/**
 * Dự án tốt nghiệp của khoá (Nhóm 11, K5c): em làm dự án trong bài đã đánh dấu, nộp kèm mô tả, chờ giáo viên chấm (hạn ghi rõ), xem nhận xét; bị trả về thì sửa dự án và nộp lại. Chứng chỉ chỉ cấp
 * khi dự án được duyệt. Không có dự án tốt nghiệp ở khoá này thì không hiện gì.
 */
export function CapstoneCard({ courseId }: { courseId: string }) {
  const t = useTranslations('student.capstone');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const id = useId();
  const key = ['student', 'capstone', courseId] as const;
  const state = useQuery({ queryKey: key, queryFn: () => api.get<State>(`/api/student/courses/${courseId}/capstone`), retry: false });
  const [description, setDescription] = useState('');
  const submit = useMutation({
    mutationFn: () => api.post<unknown>(`/api/student/courses/${courseId}/capstone`, { description: description.trim() }),
    onSuccess: () => {
      setDescription('');
      void queryClient.invalidateQueries({ queryKey: key });
    },
  });
  const data = state.data;
  if (!data || (!data.available && !data.submission)) return null;
  const sub = data.submission;
  const canSubmit = data.available && (!sub || sub.status === 'REVISION');
  const date = (iso: string | undefined) => (iso ? format.dateTime(new Date(iso), { dateStyle: 'medium' }) : '');

  return (
    <section aria-labelledby={`${id}-title`} className="mt-4 rounded-2xl bg-site-paper-2 p-4">
      <h3 id={`${id}-title`} className="font-display text-base font-bold text-site-ink">{t('title')}</h3>
      <p className="mt-1 text-sm text-site-text-2">{t(sub ? `state.${sub.status as 'SUBMITTED' | 'APPROVED' | 'REVISION'}` : 'intro')}</p>
      {sub?.status === 'SUBMITTED' ? <p className="num mt-1 text-sm text-site-muted">{t('due', { date: date(sub.dueAt) })}</p> : null}
      {sub && sub.status !== 'SUBMITTED' ? (
        <div className="mt-2 flex flex-col gap-1 text-sm text-site-text-2">
          <ul className="flex flex-wrap gap-2">
            {CRITERIA.map((c) => (
              <li key={c} className="num rounded-lg bg-white px-2 py-1">{t(`criterion.${c}`)}: {sub.scores?.[c] ?? '–'}/5</li>
            ))}
          </ul>
          {sub.comment ? <p className="mt-1 rounded-xl bg-white p-3">{sub.comment}</p> : null}
        </div>
      ) : null}
      {data.available && data.lessonId && (!sub || sub.status !== 'APPROVED') ? (
        <Link href={lessonPath(courseId, data.lessonId, false)} className={`${BTN_NAVY} mt-3 h-11 text-[15px] ${FOCUS}`}>{t('openProject')}</Link>
      ) : null}
      {canSubmit ? (
        <form
          className="mt-3 flex flex-col gap-2"
          onSubmit={(event) => {
            event.preventDefault();
            if (description.trim().length >= 10) submit.mutate();
          }}
        >
          <label htmlFor={`${id}-desc`} className="text-sm font-semibold text-site-ink">{t('describe')}</label>
          <textarea id={`${id}-desc`} rows={3} maxLength={600} value={description} onChange={(e) => setDescription(e.target.value)} className={`${KID_INPUT} h-auto min-h-24 py-3 text-base`} />
          <p className="text-xs text-site-muted">{t('describeHint')}</p>
          {submit.isError ? <Notice tone="error">{errorText(submit.error)}</Notice> : null}
          <button type="submit" disabled={description.trim().length < 10 || submit.isPending} aria-busy={submit.isPending || undefined} className={`${BTN_ORANGE} h-12 text-base disabled:opacity-60`}>
            {t(sub ? 'resubmit' : 'submit')}
          </button>
        </form>
      ) : null}
    </section>
  );
}
