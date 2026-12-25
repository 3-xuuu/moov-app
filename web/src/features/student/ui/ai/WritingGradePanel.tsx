'use client';

import { useTranslations } from 'next-intl';
import { useRef } from 'react';
import { isApiError } from '@/shared/api/http';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { BTN_NAVY, CARD } from '../hub/styles';
import { useAiWriting, type AiWritingPractice } from './ai';
import { GemCost } from './GemCost';
import { NoCredit } from './HintPanel';

const CRITERIA = ['CONTENT', 'COMMUNICATIVE_ACHIEVEMENT', 'ORGANISATION', 'LANGUAGE', 'COMPREHENSIBLE', 'ACCURACY', 'HOLISTIC'] as const;
const REASONS = ['NO_CONTENT', 'WRONG_LANGUAGE', 'COPIED_PROMPT', 'CONTENT_BLOCKED'] as const;

/**
 * Nút "AI chấm bài" dưới ô viết của bài luyện tập, và kết quả. Chỉ hiện khi api cho (`available`: giáo viên đã cài dạng đề Cambridge, công tắc bật, phụ huynh cho dùng AI)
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
      <div role="status">{result ? <Result result={result} /> : null}</div>
    </section>
  );
}

function Result({ result }: { result: NonNullable<AiWritingPractice['result']> }) {
  const t = useTranslations('student.ai.writing');
  if (result.status !== 'GRADED') {
    const reason = REASONS.find((item) => item === result.notRateableReason);
    return <p className="rounded-xl bg-site-paper-2 p-3 text-[15px] text-site-text">{reason ? t(`reason.${reason}`) : t('notRateable')}</p>;
  }
  return (
    <div className="flex flex-col gap-3 border-t-2 border-site-line pt-3 text-[15px] text-site-text">
      {result.total != null && result.totalMax != null ? (
        <p className="num font-display text-xl font-bold text-site-ink">
          {t('total', { score: result.total, max: result.totalMax })}
          {result.cefr ? ` · ${t('cefr', { level: result.cefr })}` : ''}
        </p>
      ) : null}
      {result.summary ? <p>{result.summary}</p> : null}
      <ul className="flex flex-col gap-1.5">
        {(result.criteria ?? []).map((criterion) => {
          const known = CRITERIA.find((item) => item === criterion.code);
          return (
            <li key={criterion.code}>
              <span className="num font-display font-bold text-site-ink">{known ? t(`criterion.${known}`) : criterion.code}: {criterion.score ?? '–'}/{criterion.max}</span> {criterion.reason}
            </li>
          );
        })}
      </ul>
      {(result.corrections ?? []).length > 0 ? (
        <div>
          <p className="font-display font-bold text-site-ink">{t('corrections')}</p>
          <ul className="mt-1 flex flex-col gap-1.5">
            {(result.corrections ?? []).map((correction, index) => (
              <li key={index}>
                <s>{correction.original}</s> → <strong>{correction.suggestion}</strong> <span className="text-site-text-2">{correction.explanation}</span>
              </li>
            ))}
          </ul>
        </div>
      ) : null}
      {(['strengths', 'nextSteps'] as const).map((part) =>
        (result[part] ?? []).length > 0 ? (
          <div key={part}>
            <p className="font-display font-bold text-site-ink">{t(part)}</p>
            <ul className="mt-1 list-disc pl-5">
              {(result[part] ?? []).map((line, index) => (
                <li key={index}>{line}</li>
              ))}
            </ul>
          </div>
        ) : null,
      )}
    </div>
  );
}
