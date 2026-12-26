'use client';

import { useTranslations } from 'next-intl';
import { useRef } from 'react';
import { isApiError } from '@/shared/api/http';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { BTN_NAVY, CARD } from '../hub/styles';
import { useAiWriting } from './ai';
import { GemCost } from './GemCost';
import { NoCredit } from './HintPanel';
import { WritingFeedback } from './WritingFeedback';

/**
 * Nút "AI chấm bài" dưới ô viết của bài luyện tập, và kết quả. Chỉ hiện khi api cho (`available`: giáo viên đã cài dạng đề, công tắc của hệ thi bật, phụ huynh cho dùng AI)
 * hoặc khi em đã từng chấm bài này (đã trả Kim cương thì xem lại được). Điểm chỉ để tham khảo, không ghi vào tiến độ.
 */
export function WritingGradePanel({ courseId, activityId, text }: { courseId: string; activityId: string; text: string }) {
  const t = useTranslations('student.ai.writing');
  const errorText = useErrorMessage();
  const { state, grade } = useAiWriting(courseId, activityId);
  // Mã của lượt đang dở: mất mạng rồi bấm lại CÙNG bài thì gửi lại mã cũ, server trả kết quả đã chấm chứ không trừ Kim cương lần hai. Sửa bài hay có phản hồi thì là lượt mới.
  const pending = useRef<{ id: string; text: string } | null>(null);
  const data = state.data;
  // Lượt vừa bấm (kể cả không chấm được) hiện trước; không thì điểm đã chấm gần nhất server giữ.
  const result = grade.data?.result ?? data?.result;
  if (!data || (!data.available && !result)) return null;
  const cost = data.cost ?? 0;
  const noCredit = (data.balance ?? 0) < cost || (grade.isError && isApiError(grade.error, 'AI_CREDIT_INSUFFICIENT'));
  const written = text.trim().length > 0;

  function ask() {
    if (pending.current?.text !== text) pending.current = { id: crypto.randomUUID(), text };
    grade.mutate(
      { requestId: pending.current.id, text },
      {
        onSuccess: () => (pending.current = null),
        onError: (error) => {
          if (!isApiError(error, 'NETWORK') && !isApiError(error, 'AI_REQUEST_PENDING')) pending.current = null;
        },
      },
    );
  }
  return (
    <section aria-label={t('title')} className={`flex flex-col gap-3 p-4 ${CARD}`}>
      {data.available ? (
        <>
          <button
            type="button"
            disabled={!written || grade.isPending || noCredit}
            onClick={ask}
            className={`${BTN_NAVY} h-auto min-h-12 gap-2 self-start rounded-2xl py-2 whitespace-normal disabled:opacity-60`}
          >
            {cost > 0 ? <GemCost cost={cost} label={grade.isPending ? t('grading') : t('button')} /> : grade.isPending ? t('grading') : t('button')}
          </button>
          <p className="text-sm text-site-text-2">{written ? t('note') : t('writeFirst')}</p>
          {noCredit ? <NoCredit /> : null}
          {grade.isError && !isApiError(grade.error, 'AI_CREDIT_INSUFFICIENT') ? (
            <p role="alert" className="text-sm text-site-red-ink">{errorText(grade.error)}</p>
          ) : null}
        </>
      ) : null}
      <div role="status">{result ? <WritingFeedback result={result} /> : null}</div>
    </section>
  );
}
