'use client';

import { useTranslations } from 'next-intl';
import { aiIsIelts, aiShownTotal } from '@/features/activities/writing/aiTasks';
import { CriteriaList } from '../exam/CriteriaList';
import type { AiSpeakingPractice } from './ai';

const REASONS = ['NO_CONTENT', 'WRONG_LANGUAGE', 'COPIED_PROMPT', 'CONTENT_BLOCKED'] as const;
/** Máy nghe chắc tới mức này trở xuống thì chữ được tô mờ (hợp đồng chấm nói mục 4.3). */
const UNSURE = 0.4;

/**
 * Kết quả AI chấm một câu nói tự do: khen trước, rồi điểm từng tiêu chí, bản chữ máy nghe được, chỗ sửa. Luôn ghi là điểm ước lượng của AI; tiêu chí chưa chấm được thì không có tổng.
 *
 * @param paid lượt vừa chấm có dùng Kim cương: chỉ khi đó mới nói hoàn Kim cương cho bài không chấm được.
 */
export function SpeakingFeedback({ result, paid = false }: { result: NonNullable<AiSpeakingPractice['result']>; paid?: boolean }) {
  const t = useTranslations('student.ai.speaking');
  const tWriting = useTranslations('student.ai.writing');
  const tRoom = useTranslations('student.writingRoom.ai');
  if (result.status !== 'GRADED') {
    const reason = REASONS.find((item) => item === result.notRateableReason);
    return (
      <p className="rounded-xl bg-site-paper-2 p-3 text-[15px] text-site-text">
        {reason ? t(`reason.${reason}`) : t('notRateable')} {paid ? tWriting('refunded') : tWriting('notCounted')}
      </p>
    );
  }
  const words = result.words ?? [];
  const corrections = result.corrections ?? [];
  const strengths = result.strengths ?? [];
  const nextSteps = result.nextSteps ?? [];
  const ielts = aiIsIelts(result.rubric);
  const toeic = result.rubric === 'TOEIC_SW';
  const unsure = (confidence: number | undefined) => confidence != null && confidence <= UNSURE;
  return (
    <div data-speaking-result className="flex flex-col gap-3 text-[15px] text-site-text">
      <p className="self-start rounded-xl bg-site-cyan-soft px-3 py-1 font-display text-[13px] font-bold text-site-ink">{t('estimate')}</p>
      {ielts || toeic ? <p className="text-sm text-site-text-2">{tWriting('trial')}</p> : null}
      {result.summary ? <p className="rounded-2xl bg-pill-positive-bg p-3 text-pill-positive-ink">{result.summary}</p> : null}
      {strengths.length > 0 ? (
        <div>
          <p className="font-display font-bold text-site-ink">{tWriting('strengths')}</p>
          <ul className="mt-1 list-disc pl-5">
            {strengths.map((line, index) => (
              <li key={index}>{line}</li>
            ))}
          </ul>
        </div>
      ) : null}
      <CriteriaList
        unscored={t('notAssessed')}
        criteria={(result.criteria ?? []).map((criterion) => ({ code: criterion.code ?? '', max: criterion.max ?? 0, score: criterion.score ?? null, reason: criterion.reason }))}
      />
      {result.total != null && result.totalMax != null ? (
        <p className="flex flex-wrap items-baseline justify-between gap-2 border-t-2 border-site-line pt-2 font-display font-bold text-site-ink">
          <span>
            {ielts ? tWriting('band') : toeic ? tWriting('itemScore') : tRoom('total')}
            {result.cefr ? ` · ${ielts ? result.cefr : tWriting('cefr', { level: result.cefr })}` : ''}
          </span>
          <span className="num text-2xl">{ielts ? aiShownTotal(result.rubric, result.total).toFixed(1) : `${result.total}/${result.totalMax}`}</span>
        </p>
      ) : null}
      {result.transcript ? (
        <div>
          <p className="font-display font-bold text-site-ink">{t('heard')}</p>
          <p lang="en" data-transcript className="mt-1 rounded-2xl border-2 border-site-lift p-3 break-words text-site-ink">
            {words.length === 0
              ? result.transcript
              : words.map((word, index) => (
                  <span key={index}>
                    {index > 0 ? ' ' : ''}
                    <span data-unsure={unsure(word.confidence) || undefined} className={unsure(word.confidence) ? 'text-site-muted underline decoration-dotted opacity-70' : undefined}>
                      {word.text}
                    </span>
                  </span>
                ))}
          </p>
          {words.some((word) => unsure(word.confidence)) ? <p className="mt-1 text-sm text-site-text-2">{t('unsure')}</p> : null}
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
                  <s lang="en" className="text-negative">{correction.original}</s>
                  <span className="block">
                    <span className="text-site-muted">{t('instead')} </span>
                    <strong lang="en" className="text-pill-positive-ink">{correction.suggestion}</strong>
                  </span>
                  <span className="block text-sm text-site-text-2">{correction.explanation}</span>
                </span>
              </li>
            ))}
          </ol>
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
    </div>
  );
}
