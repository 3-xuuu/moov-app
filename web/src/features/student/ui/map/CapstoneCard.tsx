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
type Readiness = components['schemas']['CapstoneReadiness'];
type Check = components['schemas']['ProjectCheck'];
const CRITERIA = ['idea', 'technique', 'creativity', 'presentation'] as const;

/**
 * Dự án tốt nghiệp của khoá (Nhóm 11, K5c): học đủ bài thì mở; bước 1 làm và lưu dự án (đạt đủ yêu cầu của đề), bước 2 giới thiệu và nộp. Chờ giáo viên chấm (hạn ghi rõ), xem nhận xét; bị trả về thì
 * sửa dự án và nộp lại. Chứng chỉ chỉ cấp khi dự án được duyệt. Không có dự án tốt nghiệp ở khoá này thì không hiện gì.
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
  const current = state.data;
  const open = Boolean(current?.available && current.submission?.status !== 'APPROVED');
  // Hỏi lại mỗi lần khung hiện: em vừa ở bài dự án về thì bản đã lưu đã khác.
  const readiness = useQuery({
    queryKey: [...key, 'readiness'],
    queryFn: () => api.get<Readiness>(`/api/student/courses/${courseId}/capstone/readiness`),
    enabled: open,
    staleTime: 0,
    refetchOnMount: 'always',
    retry: false,
  });
  const submit = useMutation({
    mutationFn: () => api.post<unknown>(`/api/student/courses/${courseId}/capstone`, { description: description.trim() }),
    onSuccess: () => setDescription(''),
    // Cả khi lỗi: dự án có thể đã đổi ở tab khác, danh sách yêu cầu phải hỏi lại.
    onSettled: () => void queryClient.invalidateQueries({ queryKey: key }),
  });
  const data = state.data;
  if (!data || (!data.available && !data.submission)) return null;
  const sub = data.submission;
  const canSubmit = data.available && (!sub || sub.status === 'REVISION');
  const ready = readiness.data;
  const locked = (ready?.lessonsNeeded ?? 0) > 0;
  const unmet = (ready?.checks ?? []).filter((check) => !check.ok).length;
  const complete = Boolean(ready?.saved) && unmet === 0;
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
          {sub.total != null ? <p className="num font-semibold text-site-ink">{t('total', { n: sub.total })}</p> : null}
          {sub.comment ? <p className="mt-1 rounded-xl bg-white p-3">{sub.comment}</p> : null}
        </div>
      ) : null}
      {open && readiness.isError ? <div className="mt-2"><Notice tone="error">{errorText(readiness.error)}</Notice></div> : null}
      {open && locked ? <p className="num mt-2 rounded-xl bg-white p-3 text-sm font-semibold text-site-ink">{t('locked', { n: ready?.lessonsNeeded ?? 0 })}</p> : null}
      {open && ready && !locked && data.lessonId ? (
        <>
          {canSubmit ? <h4 className="mt-3 text-sm font-semibold text-site-ink">{t('step1')}</h4> : null}
          <Link href={lessonPath(courseId, data.lessonId, false)} className={`${BTN_NAVY} mt-1 h-11 text-[15px] ${FOCUS}`}>{t('openProject')}</Link>
          {canSubmit ? (
            <>
              <p role="status" className="mt-2 text-sm text-site-text-2">{!ready.saved ? t('notSaved') : unmet > 0 ? t('missing', { n: unmet }) : t('saved')}</p>
              {ready.saved ? <Requirements activityType={data.activityType ?? ''} checks={ready.checks ?? []} /> : null}
            </>
          ) : null}
        </>
      ) : null}
      {canSubmit && !locked && complete ? (
        <form
          className="mt-3 flex flex-col gap-2"
          onSubmit={(event) => {
            event.preventDefault();
            if (description.trim().length >= 10) submit.mutate();
          }}
        >
          <h4 className="text-sm font-semibold text-site-ink">{t('step2')}</h4>
          <label htmlFor={`${id}-desc`} className="text-sm text-site-text-2">{t('describe')}</label>
          <textarea id={`${id}-desc`} rows={3} maxLength={600} value={description} onChange={(e) => setDescription(e.target.value)} className={`${KID_INPUT} h-auto min-h-24 py-3 text-base`} />
          <p className="text-xs text-site-muted">{t('describeHint')}</p>
          <button type="submit" disabled={description.trim().length < 10 || submit.isPending} aria-busy={submit.isPending || undefined} className={`${BTN_ORANGE} h-12 text-base disabled:opacity-60`}>
            {t(sub ? 'resubmit' : 'submit')}
          </button>
        </form>
      ) : null}
      {submit.isError ? <div className="mt-2"><Notice tone="error">{errorText(submit.error)}</Notice></div> : null}
    </section>
  );
}

/** Từng yêu cầu của đề theo bản đã lưu, cùng lời như trong bài dự án của loại đó. */
function Requirements({ activityType, checks }: { activityType: string; checks: Check[] }) {
  const jr = useTranslations('student.learn.jr');
  const stage = useTranslations('student.learn.stage');
  const app = useTranslations('student.learn.appBuilder');
  if (checks.length === 0) return null;
  const label = ({ kind = '', name = '' }: Check) => {
    if (activityType === 'APP_BUILDER') return app(`need.${kind}`, { name: kind === 'component' ? app(`type.${name}`) : name });
    const t = activityType === 'BLOCK_JR' ? jr : stage;
    return t(`need.${kind}`, { name: t.has(`opcode.${name}`) ? t(`opcode.${name}`) : name });
  };
  return (
    <ul className="mt-1 flex flex-col gap-1 text-sm text-site-text-2">
      {checks.map((check) => (
        <li key={`${check.kind}:${check.name}`} className="flex items-start gap-2">
          <span aria-hidden="true" className={check.ok ? 'text-positive' : 'text-negative'}>{check.ok ? '✓' : '✗'}</span>
          <span>{label(check)}</span>
        </li>
      ))}
    </ul>
  );
}
