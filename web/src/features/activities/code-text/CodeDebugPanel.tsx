'use client';

import { GemUsed, TurnLine, useAiTurn } from '@/features/student/ui/ai/aiTurn';
import { GemCost } from '@/features/student/ui/ai/GemCost';
import { useTranslations } from 'next-intl';
import { isApiError } from '@/shared/api/http';
import { useAiCodeDebug, useAiStatus } from '@/features/student/ui/ai/ai';
import { BTN_NAVY } from '@/features/student/ui/hub/styles';

/**
 * "Nhờ AI tìm lỗi" (B27): sau khi em chạy mã, AI giải thích lỗi và chỉ ra dòng lỗi, KHÔNG đưa lời giải (api chặn câu trả lời lộ lời giải mẫu). Mỗi lượt dùng lượt miễn phí, hết lượt thì dùng Kim cương (`useAiTurn`). Ẩn
 * hẳn khi AI chưa bật cho tính năng này hay phụ huynh không cho dùng. `key={code}` ở nơi dùng: sửa mã thì lời giải thích cũ (về mã cũ) bị bỏ.
 * @param error lỗi lúc chạy của mã em (dòng đầu tiên gặp), 'timeout' khi quá giờ, rỗng khi mã chạy được mà đầu ra chưa khớp
 * @param failedTests test KHÔNG ẨN em đang trượt (mã test và đầu ra thật); api tự tra đầu vào, đầu ra mong đợi và không bao giờ nhận test ẩn
 */
export function CodeDebugPanel({ courseId, activityId, code, error, failedTests }: { courseId: string; activityId: string; code: string; error: string; failedTests: { testId: string; output: string }[] }) {
  const t = useTranslations('student.learn.codeText.debug');
  const status = useAiStatus();
  const debug = useAiCodeDebug(courseId, activityId);
  const turn = useAiTurn();
  // Không biết giá (trạng thái cũ) thì ẩn: không đoán một con số khác với số server sẽ lấy.
  if (!status.data?.codeDebugEnabled || !status.data.parentAllowed || status.data.codeDebugCost === undefined) return null;
  const cost = status.data.codeDebugCost;
  const spec = { what: 'debug', cost } as const;
  const view = turn.view(spec);
  const noCredit = !view.on && ((status.data.balance ?? 0) < cost || (debug.isError && isApiError(debug.error, 'AI_CREDIT_INSUFFICIENT')));
  const result = debug.data;
  const wasPaid = turn.paid(debug.variables?.acceptedCost, cost);
  const failure = debug.isError && !(noCredit && isApiError(debug.error, 'AI_CREDIT_INSUFFICIENT')) ? turn.failure(debug.error, wasPaid) : null;

  function ask() {
    const requestId = crypto.randomUUID();
    void turn.run(spec, (acceptedCost) => debug.mutateAsync({ requestId, code, error: error === 'timeout' ? t('timeoutError') : error.slice(0, 2000), failedTests, acceptedCost }));
  }

  return (
    <section aria-label={t('title')} className="rounded-2xl border-2 border-site-cyan bg-site-cyan-soft p-4">
      <h3 className="font-display text-base font-bold text-site-ink">{t('title')}</h3>
      {result ? (
        <div className="mt-2 rounded-xl bg-white p-3 text-[15px] text-site-text" role="status">
          {result.line ? <p className="mb-1 font-display font-bold text-site-cyan-ink">{t('line', { n: result.line })}</p> : null}
          <p className="whitespace-pre-wrap">{result.explanation}</p>
        </div>
      ) : (
        <p className="mt-1 text-[15px] text-site-text-2">{t('text')}</p>
      )}
      {!result && !noCredit ? (
        <button
          type="button"
          disabled={debug.isPending}
          onClick={ask}
          className={`${BTN_NAVY} mt-3 h-auto min-h-11 max-w-full rounded-xl py-2 text-[15px] leading-tight whitespace-normal disabled:opacity-60`}
        >
          {debug.isPending ? t('thinking') : view.price === null ? t('title') : <GemCost label={t('title')} cost={view.price} />}
        </button>
      ) : null}
      {result ? null : <TurnLine view={view} freeDaily={turn.freeDaily} quiet className="mt-2" />}
      {result && wasPaid ? <GemUsed cost={debug.variables?.acceptedCost ?? cost} balance={result.balance ?? 0} className="mt-2" /> : null}
      {noCredit && !result ? <p className="mt-2 text-sm text-site-text-2">{t('noCredit')}</p> : null}
      {failure ? (
        <p role="alert" className="mt-2 text-sm text-site-red-ink">
          {failure}
        </p>
      ) : null}
      {turn.dialog}
    </section>
  );
}
