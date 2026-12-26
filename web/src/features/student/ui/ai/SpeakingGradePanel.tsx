'use client';

import { useIsMutating } from '@tanstack/react-query';
import { useTranslations } from 'next-intl';
import { SparklesIcon } from '@/features/activities/story/icons';
import { useSpeakingSession, type TalkTake } from '@/features/activities/talk/session';
import { isApiError } from '@/shared/api/http';
import { BTN_NAVY } from '../hub/styles';
import { speakingGradeKey, useAiSpeaking } from './ai';
import { GemUsed, TurnLine, useAiTurn } from './aiTurn';
import { GemCost } from './GemCost';
import { NoCredit } from './HintPanel';
import { SpeakingFeedback } from './SpeakingFeedback';

/**
 * Nút "AI chấm bài nói" sau khi em nói xong một câu tự do, và kết quả. Chỉ hiện khi api cho (`available`) hoặc khi em đã từng được chấm câu này. Bản ghi chỉ được gửi khi em bấm nút.
 * Mỗi bản ghi chấm một lần; nói lại thì được chấm lại. Không có bản ghi (`take` trống, vừa tải lại trang) thì chỉ xem lại kết quả cũ. Điểm không ghi vào tiến độ.
 */
export function SpeakingGradePanel({ activityId, take, maxSeconds, className = '' }: { activityId: string; take?: TalkTake; maxSeconds: number; className?: string }) {
  const t = useTranslations('student.ai.speaking');
  const session = useSpeakingSession();
  const { state, grade } = useAiSpeaking(session?.courseId ?? '', activityId, !!session);
  const busy = useIsMutating({ mutationKey: speakingGradeKey(activityId) }) > 0;
  const turn = useAiTurn();
  const data = state.data;
  // Lượt vừa bấm (kể cả không chấm được) hiện trước; không thì điểm đã chấm gần nhất server giữ.
  const result = grade.data?.result ?? data?.result;
  if (!session || !data || (!data.available && !result)) return null;
  const cost = data.cost ?? 0;
  const spec = { what: 'speaking', cost, freeLeft: data.freeLeft ?? 0, balance: data.balance ?? 0 } as const;
  const view = turn.view(spec);
  const noCredit = !view.on && ((data.balance ?? 0) < cost || (grade.isError && isApiError(grade.error, 'AI_CREDIT_INSUFFICIENT')));
  const done = !!take && session.graded[activityId] === take.url;
  const older = !!take && !done && result?.status === 'GRADED';
  const canAsk = !!data.available && !!take && !done;
  const wasPaid = turn.paid(grade.variables?.acceptedCost, cost);
  const failure = grade.isError && !(noCredit && isApiError(grade.error, 'AI_CREDIT_INSUFFICIENT')) ? turn.failure(grade.error, wasPaid) : null;
  const label = busy ? t('grading') : t('button');
  if (!canAsk && !result) return null;

  function ask() {
    if (!take || !session) return;
    const { blob, url } = take;
    const requestId = session.gradeRequest(activityId, url);
    const recording = { blob, durationMs: Math.min(take.durationMs, maxSeconds * 1000) };
    void turn.run(spec, async (acceptedCost) => {
      try {
        const graded = await grade.mutateAsync({ requestId, recording, acceptedCost });
        session.settleGrade(activityId, graded.result?.status === 'GRADED' ? url : null);
      } catch (error) {
        if (!isApiError(error, 'NETWORK') && !isApiError(error, 'AI_REQUEST_PENDING')) session.settleGrade(activityId, null);
        throw error;
      }
    });
  }

  return (
    <section aria-label={t('title')} className={`flex flex-col gap-3 rounded-2xl border-2 border-site-lift p-4 ${className}`}>
      {canAsk ? (
        <>
          <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
            <button type="button" disabled={busy || noCredit} aria-busy={busy} onClick={ask} className={`${BTN_NAVY} h-auto min-h-12 gap-2 rounded-2xl py-2 whitespace-normal disabled:opacity-60`}>
              <SparklesIcon size={20} />
              {view.price === null ? label : <GemCost cost={view.price} label={label} />}
            </button>
            <TurnLine view={view} freeDaily={turn.freeDaily} unit="speaking" quiet />
          </div>
          <p role="status" className="text-sm text-site-text-2">
            {busy ? t('wait') : t('note')}
          </p>
          {noCredit ? <NoCredit /> : null}
          {failure ? (
            <p role="alert" className="text-sm text-site-red-ink">
              {failure}
            </p>
          ) : null}
        </>
      ) : null}
      <div role="status" className="flex flex-col gap-2">
        {older ? <p className="text-sm font-semibold text-site-text-2">{t('older')}</p> : null}
        {result ? <SpeakingFeedback result={result} paid={grade.data ? wasPaid : false} /> : null}
      </div>
      {grade.data?.result?.status === 'GRADED' && wasPaid ? <GemUsed cost={grade.variables?.acceptedCost ?? cost} balance={grade.data.balance ?? 0} /> : null}
      {turn.dialog}
    </section>
  );
}
