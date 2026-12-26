'use client';

import { useTranslations } from 'next-intl';
import { useRef } from 'react';
import { SparklesIcon } from '@/features/activities/story/icons';
import { isApiError } from '@/shared/api/http';
import { BTN_NAVY, CARD } from '../hub/styles';
import { useAiWriting } from './ai';
import { GemUsed, TurnLine, useAiTurn } from './aiTurn';
import { GemCost } from './GemCost';
import { NoCredit } from './HintPanel';
import { WritingFeedback } from './WritingFeedback';

/**
 * Nút "AI chấm bài" dưới ô viết của bài luyện tập, và kết quả. Chỉ hiện khi api cho (`available`: giáo viên đã cài dạng đề, công tắc của hệ thi bật, phụ huynh cho dùng AI)
 * hoặc khi em đã từng chấm bài này (đã chấm thì xem lại được). Điểm chỉ để tham khảo, không ghi vào tiến độ.
 */
export function WritingGradePanel({ courseId, activityId, text }: { courseId: string; activityId: string; text: string }) {
  const t = useTranslations('student.ai.writing');
  const { state, grade } = useAiWriting(courseId, activityId);
  const turn = useAiTurn();
  // Mã của lượt đang dở: mất mạng rồi bấm lại CÙNG bài thì gửi lại mã cũ, server trả kết quả đã chấm chứ không tính lượt hai lần. Sửa bài hay có phản hồi thì là lượt mới.
  const pending = useRef<{ id: string; text: string } | null>(null);
  const data = state.data;
  // Lượt vừa bấm (kể cả không chấm được) hiện trước; không thì điểm đã chấm gần nhất server giữ.
  const result = grade.data?.result ?? data?.result;
  if (!data || (!data.available && !result)) return null;
  const cost = data.cost ?? 0;
  const spec = { what: 'writing', cost, freeLeft: data.freeLeft ?? 0, balance: data.balance ?? 0 } as const;
  const view = turn.view(spec);
  const noCredit = !view.on && ((data.balance ?? 0) < cost || (grade.isError && isApiError(grade.error, 'AI_CREDIT_INSUFFICIENT')));
  const written = text.trim().length > 0;
  const wasPaid = turn.paid(grade.variables?.acceptedCost, cost);
  const failure = grade.isError && !(noCredit && isApiError(grade.error, 'AI_CREDIT_INSUFFICIENT')) ? turn.failure(grade.error, wasPaid) : null;
  const label = grade.isPending ? t('grading') : t('button');

  function ask() {
    if (pending.current?.text !== text) pending.current = { id: crypto.randomUUID(), text };
    const requestId = pending.current.id;
    void turn.run(spec, (acceptedCost) =>
      grade.mutateAsync(
        { requestId, text, acceptedCost },
        {
          onSuccess: () => (pending.current = null),
          onError: (error) => {
            if (!isApiError(error, 'NETWORK') && !isApiError(error, 'AI_REQUEST_PENDING')) pending.current = null;
          },
        },
      ),
    );
  }
  return (
    <section aria-label={t('title')} className={`flex flex-col gap-3 p-4 ${CARD}`}>
      {data.available ? (
        <>
          <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
            <button
              type="button"
              disabled={!written || grade.isPending || noCredit}
              onClick={ask}
              className={`${BTN_NAVY} h-auto min-h-12 gap-2 rounded-2xl py-2 whitespace-normal disabled:opacity-60`}
            >
              <SparklesIcon size={20} />
              {view.price === null ? label : <GemCost cost={view.price} label={label} />}
            </button>
            <TurnLine view={view} freeDaily={turn.freeDaily} unit="writing" quiet />
          </div>
          <p className="text-sm text-site-text-2">{written ? t('note') : t('writeFirst')}</p>
          {noCredit ? <NoCredit /> : null}
          {failure ? (
            <p role="alert" className="text-sm text-site-red-ink">{failure}</p>
          ) : null}
        </>
      ) : null}
      <div role="status">{result ? <WritingFeedback result={result} paid={grade.data ? wasPaid : false} /> : null}</div>
      {grade.data?.result?.status === 'GRADED' && wasPaid ? <GemUsed cost={grade.variables?.acceptedCost ?? cost} balance={grade.data.balance ?? 0} /> : null}
      {turn.dialog}
    </section>
  );
}
