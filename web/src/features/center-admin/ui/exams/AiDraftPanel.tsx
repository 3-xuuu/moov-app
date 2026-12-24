'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useLocale, useTranslations } from 'next-intl';
import { useId, useState } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';

type View = components['schemas']['WritingDraftView'];
type Grade = components['schemas']['AiWritingGrade'];

/** Các dạng đề AI chấm được (cùng danh sách ở `WritingDraftService`). `picture`: đề có hình, giáo viên phải tả tranh. */
const TASKS = [
  { rubric: 'CAMBRIDGE_A2_KEY', taskType: 'EMAIL', picture: false },
  { rubric: 'CAMBRIDGE_A2_KEY', taskType: 'PICTURE_STORY', picture: true },
  { rubric: 'CAMBRIDGE_B1_PRELIMINARY', taskType: 'EMAIL', picture: false },
  { rubric: 'CAMBRIDGE_B1_PRELIMINARY', taskType: 'ARTICLE', picture: false },
  { rubric: 'CAMBRIDGE_B1_PRELIMINARY', taskType: 'STORY', picture: false },
  { rubric: 'CAMBRIDGE_A2_FLYERS', taskType: 'PICTURE_STORY', picture: true },
  { rubric: 'CAMBRIDGE_A1_MOVERS', taskType: 'MOVERS_COMPLETE_SENTENCE', picture: true },
  { rubric: 'CAMBRIDGE_A1_MOVERS', taskType: 'MOVERS_ANSWER_QUESTION', picture: true },
  { rubric: 'CAMBRIDGE_A1_MOVERS', taskType: 'MOVERS_WRITE_SENTENCE', picture: true },
] as const;

const FLAGS = ['UNDER_LENGTH', 'OFF_TOPIC', 'OFF_TOPIC_PARTIAL', 'PROMPT_PARTLY_COPIED', 'MEMORISED_SUSPECTED', 'INSTRUCTION_IN_ANSWER', 'SENSITIVE_CONTENT'] as const;
const REASONS = ['NO_CONTENT', 'WRONG_LANGUAGE', 'COPIED_PROMPT', 'CONTENT_BLOCKED'] as const;

const FIELD = 'block w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 py-2 text-base outline-none focus:border-accent focus:ring-2 focus:ring-accent-track';

/**
 * AI chấm nháp một bài viết: giáo viên chọn dạng đề rồi bấm chấm. Kết quả chỉ để tham khảo, KHÔNG tự thành điểm: giáo viên bấm "Dùng gợi ý" để điền vào ô chấm rồi tự lưu.
 * `onUse` null khi thang của đề không quy đổi được từ điểm Cambridge (IELTS, TOEIC).
 */
export function AiDraftPanel({ attemptId, activityId, onUse }: { attemptId: string; activityId: string; onUse: ((score: number, comment: string) => void) | null }) {
  const t = useTranslations('centerAdmin.writings.ai');
  const tCommon = useTranslations('common');
  const locale = useLocale();
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const id = useId();
  const [open, setOpen] = useState(false);
  // null: chưa tự chọn, theo dạng đề của bản nháp đã lưu.
  const [picked, setPicked] = useState<number | null>(null);
  const [points, setPoints] = useState('');
  const [facts, setFacts] = useState('');
  const url = `/api/admin/ai/exam-writings/${attemptId}/${activityId}/draft`;
  const key = ['admin', 'exam-writing-draft', attemptId, activityId] as const;
  const saved = useQuery({ queryKey: key, queryFn: () => api.get<View>(url), enabled: open, staleTime: 0 });
  const draft = saved.data?.draft;
  const savedTask = TASKS.findIndex((item) => item.rubric === draft?.rubric && item.taskType === draft?.taskType);
  const task = picked ?? Math.max(0, savedTask);
  const contentPoints = points.split('\n').map((line) => line.trim()).filter(Boolean);
  const pointsInvalid = contentPoints.length > 6 || contentPoints.some((line) => line.length > 300);
  const create = useMutation({
    // GET còn đang bay mà về sau POST sẽ đè mất điểm vừa chấm.
    onMutate: () => queryClient.cancelQueries({ queryKey: key }),
    mutationFn: () =>
      api.post<View>(url, {
        rubric: TASKS[task].rubric,
        taskType: TASKS[task].taskType,
        contentPoints,
        visualFacts: TASKS[task].picture ? facts.trim() : undefined,
        feedbackLanguage: locale === 'en' ? 'en' : 'vi',
      }),
    onSuccess: (view) => queryClient.setQueryData(key, view),
  });

  if (!open) {
    return (
      <div className="mt-4">
        <Button onClick={() => setOpen(true)}>{t('open')}</Button>
      </div>
    );
  }
  const grade = draft?.grade;
  return (
    <section aria-label={t('title')} className="mt-4 rounded-md border border-border bg-raised/60 p-3">
      <h3 className="text-sm font-semibold">{t('title')}</h3>
      <p className="mt-0.5 text-[13px] text-muted">{t('note')}</p>
      <div className="mt-3 grid gap-3 sm:grid-cols-2">
        <div>
          <label htmlFor={`${id}-task`} className="mb-2 block text-sm font-medium">{t('task')}</label>
          <select id={`${id}-task`} value={task} onChange={(event) => setPicked(Number(event.target.value))} className={`${FIELD} h-11`}>
            {TASKS.map((item, index) => (
              <option key={`${item.rubric}-${item.taskType}`} value={index}>
                {t(`rubric.${item.rubric}`)} · {t(`taskType.${item.taskType}`)}
              </option>
            ))}
          </select>
        </div>
        <div>
          <label htmlFor={`${id}-points`} className="mb-2 block text-sm font-medium">{t('points')}</label>
          <textarea id={`${id}-points`} rows={3} maxLength={1800} value={points} onChange={(event) => setPoints(event.target.value)} className={FIELD} />
          {pointsInvalid ? <p className="mt-1 text-[13px] font-medium">{t('pointsInvalid')}</p> : null}
        </div>
        {TASKS[task].picture ? (
          <div className="sm:col-span-2">
            <label htmlFor={`${id}-facts`} className="mb-2 block text-sm font-medium">{t('facts')}</label>
            <textarea id={`${id}-facts`} rows={3} maxLength={2000} value={facts} onChange={(event) => setFacts(event.target.value)} className={FIELD} />
          </div>
        ) : null}
      </div>
      {create.isError ? <div className="mt-3"><Notice tone="error">{errorText(create.error)}</Notice></div> : null}
      {saved.isError ? <div className="mt-3"><Notice tone="error">{errorText(saved.error)}</Notice></div> : null}
      <div className="mt-3">
        <Button pending={create.isPending} disabled={saved.isPending || pointsInvalid || (TASKS[task].picture && !facts.trim())} onClick={() => create.mutate()}>
          {grade ? t('again') : t('run')}
        </Button>
      </div>
      {saved.isPending ? <p className="mt-3 text-sm text-muted">{tCommon('loading')}</p> : null}
      {grade && savedTask >= 0 ? (
        <p className="mt-3 text-[13px] text-muted">{t('gradedAs', { task: `${t(`rubric.${TASKS[savedTask].rubric}`)} · ${t(`taskType.${TASKS[savedTask].taskType}`)}` })}</p>
      ) : null}
      {grade ? <GradeView grade={grade} onUse={onUse} /> : null}
    </section>
  );
}

function GradeView({ grade, onUse }: { grade: Grade; onUse: ((score: number, comment: string) => void) | null }) {
  const t = useTranslations('centerAdmin.writings.ai');
  const flags = (grade.flags ?? []).filter((flag): flag is (typeof FLAGS)[number] => (FLAGS as readonly string[]).includes(flag));
  const reason = REASONS.find((item) => item === grade.notRateableReason);
  const scored = grade.total != null && grade.totalMax != null && grade.totalMax > 0;
  return (
    <div className="mt-3 border-t border-border pt-3 text-sm">
      {grade.status === 'NOT_RATEABLE' ? <Notice tone="info">{reason ? t(`reason.${reason}`) : t('notRateable')}</Notice> : null}
      {flags.length > 0 ? (
        <ul className="mt-2 flex flex-col gap-1">
          {flags.map((flag) => (
            <li key={flag} className="font-medium">{t(`flag.${flag}`)}</li>
          ))}
        </ul>
      ) : null}
      {grade.confidence === 'LOW' ? <p className="mt-2 font-medium">{t('lowConfidence')}</p> : null}
      {scored ? (
        <p className="num mt-2 font-semibold">
          {t('total', { score: grade.total!, max: grade.totalMax! })}
          {grade.cefr ? ` · ${t('cefr', { level: grade.cefr })}` : ''}
        </p>
      ) : null}
      <ul className="mt-2 flex flex-col gap-1">
        {(grade.criteria ?? []).map((criterion) => (
          <li key={criterion.code}>
            <span className="num font-medium">{criterion.code}: {criterion.score ?? '–'}/{criterion.max}</span> {criterion.reason}
          </li>
        ))}
      </ul>
      {(grade.corrections ?? []).length > 0 ? (
        <ul className="mt-2 flex flex-col gap-1">
          {(grade.corrections ?? []).map((correction, index) => (
            <li key={index}>
              <s>{correction.original}</s> → <strong>{correction.suggestion}</strong> <span className="text-muted">{correction.explanation}</span>
            </li>
          ))}
        </ul>
      ) : null}
      {grade.summary ? <p className="mt-2">{grade.summary}</p> : null}
      {[...(grade.strengths ?? []), ...(grade.nextSteps ?? [])].map((line, index) => (
        <p key={index} className="text-muted">{line}</p>
      ))}
      {onUse && scored ? (
        <div className="mt-3">
          <Button onClick={() => onUse(Math.round((grade.total! / grade.totalMax!) * 100), grade.summary ?? '')}>{t('use')}</Button>
        </div>
      ) : null}
    </div>
  );
}
