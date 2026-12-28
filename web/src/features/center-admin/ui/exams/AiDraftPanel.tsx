'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useLocale, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useId, useState } from 'react';
import { viOrEn } from '@/i18n/config';
import { AI_POINTS_INPUT_MAX, AI_WRITING_TASKS as TASKS, aiConvertsToPercent, aiPointLines, aiPointsValid, aiTaskIndex, aiIsIelts, aiRunsSystem, aiShownTotal } from '@/features/activities/writing/aiTasks';
import { api, ApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button, BUTTON_BASE, SECONDARY_BUTTON } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { useAdminSession } from '../AdminContext';
import { CRITERION_NAMES } from './criteria';
import type { Criterion, Marks, Ref } from './grading';

type View = components['schemas']['WritingDraftView'];
type Grade = components['schemas']['AiWritingGrade'];
type Status = components['schemas']['WritingDraftStatus'];

const FLAGS = ['UNDER_LENGTH', 'OFF_TOPIC', 'OFF_TOPIC_PARTIAL', 'PROMPT_PARTLY_COPIED', 'MEMORISED_SUSPECTED', 'INSTRUCTION_IN_ANSWER', 'SENSITIVE_CONTENT'] as const;
const REASONS = ['NO_CONTENT', 'WRONG_LANGUAGE', 'COPIED_PROMPT', 'CONTENT_BLOCKED'] as const;

const FIELD = 'block w-full rounded-[var(--radius-control)] border border-control bg-surface px-3 py-2 text-base outline-none focus:border-accent focus:ring-2 focus:ring-accent-track';

const STATUS_KEY = ['admin', 'exam-writing-draft', 'status'] as const;
const draftKey = ({ attemptId, activityId }: Ref) => ['admin', 'exam-writing-draft', attemptId, activityId] as const;
const draftUrl = ({ attemptId, activityId }: Ref) => `/api/admin/ai/exam-writings/${attemptId}/${activityId}/draft`;

/** AI chấm nháp có bật không, lượt chấm trung tâm còn và số lượt mỗi lần chấm. Đọc lại khi quay về tab: chủ trung tâm mua thêm ở tab khác. */
export function useWritingDraftStatus() {
  return useQuery({ queryKey: STATUS_KEY, queryFn: () => api.get<Status>('/api/admin/ai/exam-writings/status'), staleTime: 0, refetchOnWindowFocus: true });
}

/** Bản AI chấm nháp đã lưu của một bài (đọc không tốn lượt AI) và cài đặt giáo viên soạn sẵn cho đề. */
export function useWritingDraft(ref: Ref, enabled: boolean) {
  return useQuery({ queryKey: draftKey(ref), queryFn: () => api.get<View>(draftUrl(ref)), enabled, staleTime: 0, refetchOnWindowFocus: false });
}

/** Điểm AI của những tiêu chí khớp đúng bộ đang chấm (cùng mã, cùng điểm tối đa): chỉ các điểm này đặt cạnh ô của giáo viên và điền được vào phiếu. */
export function aiMarks(grade: Grade | undefined, criteria: readonly Criterion[] | null): Marks {
  const out: Marks = {};
  for (const c of grade?.criteria ?? []) {
    if (c.score != null && Number.isInteger(c.score) && criteria?.some((own) => own.code === c.code && own.max === c.max)) out[c.code!] = c.score;
  }
  return out;
}

type Props = {
  attempt: Ref;
  view: ReturnType<typeof useWritingDraft>;
  criteria: readonly Criterion[] | null;
  onUse: (code: string, value: number) => void;
  /** Điền mọi điểm khớp, kèm nhận xét tóm tắt nếu ô nhận xét đang trống. */
  onUseAll: (marks: Marks, summary: string) => void;
  /** Bài chấm bằng một điểm số: điền điểm quy về 100. Null khi thang của đề không quy đổi được từ điểm Cambridge. */
  onUseScore: ((score: number, summary: string) => void) | null;
};

/**
 * AI chấm nháp một bài viết (mockup 82-02). Kết quả chỉ để tham khảo, KHÔNG tự thành điểm: giáo viên bấm "Dùng điểm này" để điền vào phiếu rồi tự lưu. Học sinh không thấy bản này.
 */
export function AiDraftPanel({ attempt, view, criteria, onUse, onUseAll, onUseScore }: Props) {
  const t = useTranslations('centerAdmin.writings.ai');
  const tDesk = useTranslations('centerAdmin.writingDesk');
  const tCommon = useTranslations('common');
  const locale = useLocale();
  const errorText = useErrorMessage();
  const queryClient = useQueryClient();
  const session = useAdminSession();
  const status = useWritingDraftStatus();
  const id = useId();
  // null: chưa tự sửa, theo bản nháp đã lưu rồi tới cài đặt soạn sẵn của bài.
  const [picked, setPicked] = useState<number | null>(null);
  const [typedPoints, setPoints] = useState<string | null>(null);
  const [typedFacts, setFacts] = useState<string | null>(null);
  const draft = view.data?.draft;
  const guide = view.data?.guide;
  const savedTask = aiTaskIndex(draft?.rubric, draft?.taskType);
  const task = picked ?? (savedTask >= 0 ? savedTask : Math.max(0, aiTaskIndex(guide?.rubric, guide?.taskType)));
  // Đã có bản nháp thì theo đúng chữ đã dùng để chấm nó.
  const points = typedPoints ?? (draft ? draft.contentPoints : guide?.contentPoints)?.join('\n') ?? '';
  const facts = typedFacts ?? (draft ? draft.visualFacts : guide?.visualFacts) ?? '';
  const pointsInvalid = !aiPointsValid(points);
  const create = useMutation({
    // GET còn đang bay mà về sau POST sẽ đè mất điểm vừa chấm.
    onMutate: () => queryClient.cancelQueries({ queryKey: draftKey(attempt) }),
    mutationFn: () =>
      api.post<View>(draftUrl(attempt), {
        rubric: TASKS[task].rubric,
        taskType: TASKS[task].taskType,
        contentPoints: aiPointLines(points),
        visualFacts: TASKS[task].picture ? facts.trim() : undefined,
        feedbackLanguage: viOrEn(locale),
      }),
    onSuccess: (data) => queryClient.setQueryData(draftKey(attempt), data),
    // Lượt đã trừ hay đã được trả lại: đọc lại số còn.
    onSettled: () => queryClient.invalidateQueries({ queryKey: STATUS_KEY }),
  });
  const needed = status.data?.gradeRuns?.[aiRunsSystem(TASKS[task].rubric)];
  const left = status.data?.runsLeft;
  const short = needed !== undefined && left !== undefined && left < needed;
  // Câu "không đủ lượt" bên dưới đã nói rồi thì không báo lỗi lần nữa.
  const saidShort = short && create.error instanceof ApiError && create.error.code === 'WRITING_DRAFT_NO_RUNS';
  const grade = draft?.grade;
  const usable = aiMarks(grade, criteria);
  const usableCount = Object.keys(usable).length;
  const run = (
    <Button className="h-11" pending={create.isPending} disabled={view.isPending || short || pointsInvalid || (TASKS[task].picture && !facts.trim())} onClick={() => create.mutate()}>
      {grade ? t('again') : t('run')}
    </Button>
  );
  const settings = (
    <div className="mt-2 flex flex-col gap-3">
      <div>
        <label htmlFor={`${id}-task`} className="mb-1.5 block text-sm font-medium">{t('task')}</label>
        <select id={`${id}-task`} value={task} onChange={(event) => setPicked(Number(event.target.value))} className={`${FIELD} h-11`}>
          {TASKS.map((item, index) => (
            <option key={`${item.rubric}-${item.taskType}`} value={index}>
              {t(`rubric.${item.rubric}`)} · {t(`taskType.${item.taskType}`)}
            </option>
          ))}
        </select>
      </div>
      <div>
        <label htmlFor={`${id}-points`} className="mb-1.5 block text-sm font-medium">{t('points')}</label>
        <textarea id={`${id}-points`} rows={3} maxLength={AI_POINTS_INPUT_MAX} value={points} onChange={(event) => setPoints(event.target.value)} className={FIELD} />
        {pointsInvalid ? <p className="mt-1 text-[13px] font-medium">{t('pointsInvalid')}</p> : null}
      </div>
      {TASKS[task].picture ? (
        <div>
          <label htmlFor={`${id}-facts`} className="mb-1.5 block text-sm font-medium">{t('facts')}</label>
          <textarea id={`${id}-facts`} rows={3} maxLength={2000} value={facts} onChange={(event) => setFacts(event.target.value)} className={FIELD} />
        </div>
      ) : null}
    </div>
  );
  const scored = grade?.total != null && grade.totalMax != null && grade.totalMax > 0;

  return (
    <section aria-label={t('title')} className="flex flex-col gap-3">
      <p className="text-[13px] text-muted">{t('note')}</p>
      {view.isPending ? <p className="text-sm text-muted">{tCommon('loading')}</p> : null}
      {view.isError ? <Notice tone="error">{errorText(view.error)}</Notice> : null}
      {grade && savedTask >= 0 ? <p className="text-[13px] text-muted">{t('gradedAs', { task: `${t(`rubric.${TASKS[savedTask].rubric}`)} · ${t(`taskType.${TASKS[savedTask].taskType}`)}` })}</p> : null}
      {grade ? <GradeView grade={grade} rubric={draft?.rubric} usable={usable} onUse={onUse} /> : null}
      {grade ? (
        <details>
          <summary className="flex min-h-11 cursor-pointer items-center text-sm font-medium">{tDesk('aiSettings')}</summary>
          {settings}
        </details>
      ) : (
        settings
      )}
      {create.isError && !saidShort ? <Notice tone="error">{errorText(create.error)}</Notice> : null}
      {needed !== undefined && left !== undefined ? <p className="num text-sm">{t('runs', { needed, left })}</p> : null}
      {short ? (
        session.role === 'OWNER' && !session.isMoov ? (
          <div className="flex flex-wrap items-center gap-3">
            <p className="text-sm font-medium">{t('noRunsOwner')}</p>
            {/* Tab mới: điểm đang chấm dở trên phiếu không mất. */}
            <Link href="/admin/wallet#wallet-writing" target="_blank" className={`${BUTTON_BASE} ${SECONDARY_BUTTON} min-h-11`}>
              {t('buyRuns')}
            </Link>
          </div>
        ) : (
          <Notice tone="info">{t('noRunsTeacher')}</Notice>
        )
      ) : null}
      <div className="flex flex-wrap items-center justify-end gap-2">
        {run}
        {usableCount > 0 ? (
          <Button className="h-11" onClick={() => onUseAll(usable, grade?.summary ?? '')}>
            {tDesk('useAll', { n: usableCount })}
          </Button>
        ) : null}
        {onUseScore && scored && aiConvertsToPercent(draft?.rubric) ? (
          <Button className="h-11" onClick={() => onUseScore(Math.round((grade!.total! / grade!.totalMax!) * 100), grade!.summary ?? '')}>
            {t('use')}
          </Button>
        ) : null}
      </div>
    </section>
  );
}

function GradeView({ grade, rubric, usable, onUse }: { grade: Grade; rubric: string | undefined; usable: Marks; onUse: (code: string, value: number) => void }) {
  const t = useTranslations('centerAdmin.writings.ai');
  const tDesk = useTranslations('centerAdmin.writingDesk');
  const format = useFormatter();
  const flags = (grade.flags ?? []).filter((flag): flag is (typeof FLAGS)[number] => (FLAGS as readonly string[]).includes(flag));
  const reason = REASONS.find((item) => item === grade.notRateableReason);
  const scored = grade.total != null && grade.totalMax != null && grade.totalMax > 0;
  return (
    <div className="flex flex-col gap-2 text-sm">
      {grade.status === 'NOT_RATEABLE' ? <Notice tone="info">{reason ? t(`reason.${reason}`) : t('notRateable')}</Notice> : null}
      {flags.length > 0 ? (
        <ul className="flex flex-col gap-1 rounded-[var(--radius-control)] bg-pill-negative-bg px-3 py-2 text-pill-negative-ink">
          {flags.map((flag) => (
            <li key={flag} className="font-semibold">{t(`flag.${flag}`)}</li>
          ))}
        </ul>
      ) : null}
      {grade.confidence === 'LOW' ? <p className="font-medium">{t('lowConfidence')}</p> : null}
      <ul className="flex flex-col gap-2">
        {(grade.criteria ?? []).map((criterion, index) => {
          const name = CRITERION_NAMES[criterion.code ?? ''] ?? criterion.code;
          const value = usable[criterion.code ?? ''];
          return (
            <li key={criterion.code} className="rounded-[var(--radius-control)] border border-border p-3">
              <div className="flex flex-wrap items-center gap-2">
                <span className="font-semibold">{name}</span>
                <span className="num rounded-md bg-accent-soft px-2 py-0.5 text-[13px] font-bold text-accent-ink">{tDesk('aiEstimate', { score: criterion.score ?? '–' })}</span>
                {value !== undefined ? (
                  <Button className="ml-auto h-11" aria-label={tDesk('useOneLabel', { name: name ?? '', score: value })} onClick={() => onUse(criterion.code!, value)}>
                    {tDesk('useOne')}
                  </Button>
                ) : (
                  <span className="num ml-auto text-muted">{tDesk('outOf', { max: criterion.max ?? 0 })}</span>
                )}
              </div>
              {criterion.reason ? <p className="mt-1">{criterion.reason}</p> : null}
              {(criterion.evidence ?? []).filter(Boolean).map((quote, i) => (
                <p key={i} className="mt-1 text-muted">
                  <span className="num mr-1.5 inline-grid size-5 place-items-center rounded-full bg-accent-ink text-[11px] font-bold text-white">{index + 1}</span>
                  <q lang="en" className="italic">{quote}</q>
                </p>
              ))}
            </li>
          );
        })}
      </ul>
      {(grade.corrections ?? []).length > 0 ? (
        <ul className="flex flex-col gap-1">
          {(grade.corrections ?? []).map((correction, index) => (
            <li key={index}>
              <s>{correction.original}</s> → <strong>{correction.suggestion}</strong> <span className="text-muted">{correction.explanation}</span>
            </li>
          ))}
        </ul>
      ) : null}
      {grade.summary ? <p>{grade.summary}</p> : null}
      {(['strengths', 'nextSteps'] as const).map((part) =>
        (grade[part] ?? []).length > 0 ? (
          <div key={part}>
            <p className="font-medium">{t(part)}</p>
            <ul className="list-disc pl-5 text-muted">
              {(grade[part] ?? []).map((line, index) => (
                <li key={index}>{line}</li>
              ))}
            </ul>
          </div>
        ) : null,
      )}
      {scored ? (
        <p className="num font-semibold">
          {t('total', { score: format.number(aiShownTotal(rubric, grade.total!)), max: format.number(grade.totalMax!) })}
          {grade.cefr ? ` · ${t('cefr', { level: grade.cefr })}` : aiIsIelts(rubric) ? ` · ${t('noCefr')}` : ''}
        </p>
      ) : null}
    </div>
  );
}
