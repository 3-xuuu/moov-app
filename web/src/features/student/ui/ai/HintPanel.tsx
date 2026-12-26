'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { useTranslations } from 'next-intl';
import { useQueryClient } from '@tanstack/react-query';
import { useEffect, useState } from 'react';
import { BulbIcon } from '@/features/activities/story/guideIcons';
import { isApiError } from '@/shared/api/http';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { BTN_NAVY } from '../hub/styles';
import { GemUsed, TurnLine, useAiTurn } from './aiTurn';
import { AskParents } from './AskParents';
import { useAiHint, useAiHints, useAiStatus } from './ai';
import { GemCost } from './GemCost';

/**
 * Gợi ý từ Moov AI (Figma V2-08, V3-09): ẩn sau nút bóng đèn (`HintToggle`), xin được ngay từ đầu ở bài trắc nghiệm, điền chỗ trống hay nhập số mà giáo viên bật gợi ý
 * (`hintAvailable`; em xin được cả khi chưa nộp), và `reveal` cuộn khung vào tầm nhìn khi nó hiện sau câu sai. Mỗi gợi ý dùng một lượt miễn phí, hết lượt thì dùng Kim cương (`useAiTurn`); gợi ý đi từng bậc (nhẹ trước, rõ dần), không bao giờ nói thẳng đáp án (api kiểm). Ẩn hẳn khi AI
 * chưa bật hay phụ huynh không cho dùng. Hết Kim cương thì em nhờ bố mẹ nạp bằng một link.
 *
 * Giao diện theo Figma V3-09: đầu thẻ xanh navy có robot, mỗi bậc là một thẻ (đã mở: trắng, bậc mới nhất: tím nhạt; chưa mở: xám có ổ khoá), dòng "không đưa đáp án",
 * dòng số lượt còn hay Kim cương đã dùng, nút "Gợi ý tiếp" kèm vòng đếm ngược thời gian chờ giữa hai lượt AI (`cooldownSeconds` của api; api vẫn là bên chặn, nút chỉ báo trước).
 */
export function HintPanel({ courseId, activityId, reveal = true, readOnly = false }: { courseId: string; activityId: string; reveal?: boolean; readOnly?: boolean }) {
  const t = useTranslations('student.ai');
  const status = useAiStatus();
  const errorText = useErrorMessage();
  const hint = useAiHint(courseId, activityId);
  const turn = useAiTurn();
  const available = !!status.data?.hintEnabled && !!status.data.parentAllowed;
  const given = useAiHints(courseId, activityId, available);
  const cooldown = status.data?.cooldownSeconds ?? 0;
  const queryClient = useQueryClient();
  // Mốc hết thời gian chờ giữ ở cache (ngoài khung): làm lại bài rồi sai tiếp thì khung mới vẫn biết em còn phải đợi.
  const [until, setUntil] = useState(() => queryClient.getQueryData<number>(COOLDOWN_KEY) ?? 0);
  const [left, setLeft] = useState(() => Math.max(0, Math.ceil((until - Date.now()) / 1000)));
  // Đếm ngược chạy bằng đồng hồ thật (không đếm nhịp): tab nền bị làm chậm cũng không lệch. Hết giờ thì dừng hẳn, không dựng lại khung mỗi 250ms.
  useEffect(() => {
    const remaining = () => Math.max(0, Math.ceil((until - Date.now()) / 1000));
    const first = remaining();
    // eslint-disable-next-line react-hooks/set-state-in-effect -- đồng bộ số giây với mốc mới ngay lúc mốc đổi, không đợi nhịp đầu
    setLeft(first);
    if (first === 0) return;
    const id = window.setInterval(() => {
      const next = remaining();
      setLeft(next);
      if (next === 0) window.clearInterval(id);
    }, 250);
    return () => window.clearInterval(id);
  }, [until]);

  if (!status.data || !available) return null;
  // Chờ gợi ý đã nhận từ server: xin bước 1 khi server đã giao bước 1 sẽ bị từ chối.
  // Em đã bấm mở khung nên phải nói đang chờ gì, không để khung trống (mất mạng thì truy vấn bị tạm dừng, `isPending` mãi).
  if (given.isPending) {
    return (
      <section aria-label={t('hint.title')} className={SHELL}>
        <p role="status" className="p-4 text-[15px] text-site-text-2">
          {given.fetchStatus === 'paused' ? t('hint.offline') : t('hint.loading')}
        </p>
      </section>
    );
  }
  // Không tải được gợi ý đã nhận thì không cho xin tiếp: bước 1 mặc định sẽ bị server từ chối nếu em đã có gợi ý.
  if (given.isError) {
    return (
      <section aria-label={t('hint.title')} className={SHELL}>
        <div className="p-4">
          <p role="alert" className="text-[15px] text-site-red-ink">{errorText(given.error)}</p>
          <button type="button" onClick={() => void given.refetch()} className={`${BTN_NAVY} mt-3 h-11 rounded-xl text-[15px]`}>
            {t('hint.retry')}
          </button>
        </div>
      </section>
    );
  }
  const hints = given.data?.hints ?? [];
  const cost = status.data.hintCost ?? 1;
  const balance = status.data.balance ?? 0;
  const max = Math.max(status.data.hintMaxSteps ?? 1, hints.length);
  const done = hints.length >= max;
  const spec = { what: 'hint', cost } as const;
  const view = turn.view(spec);
  // Công tắc lượt miễn phí bật thì nút luôn bấm được: hết Kim cương đã có hộp hỏi.
  const noCredit = !view.on && (balance < cost || (hint.isError && isApiError(hint.error, 'AI_CREDIT_INSUFFICIENT')));
  const waiting = left > 0;
  // Lượt vừa xin có dùng Kim cương không: để ghi "Đã dùng…" và chọn câu báo lỗi.
  const wasPaid = turn.paid(hint.variables?.acceptedCost, cost);
  const failure = hint.isError && !(noCredit && isApiError(hint.error, 'AI_CREDIT_INSUFFICIENT')) && !isApiError(hint.error, 'AI_COOLDOWN') ? turn.failure(hint.error, wasPaid) : null;

  function ask() {
    const step = hints.length + 1;
    const requestId = crypto.randomUUID();
    void turn.run(spec, (acceptedCost) => {
      // Server tính thời gian chờ từ lúc nhận lượt, nên tính từ lúc gửi, không từ lúc có phản hồi. Xong (hay báo "đợi một chút") thì bắt đầu đếm ngược.
      const sent = Date.now();
      const startCooldown = () => {
        const end = sent + cooldown * 1000;
        queryClient.setQueryData(COOLDOWN_KEY, end);
        setUntil(end);
      };
      return hint.mutateAsync({ step, requestId, acceptedCost }, { onSuccess: startCooldown, onError: (error) => (isApiError(error, 'AI_COOLDOWN') ? startCooldown() : undefined) });
    });
  }

  const nextLabel = hints.length === 0 ? t('hint.ask') : t('hint.more');
  const canAsk = !done && !noCredit;

  return (
    <section ref={reveal ? revealOnce : undefined} aria-label={t('hint.title')} className={`${SHELL} scroll-mb-[calc(var(--action-bar,140px)+1rem)]`}>
      <header className="relative min-h-[88px] rounded-t-[20px] bg-gradient-to-b from-site-navy to-site-navy-deep px-5 pt-4 pb-4 pr-28 text-white">
        <p className="text-[11px] font-bold tracking-[0.16em] text-site-cyan uppercase">{t('hint.brand')}</p>
        <h3 className="mt-0.5 font-display text-2xl leading-tight font-bold">{t('hint.heading')}</h3>
        {/* Robot ở góc phải khung (Figma V3-09), nhô lên khỏi mép thẻ. Ảnh gốc khổ dọc: đặt chiều cao, để chiều rộng theo tỉ lệ (ép vào ô vuông thì méo). */}
        <img src="/site/mascot-hint.webp" alt="" width={64} height={115} className="absolute -top-5 right-3 h-[112px] w-auto max-w-none object-contain" />
      </header>

      <div className="flex flex-col gap-3 p-4">
        <ol className="flex flex-col gap-2.5">
          {Array.from({ length: max }, (_, index) => {
            const text = hints[index];
            if (text == null) return readOnly ? null : <LockedStep key={index} n={index + 1} />;
            const latest = index === hints.length - 1;
            return (
              <li key={`${index}-${text.slice(0, 24)}`} className={`flex gap-3 rounded-2xl border-2 p-3.5 ${latest ? 'border-site-violet-edge bg-site-violet-soft' : 'border-site-line bg-white'}`}>
                <span aria-hidden="true" className="flex size-7 shrink-0 items-center justify-center rounded-full bg-site-navy font-display text-sm font-bold text-white">
                  {index + 1}
                </span>
                <div className="min-w-0">
                  <p className="font-display text-[15px] font-bold text-site-ink">{t('hint.step', { n: index + 1 })}</p>
                  <p className="mt-0.5 text-[15px] text-site-text">{text}</p>
                </div>
              </li>
            );
          })}
        </ol>

        {readOnly ? null : (
          <>
            {hints.length === 0 ? <p className="text-[15px] text-site-text-2">{t('hint.text')}</p> : null}

            <p className="flex items-center gap-2 text-sm text-site-cyan-ink">
              <ShieldIcon />
              {t('hint.noAnswer')}
            </p>
            {hint.isSuccess && wasPaid ? (
              <GemUsed cost={hint.variables.acceptedCost ?? cost} balance={hint.data.balance ?? balance} />
            ) : view.on ? null : (
              <p className="text-sm text-site-text-2">{t('hint.perHint', { cost, balance })}</p>
            )}

            {canAsk ? (
              <div className="flex items-center gap-3">
                <button
                  type="button"
                  disabled={hint.isPending || waiting}
                  onClick={ask}
                  className={`${BTN_NAVY} h-auto min-h-12 min-w-0 flex-1 gap-2 rounded-2xl py-2 leading-tight whitespace-normal disabled:bg-site-line-2 disabled:text-site-text-2 disabled:shadow-[0_4px_0_var(--site-line)] disabled:opacity-100`}
                >
                  <BulbIcon />
                  {view.price === null ? nextLabel : <GemCost label={nextLabel} cost={view.price} />}
                </button>
                {waiting ? <CooldownRing left={left} total={cooldown} /> : null}
              </div>
            ) : null}
            {done ? null : <TurnLine view={view} freeDaily={turn.freeDaily} quiet className="justify-center" />}
            {noCredit && !done ? <NoCredit /> : null}
            {done ? <p className="text-sm font-medium text-site-text-2">{t('hint.allUsed')}</p> : null}
            {failure ? (
              <p role="alert" className="text-sm text-site-red-ink">
                {failure}
              </p>
            ) : null}
            {hint.isError && isApiError(hint.error, 'AI_COOLDOWN') ? (
              <p role="status" className="text-sm text-site-text-2">
                {errorText(hint.error)}
              </p>
            ) : null}
          </>
        )}
      </div>
      {turn.dialog}
    </section>
  );
}

/** Khoá cache của mốc hết thời gian chờ giữa hai lượt AI (số mili giây): sống lâu hơn từng khung gợi ý. */
const COOLDOWN_KEY = ['student', 'ai-hint-cooldown'];

/**
 * Khung gợi ý nằm ở cột bên hay dưới thẻ câu hỏi, có thể ngoài màn hình (điện thoại) hay bị thanh nút cố định che: khi nó hiện sau câu sai thì cuộn vừa tới.
 * `scroll-mb` ở khung chừa chỗ cho thanh nút. Chỉ một lần mỗi lần khung hiện; không cướp focus.
 */
function revealOnce(node: HTMLElement | null) {
  if (!node) return;
  const calm = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  node.scrollIntoView({ block: 'nearest', behavior: calm ? 'auto' : 'smooth' });
}

/** Khung thẻ: trắng, viền và gờ dưới như `CARD` của kit; robot nhô lên khỏi mép nên không cắt phần tràn. */
const SHELL = 'relative mt-6 rounded-3xl border-2 border-site-line-2 bg-white shadow-[0_4px_0_var(--site-line-2)]';

/** Bậc chưa mở: xám, ổ khoá, báo khi nào mở. */
function LockedStep({ n }: { n: number }) {
  const t = useTranslations('student.ai');
  return (
    <li className="flex gap-3 rounded-2xl border-2 border-site-line bg-site-paper-2 p-3.5 text-site-text-2">
      <span aria-hidden="true" className="flex size-7 shrink-0 items-center justify-center rounded-full bg-site-line-2 text-white">
        <LockIcon />
      </span>
      <div className="min-w-0">
        <p className="font-display text-[15px] font-bold">{t('hint.locked', { n })}</p>
        <p className="mt-0.5 text-sm">{t('hint.lockedText')}</p>
      </div>
    </li>
  );
}

/** Vòng đếm ngược thời gian chờ giữa hai lượt AI (Figma: "24s"). Chữ là thông tin duy nhất cho trình đọc màn hình; vòng chỉ để nhìn. */
function CooldownRing({ left, total }: { left: number; total: number }) {
  const t = useTranslations('student.ai');
  const radius = 17;
  const length = 2 * Math.PI * radius;
  const offset = length * (1 - Math.min(1, left / Math.max(total, 1)));
  return (
    <span role="timer" aria-label={t('hint.wait', { n: left })} className="relative flex size-11 shrink-0 items-center justify-center">
      <svg aria-hidden="true" viewBox="0 0 44 44" className="absolute inset-0 -rotate-90">
        <circle cx="22" cy="22" r={radius} fill="none" strokeWidth="4" className="stroke-site-line" />
        <circle cx="22" cy="22" r={radius} fill="none" strokeWidth="4" strokeLinecap="round" strokeDasharray={length} strokeDashoffset={offset} className="stroke-site-navy transition-[stroke-dashoffset] duration-300 motion-reduce:transition-none" />
      </svg>
      <span aria-hidden="true" className="relative text-[11px] font-bold tabular-nums text-site-navy">
        {left}s
      </span>
    </span>
  );
}

function LockIcon() {
  return (
    <svg width="14" height="14" viewBox="0 0 16 16" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
      <rect x="3.5" y="7" width="9" height="6.5" rx="1.5" />
      <path d="M5.5 7V5a2.5 2.5 0 0 1 5 0v2" />
    </svg>
  );
}

function ShieldIcon() {
  return (
    <svg width="16" height="16" viewBox="0 0 16 16" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" className="shrink-0">
      <path d="M8 1.8 3 3.6v4c0 3 2.1 5 5 6.6 2.9-1.6 5-3.6 5-6.6v-4L8 1.8Z" />
      <path d="m5.8 8 1.5 1.5 3-3" />
    </svg>
  );
}

/**
 * Hết Kim cương (V2-09): em không tự nạp được (tiền là của bố mẹ), nên "Xin bố mẹ" ({@link AskParents}): gửi qua Zalo (chia sẻ của máy), hiện mã QR, hoặc sao chép link.
 */
export function NoCredit() {
  const t = useTranslations('student.ai');
  return (
    <div className="mt-3 rounded-xl bg-white p-3">
      <p className="font-display font-bold text-site-ink">{t('noCredit.title')}</p>
      <p className="mt-0.5 text-[15px] text-site-text-2">{t('noCredit.text')}</p>
      <AskParents />
    </div>
  );
}
