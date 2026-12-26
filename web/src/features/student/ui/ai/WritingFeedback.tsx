'use client';

import { useTranslations } from 'next-intl';
import { aiIsIelts, aiShownTotal } from '@/features/activities/writing/aiTasks';
import { CriteriaList } from '../exam/CriteriaList';
import type { AiWritingPractice } from './ai';

const REASONS = ['NO_CONTENT', 'WRONG_LANGUAGE', 'COPIED_PROMPT', 'CONTENT_BLOCKED'] as const;

/** Kết quả AI chấm bài viết luyện tập (mockup 80, khung 09). Luôn ghi là ước lượng: điểm không vào tiến độ và không phải điểm thi. */
/** @param paid lượt vừa chấm có dùng Kim cương: chỉ khi đó mới nói hoàn Kim cương cho bài không chấm được. */
export function WritingFeedback({ result, paid = false }: { result: NonNullable<AiWritingPractice['result']>; paid?: boolean }) {
  const t = useTranslations('student.ai.writing');
  const tRoom = useTranslations('student.writingRoom.ai');
  if (result.status !== 'GRADED') {
    const reason = REASONS.find((item) => item === result.notRateableReason);
    return (
      <p className="rounded-xl bg-site-paper-2 p-3 text-[15px] text-site-text">
        {reason ? t(`reason.${reason}`) : t('notRateable')} {paid ? t('refunded') : t('notCounted')}
      </p>
    );
  }
  const corrections = result.corrections ?? [];
  const strengths = result.strengths ?? [];
  const nextSteps = result.nextSteps ?? [];
  // IELTS là band một Task, TOEIC là điểm của một câu (không quy ra 0 đến 200). Máy chấm hai hệ này chưa qua nghiệm thu nên nói rõ cho em.
  const ielts = aiIsIelts(result.rubric);
  const toeic = result.rubric === 'TOEIC_SW';
  return (
    <div className="flex flex-col gap-3 border-t-2 border-site-line pt-3 text-[15px] text-site-text">
      <p className="self-start rounded-xl bg-site-cyan-soft px-3 py-1 font-display text-[13px] font-bold text-site-ink">{tRoom('estimate')}</p>
      {ielts || toeic ? <p className="text-sm text-site-text-2">{t('trial')}</p> : null}
      {result.summary ? <p className="rounded-2xl bg-pill-positive-bg p-3 text-pill-positive-ink">{result.summary}</p> : null}
      <CriteriaList
        criteria={(result.criteria ?? []).map((criterion) => ({ code: criterion.code ?? '', max: criterion.max ?? 0, score: criterion.score ?? null, reason: criterion.reason }))}
      />
      {result.total != null && result.totalMax != null ? (
        <p className="flex flex-wrap items-baseline justify-between gap-2 border-t-2 border-site-line pt-2 font-display font-bold text-site-ink">
          <span>
            {ielts ? t('band') : toeic ? t('itemScore') : tRoom('total')}
            {result.cefr ? ` · ${ielts ? result.cefr : t('cefr', { level: result.cefr })}` : ''}
          </span>
          <span className="num text-2xl">
            {ielts ? aiShownTotal(result.rubric, result.total).toFixed(1) : `${result.total}/${result.totalMax}`}
          </span>
        </p>
      ) : null}
      {strengths.length > 0 ? (
        <div>
          <p className="font-display font-bold text-site-ink">{t('strengths')}</p>
          <ul className="mt-1 list-disc pl-5">
            {strengths.map((line, index) => (
              <li key={index}>{line}</li>
            ))}
          </ul>
        </div>
      ) : null}
      {nextSteps.length > 0 ? (
        <div className="rounded-2xl bg-site-reward-soft p-3">
          <p className="font-display font-bold text-site-orange-ink">{tRoom('tryNext')}</p>
          <ul className="mt-1 list-disc pl-5">
            {nextSteps.map((line, index) => (
              <li key={index}>{line}</li>
            ))}
          </ul>
        </div>
      ) : null}
      {corrections.length > 0 ? (
        <div>
          <p className="font-display font-bold text-site-ink">{tRoom('corrections', { n: corrections.length })}</p>
          <ol className="mt-2 flex flex-col gap-2">
            {corrections.map((correction, index) => (
              <li key={index} className="flex gap-3 rounded-2xl border-2 border-site-lift p-3">
                <span aria-hidden="true" className="num grid size-7 shrink-0 place-items-center rounded-full bg-site-navy font-display text-sm font-bold text-white">
                  {index + 1}
                </span>
                <span className="min-w-0 break-words">
                  <s className="text-negative">{correction.original}</s>
                  <span className="block">
                    <span className="text-site-muted">{tRoom('instead')} </span>
                    <strong className="text-pill-positive-ink">{correction.suggestion}</strong>
                  </span>
                  <span className="block text-sm text-site-text-2">{correction.explanation}</span>
                </span>
              </li>
            ))}
          </ol>
        </div>
      ) : null}
    </div>
  );
}
