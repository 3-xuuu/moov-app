'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import { useState } from 'react';
import { isApiError } from '@/shared/api/http';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { BTN_NAVY } from '../hub/styles';
import { useAiCredit, useAiHint, useAiHints, useAiStatus, useCreatePayLink } from './ai';

/**
 * Gợi ý từ Moov AI (Figma V2-08, V3-09): hiện sau khi em làm SAI một bài trắc nghiệm, điền chỗ trống hay nhập số mà giáo viên bật gợi ý
 * (`hintAvailable`). Mỗi gợi ý trừ AI Credit; gợi ý đi từng bậc (nhẹ trước, rõ dần), không bao giờ nói thẳng đáp án (api kiểm). Ẩn hẳn khi AI
 * chưa bật hay phụ huynh không cho dùng. Hết AI Credit thì em nhờ bố mẹ nạp bằng một link.
 */
export function HintPanel({ courseId, activityId }: { courseId: string; activityId: string }) {
  const t = useTranslations('student.ai');
  const status = useAiStatus();
  const errorText = useErrorMessage();
  const hint = useAiHint(courseId, activityId);
  const available = !!status.data?.hintEnabled && !!status.data.parentAllowed;
  const given = useAiHints(courseId, activityId, available);

  if (!status.data || !available) return null;
  // Chờ gợi ý đã nhận từ server: xin bước 1 khi server đã giao bước 1 sẽ bị từ chối.
  if (given.isPending) return null;
  // Không tải được gợi ý đã nhận thì không cho xin tiếp: bước 1 mặc định sẽ bị server từ chối nếu em đã có gợi ý.
  if (given.isError) {
    return (
      <section aria-label={t('hint.title')} className="rounded-2xl border-2 border-site-cyan bg-site-cyan-soft p-4">
        <p role="alert" className="text-[15px] text-site-red-ink">{errorText(given.error)}</p>
        <button type="button" onClick={() => void given.refetch()} className={`${BTN_NAVY} mt-3 h-11 rounded-xl text-[15px]`}>
          {t('hint.retry')}
        </button>
      </section>
    );
  }
  const hints = given.data?.hints ?? [];
  const cost = status.data.hintCost ?? 1;
  const balance = status.data.balance ?? 0;
  const max = status.data.hintMaxSteps ?? 1;
  const done = hints.length >= max;
  const noCredit = balance < cost || (hint.isError && isApiError(hint.error, 'AI_CREDIT_INSUFFICIENT'));

  function ask() {
    // Danh sách gợi ý là của server: useAiHint làm mới nó sau khi xong (onSettled).
    hint.mutate({ step: hints.length + 1, requestId: crypto.randomUUID() });
  }

  return (
    <section aria-label={t('hint.title')} className="rounded-2xl border-2 border-site-cyan bg-site-cyan-soft p-4">
      <div className="flex items-end gap-3">
        <div className="min-w-0 flex-1">
          <h3 className="font-display text-base font-bold text-site-ink">{t('hint.title')}</h3>
          {hints.length > 0 ? (
            <ol className="mt-2 grid gap-2">
              {hints.map((text, index) => (
                <li key={`${index}-${text.slice(0, 24)}`} className="rounded-xl bg-white p-3 text-[15px] text-site-text">
                  <span className="mr-1.5 font-display font-bold text-site-cyan-ink">{t('hint.step', { n: index + 1 })}</span>
                  {text}
                </li>
              ))}
            </ol>
          ) : (
            <p className="mt-1 text-[15px] text-site-text-2">{t('hint.text')}</p>
          )}
          {!done && !noCredit ? (
            <button type="button" disabled={hint.isPending} onClick={ask} className={`${BTN_NAVY} mt-3 h-auto min-h-11 max-w-full rounded-xl py-2 text-[15px] leading-tight whitespace-normal disabled:opacity-60`}>
              {hints.length === 0 ? t('hint.ask', { cost }) : t('hint.more', { cost })}
            </button>
          ) : null}
          {noCredit && !done ? <NoCredit /> : null}
          {hint.isError && !isApiError(hint.error, 'AI_CREDIT_INSUFFICIENT') ? (
            <p role="alert" className="mt-2 text-sm text-site-red-ink">
              {errorText(hint.error)}
            </p>
          ) : null}
        </div>
        {/* Robot ở góc phải khung (Figma V3-09). Ảnh gốc khổ dọc: đặt chiều cao, để chiều rộng theo tỉ lệ (ép vào ô vuông thì méo). */}
        <img src="/site/mascot-hint.webp" alt="" width={64} height={115} className="-mt-8 -mb-1 h-[104px] w-auto max-w-none shrink-0 self-end object-contain sm:h-[120px]" />
      </div>
    </section>
  );
}

/**
 * Hết AI Credit (V2-09): em không tự nạp được (tiền là của bố mẹ). Nút tạo link trả tiền cho gói nhỏ nhất rồi cho em sao chép gửi bố mẹ;
 * nếu phụ huynh có email thì api gửi luôn.
 */
export function NoCredit() {
  const t = useTranslations('student.ai');
  const errorText = useErrorMessage();
  const credit = useAiCredit();
  const create = useCreatePayLink();
  const [copied, setCopied] = useState(false);
  const pack = [...(credit.data?.packs ?? [])].sort((a, b) => (a.credits ?? 0) - (b.credits ?? 0))[0];

  return (
    <div className="mt-3 rounded-xl bg-white p-3">
      <p className="font-display font-bold text-site-ink">{t('noCredit.title')}</p>
      <p className="mt-0.5 text-[15px] text-site-text-2">{t('noCredit.text')}</p>
      {create.data?.url ? (
        <div className="mt-3 grid gap-2">
          {create.data.emailed ? <p className="text-sm text-site-green">{t('noCredit.emailed')}</p> : null}
          <input readOnly value={create.data.url} aria-label={t('noCredit.link')} onFocus={(event) => event.currentTarget.select()} className="h-11 w-full rounded-xl border-2 border-site-lift bg-site-paper-2 px-3 text-sm text-site-ink" />
          <button
            type="button"
            onClick={() => {
              void navigator.clipboard?.writeText(create.data?.url ?? '').then(() => setCopied(true), () => setCopied(false));
            }}
            className={`${BTN_NAVY} h-11 rounded-xl text-[15px]`}
          >
            {copied ? t('noCredit.copied') : t('noCredit.copy')}
          </button>
        </div>
      ) : (
        <button type="button" disabled={!pack?.credits || create.isPending} onClick={() => (pack?.credits ? create.mutate(pack.credits) : undefined)} className={`${BTN_NAVY} mt-3 h-11 rounded-xl text-[15px] disabled:opacity-60`}>
          {t('noCredit.ask')}
        </button>
      )}
      {create.isError ? (
        <p role="alert" className="mt-2 text-sm text-site-red-ink">
          {errorText(create.error)}
        </p>
      ) : null}
    </div>
  );
}
