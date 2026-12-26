'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { keepPreviousData, useMutation, useQuery } from '@tanstack/react-query';
import { useFormatter, useLocale, useTranslations } from 'next-intl';
import { useEffect, useRef, useState } from 'react';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { orderMoney } from '@/features/payments/money';
import { useAiCredit } from '../ai/ai';
import { PARENT_KEY } from './keys';
import { useLockedWatcher } from './parent';
import { BTN_ORANGE, CARD, FOCUS } from './styles';

type LogPage = components['schemas']['PageResponseAiLogEntry'];
type LedgerPage = components['schemas']['PageResponseAiLedgerEntry'];
type Created = components['schemas']['AiOrderCreated'];

const PAGE = 10;

type Provider = 'VNPAY' | 'PAYPAL';

/**
 * AI Credit và nhật ký AI của con (Figma V4-04), trong khu phụ huynh: số dư, các gói mua (thanh toán qua cổng, tiền là của bố mẹ), sổ nạp
 * và dùng, và nhật ký các lần con dùng AI (chỉ tóm tắt "con hỏi gì", không có giọng nói hay nội dung chi tiết). Cần đã mở khoá PIN.
 */
export function ParentAi() {
  return (
    <>
      <Credit />
      <AiLog />
      <Ledger />
    </>
  );
}

function Credit() {
  const t = useTranslations('student.parent.ai');
  const format = useFormatter();
  const locale = useLocale();
  const errorText = useErrorMessage();
  const credit = useAiCredit();
  // Một mã yêu cầu cho mỗi gói: bấm lại (mạng lỗi, bấm đúp) thì cùng đơn; đổi gói thì mã mới.
  const request = useRef<{ credits: number; provider: Provider; id: string } | null>(null);
  const [choice, setChoice] = useState<Provider | null>(null);
  const [leaving, setLeaving] = useState(false);
  const buy = useMutation({
    mutationFn: ({ credits, provider }: { credits: number; provider: Provider }) => {
      if (request.current?.credits !== credits || request.current.provider !== provider) request.current = { credits, provider, id: crypto.randomUUID() };
      return api.post<Created>('/api/student/parent/ai-credit/orders', { credits, provider, requestId: request.current.id, locale });
    },
    onSuccess: (created) => {
      if (created.paymentUrl) {
        setLeaving(true);
        window.location.assign(created.paymentUrl);
      } else {
        // Đơn cũ của mã này đã trả, hết hạn hay bị huỷ nên api không cho link: lần bấm sau dùng mã mới (đơn mới).
        request.current = null;
      }
    },
  });
  // Quay lại bằng nút Back thì trình duyệt có thể khôi phục trang từ bộ nhớ đệm với `leaving` còn bật: mở khoá nút.
  useEffect(() => {
    const restore = (event: PageTransitionEvent) => {
      if (event.persisted) setLeaving(false);
    };
    window.addEventListener('pageshow', restore);
    return () => window.removeEventListener('pageshow', restore);
  }, []);
  const locked = useLockedWatcher(buy.error);
  // Phụ huynh chọn trả VND (VNPAY) hay USD (PayPal); chưa chọn thì theo nước của trung tâm. Chỉ hiện gói đã có giá USD khi chọn USD (api từ chối gói chưa có giá).
  const hasUsd = (credit.data?.packs ?? []).some((pack) => pack.usdCents != null);
  const provider: Provider = choice ?? (credit.data?.currency === 'USD' ? 'PAYPAL' : 'VNPAY');
  const usd = provider === 'PAYPAL';
  const packs = (credit.data?.packs ?? []).filter((pack) => !usd || pack.usdCents != null);

  return (
    <section aria-labelledby="ai-credit-title" className={`p-5 ${CARD}`}>
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h2 id="ai-credit-title" className="font-display text-lg font-bold text-site-ink">
          {t('credit')}
        </h2>
        <p className="num flex items-center gap-1.5 font-display text-xl font-bold text-site-ink">
          <img src="/site/icon-gem.webp" alt="" width={28} height={28} className="size-7" />
          {format.number(credit.data?.balance ?? 0)}
          <span className="text-base font-semibold text-site-text-2">{t('creditUnit')}</span>
        </p>
      </div>
      <p className="mt-1 text-[15px] text-site-text-2">{t('creditText')}</p>
      {hasUsd ? (
        <div role="group" aria-label={t('currency')} className="mt-4 flex gap-2">
          {(['VNPAY', 'PAYPAL'] as const).map((value) => (
            <button
              key={value}
              type="button"
              aria-pressed={provider === value}
              disabled={buy.isPending || leaving}
              onClick={() => setChoice(value)}
              className={`h-11 rounded-xl border-2 px-4 font-display text-[15px] font-bold disabled:opacity-50 ${FOCUS} ${provider === value ? 'border-site-navy bg-site-navy text-white' : 'border-site-lift text-site-navy'}`}
            >
              {t(value === 'PAYPAL' ? 'currencyUsd' : 'currencyVnd')}
            </button>
          ))}
        </div>
      ) : null}
      {credit.isError ? <div className="mt-3"><Notice tone="error">{errorText(credit.error)}</Notice></div> : null}
      {credit.isSuccess && packs.length === 0 ? <p className="mt-4 text-[15px] text-site-text-2">{t('noPacks')}</p> : null}
      <ul className="mt-4 grid grid-cols-1 gap-3 sm:grid-cols-3">
        {packs.map((pack) => (
          <li key={pack.credits} className="flex flex-col gap-2 rounded-2xl border-2 border-site-lift p-4">
            <p className="num font-display text-2xl font-bold text-site-ink">{t('packCredits', { count: pack.credits ?? 0 })}</p>
            <p className="num text-[15px] text-site-text-2">{usd ? format.number((pack.usdCents ?? 0) / 100, { style: 'currency', currency: 'USD' }) : format.number(pack.vnd ?? 0, { style: 'currency', currency: 'VND' })}</p>
            <button type="button" disabled={buy.isPending || leaving || !pack.credits} onClick={() => (pack.credits ? buy.mutate({ credits: pack.credits, provider }) : undefined)} className={`${BTN_ORANGE} mt-auto h-11 rounded-xl text-[15px] disabled:opacity-60`}>
              {t('buy')}
            </button>
          </li>
        ))}
      </ul>
      {buy.isError && !locked ? (
        <p role="alert" className="mt-3 text-sm text-site-red-ink">
          {errorText(buy.error)}
        </p>
      ) : null}
      {buy.isSuccess && !buy.data.paymentUrl ? (
        <p role="alert" className="mt-3 text-sm text-site-red-ink">
          {t('payFailed')}
        </p>
      ) : null}
      <p className="mt-3 text-[13px] text-site-muted">{t('creditNote')}</p>
    </section>
  );
}

function Pager({ page, total, onPage }: { page: number; total: number; onPage: (page: number) => void }) {
  const t = useTranslations('student.parent.ai');
  const pages = Math.max(1, Math.ceil(total / PAGE));
  if (pages <= 1 && page === 0) return null;
  const button = `h-11 rounded-xl border-2 border-site-lift px-4 font-display text-[15px] font-bold text-site-navy disabled:opacity-50 ${FOCUS}`;
  return (
    <nav aria-label={t('pages')} className="mt-3 flex items-center justify-between gap-3">
      <button type="button" disabled={page === 0} onClick={() => onPage(page - 1)} className={button}>
        {t('previous')}
      </button>
      <span className="num font-display text-sm font-bold text-site-text-2">{t('pageOf', { page: page + 1, pages })}</span>
      <button type="button" disabled={page >= pages - 1} onClick={() => onPage(page + 1)} className={button}>
        {t('next')}
      </button>
    </nav>
  );
}

function AiLog() {
  const t = useTranslations('student.parent.ai');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const [page, setPage] = useState(0);
  const log = useQuery({ queryKey: [...PARENT_KEY, 'ai-log', page], queryFn: () => api.get<LogPage>('/api/student/parent/ai-log', { page, size: PAGE }), placeholderData: keepPreviousData });
  const locked = useLockedWatcher(log.error);
  const items = log.data?.items ?? [];
  return (
    <section aria-labelledby="ai-log-title" className={`p-5 ${CARD}`}>
      <h2 id="ai-log-title" className="font-display text-lg font-bold text-site-ink">
        {t('log')}
      </h2>
      <p className="text-[13px] text-site-muted">{t('logHint')}</p>
      {log.isError && !locked ? <div className="mt-3"><Notice tone="error">{errorText(log.error)}</Notice></div> : null}
      {log.data && items.length === 0 ? <p className="mt-3 text-[15px] text-site-text-2">{t('logNone')}</p> : null}
      {items.length > 0 ? (
        <ul className="mt-3 grid grid-cols-1 gap-2">
          {items.map((entry) => (
            <li key={entry.id} className="flex items-center gap-3 rounded-xl bg-site-paper px-3 py-2.5 text-[15px]">
              <span className="min-w-0 flex-1">
                <span className="block truncate font-semibold text-site-ink">
                  {t(`feature.${entry.feature ?? 'HINT'}`)}
                  {entry.summary ? ` · ${entry.summary}` : ''}
                </span>
                <span className="block text-[13px] text-site-muted">
                  {entry.createdAt ? format.dateTime(new Date(entry.createdAt), { dateStyle: 'short', timeStyle: 'short' }) : ''}
                  {entry.status === 'BLOCKED' ? ` · ${t('blocked')}` : entry.status === 'FAILED' || entry.refunded ? ` · ${t(entry.credits ? 'refunded' : 'notCounted')}` : ''}
                </span>
              </span>
              <span className="num shrink-0 font-display font-bold text-site-text-2">{entry.status === 'BLOCKED' || entry.status === 'FAILED' || entry.refunded ? '0' : entry.credits ? `−${entry.credits}` : t('free')}</span>
            </li>
          ))}
        </ul>
      ) : null}
      <Pager page={page} total={log.data?.total ?? 0} onPage={setPage} />
    </section>
  );
}

function Ledger() {
  const t = useTranslations('student.parent.ai');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const [page, setPage] = useState(0);
  const ledger = useQuery({ queryKey: [...PARENT_KEY, 'ai-ledger', page], queryFn: () => api.get<LedgerPage>('/api/student/parent/ai-credit/ledger', { page, size: PAGE }), placeholderData: keepPreviousData });
  const locked = useLockedWatcher(ledger.error);
  const items = ledger.data?.items ?? [];
  // Dòng nạp có số tiền thật đã trả (VND hay USD theo nước thanh toán của trung tâm); dòng khác không có.
  const money = (entry: (typeof items)[number]) => {
    const paid = orderMoney(entry.currency, entry.amountMinor, entry.amountVnd);
    return paid ? format.number(paid.value, { style: 'currency', currency: paid.currency }) : null;
  };
  return (
    <section aria-labelledby="ai-ledger-title" className={`p-5 ${CARD}`}>
      <h2 id="ai-ledger-title" className="font-display text-lg font-bold text-site-ink">
        {t('ledger')}
      </h2>
      {ledger.isError && !locked ? <div className="mt-3"><Notice tone="error">{errorText(ledger.error)}</Notice></div> : null}
      {ledger.data && items.length === 0 ? <p className="mt-3 text-[15px] text-site-text-2">{t('ledgerNone')}</p> : null}
      {items.length > 0 ? (
        <ul className="mt-3 grid grid-cols-1 gap-2">
          {items.map((entry) => (
            <li key={entry.id} className="flex items-center gap-3 rounded-xl bg-site-paper px-3 py-2.5 text-[15px]">
              <span className="min-w-0 flex-1">
                <span className="block font-semibold text-site-ink">{t(`type.${entry.type ?? 'ADJUST'}`)}</span>
                <span className="block text-[13px] text-site-muted">{entry.createdAt ? format.dateTime(new Date(entry.createdAt), { dateStyle: 'short', timeStyle: 'short' }) : ''}</span>
                {entry.centerName ? <span className="block text-[13px] text-site-muted">{t('at', { center: entry.centerName })}</span> : null}
                {entry.type === 'PURCHASE' && money(entry) ? <span className="num block text-[13px] font-semibold text-site-text-2">{t('paid', { amount: money(entry) ?? '' })}</span> : null}
              </span>
              <span className="num shrink-0 text-right font-display font-bold text-site-ink">
                {(entry.delta ?? 0) > 0 ? '+' : ''}
                {entry.delta}
                {entry.legacy ? null : <span className="block text-xs font-semibold text-site-muted">{t('balanceAfter', { count: entry.balanceAfter ?? 0 })}</span>}
              </span>
            </li>
          ))}
        </ul>
      ) : null}
      <Pager page={page} total={ledger.data?.total ?? 0} onPage={setPage} />
    </section>
  );
}
