'use client';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useLocale, useTranslations } from 'next-intl';
import { useEffect, useId, useRef, useState, type FormEvent } from 'react';
import { InvoiceSection, InvoiceStatusBlock, useInvoiceErrorText } from '@/features/invoice/ui/BuyerInvoice';
import { useInvoiceDraft, type InvoiceOptions, type InvoiceSummary } from '@/features/invoice/useInvoiceDraft';
import { rememberOrder } from '@/features/promo/earlierOrder';
import { EarlierOrderNotice } from '@/features/promo/ui/EarlierOrderNotice';
import { DiscountLines, PromoField, usePromoErrorText } from '@/features/promo/ui/PromoField';
import { useMinorMoney, usePromo, type PromoQuote } from '@/features/promo/usePromo';
import { api, ApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { orderMoney } from '@/features/payments/money';
import { useAiCredit } from '../ai/ai';
import { useStudentMe } from '../useStudentMe';
import { PARENT_KEY } from './keys';
import { useLockedWatcher } from './parent';
import { BTN_ORANGE, CARD, FOCUS } from './styles';

type LogPage = components['schemas']['PageResponseAiLogEntry'];
type LedgerPage = components['schemas']['PageResponseAiLedgerEntry'];
type Created = components['schemas']['AiOrderCreated'];
type OrderPage = components['schemas']['PageResponseAiOrder'];
type Order = components['schemas']['AiOrder'];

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
      <Orders />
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
  const studentId = useStudentMe().data?.student?.id ?? '';
  // Một mã yêu cầu cho mỗi nội dung đơn (gói, cách trả, mã giảm giá, thông tin hoá đơn): bấm lại (mạng lỗi, bấm đúp) thì cùng đơn; đổi thì mã mới.
  const request = useRef<{ content: string; id: string } | null>(null);
  const [choice, setChoice] = useState<Provider | null>(null);
  const [picked, setPicked] = useState<number | null>(null);
  const [leaving, setLeaving] = useState(false);
  const [repriced, setRepriced] = useState<{ created: Created; content: string } | null>(null);
  const name = useId();
  // Phụ huynh chọn trả VND (VNPAY) hay USD (PayPal); chưa chọn thì theo nước của trung tâm. Chỉ hiện gói đã có giá USD khi chọn USD (api từ chối gói chưa có giá).
  const hasUsd = (credit.data?.packs ?? []).some((pack) => pack.usdCents != null);
  const provider: Provider = choice ?? (credit.data?.currency === 'USD' ? 'PAYPAL' : 'VNPAY');
  const usd = provider === 'PAYPAL';
  const packs = (credit.data?.packs ?? []).filter((pack) => !usd || pack.usdCents != null);
  const pack = packs.find((p) => p.credits === picked) ?? packs[0];

  const promo = usePromo(pack?.credits ? [pack.credits, provider] : null, (code) =>
    api.post<PromoQuote>('/api/student/parent/ai-credit/promo-quote', { credits: pack!.credits, provider, code }),
  );
  const promoErrorText = usePromoErrorText();
  const invoiceOptions = useQuery({ queryKey: [...PARENT_KEY, 'invoice-options'], queryFn: () => api.get<InvoiceOptions>('/api/student/parent/ai-credit/invoice-options') });
  const invoice = useInvoiceDraft();
  const invoiceErrorText = useInvoiceErrorText(invoice);
  const money = useMinorMoney();
  const currency = usd ? 'USD' : 'VND';
  // Số phải trả, đơn vị nhỏ nhất của api: đúng số trên nút.
  const listMinor = usd ? (pack?.usdCents ?? 0) : (pack?.vnd ?? 0) * 100;
  const due = promo.quote?.payableMinor ?? listMinor;
  const draft = { credits: pack?.credits ?? 0, provider, locale, promoCode: promo.quote?.code, invoice: invoice.request(invoiceOptions.data) };
  const content = JSON.stringify(draft);
  const newPrice = repriced && repriced.content === content ? repriced.created : null;
  // Đơn vừa tạo khác giá đã hiện: dòng giảm, dòng tổng và nút cùng theo ĐƠN đó.
  const newAmount = newPrice?.order?.amountMinor ?? null;
  const discounted = newPrice
    ? newPrice.order?.promoCode
      ? { code: newPrice.order.promoCode, list: (newPrice.order.amountMinor ?? 0) + (newPrice.order.discountMinor ?? 0), discount: newPrice.order.discountMinor ?? 0 }
      : null
    : promo.quote
      ? { code: promo.quote.code ?? '', list: promo.quote.listMinor ?? 0, discount: promo.quote.discountMinor ?? 0 }
      : null;

  const go = (url: string) => {
    setLeaving(true);
    window.location.assign(url);
  };
  const buy = useMutation({
    // Số đã hiện trên nút, nội dung đơn và loại tiền đi CÙNG lượt gửi: đổi gói trong lúc chờ thì đơn cũ không dính vào lựa chọn mới.
    mutationFn: (sent: { body: typeof draft & { requestId: string }; due: number; content: string; currency: string }) =>
      api.post<Created>('/api/student/parent/ai-credit/orders', sent.body),
    // Thân đơn có thể mang thông tin hoá đơn: không giữ lại trong bộ nhớ đệm.
    gcTime: 0,
    onError: (error) => {
      if (error instanceof ApiError && error.code.startsWith('PROMO_')) promo.recheck();
    },
    onSuccess: (created, { body, due: shown, content: sentContent, currency: sentCurrency }) => {
      if (!created.paymentUrl) {
        // Đơn cũ của mã này đã trả, hết hạn hay bị huỷ nên api không cho link: lần bấm sau dùng mã mới (đơn mới).
        request.current = null;
        return;
      }
      const amount = created.order?.amountMinor ?? 0;
      if (body.promoCode) {
        rememberOrder(`ai:${studentId}`, body.promoCode, { requestId: body.requestId, credits: body.credits, provider: body.provider, amountMinor: amount, currency: sentCurrency });
      }
      if (amount === shown) {
        go(created.paymentUrl);
        return;
      }
      setRepriced({ created, content: sentContent });
      // Giá gói vừa đổi: đọc lại danh sách gói. KHÔNG hỏi lại mã: lượt đang giữ cho chính đơn vừa tạo.
      void credit.refetch();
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
  const locked = useLockedWatcher(buy.error ?? promo.error);

  const submit = (event: FormEvent) => {
    event.preventDefault();
    if (!pack?.credits || promo.holdSubmit() || promo.checking) return;
    setRepriced(null);
    if (request.current?.content !== content) request.current = { content, id: crypto.randomUUID() };
    buy.mutate({ body: { ...draft, requestId: request.current.id }, due, content, currency });
  };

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
      {pack ? (
        <form onSubmit={submit} noValidate className="mt-4 flex flex-col gap-4">
          <fieldset>
            <legend className="sr-only">{t('choosePack')}</legend>
            <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
              {packs.map((p) => {
                const on = p.credits === pack.credits;
                return (
                  <label key={p.credits} className={`flex cursor-pointer items-center gap-3 rounded-2xl border-2 p-4 has-[:focus-visible]:outline-3 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-site-navy ${on ? 'border-site-navy bg-site-paper' : 'border-site-lift'}`}>
                    <input type="radio" name={name} checked={on} onChange={() => setPicked(p.credits ?? null)} className="size-5 flex-none accent-site-navy" />
                    <span className="min-w-0">
                      <span className="num block font-display text-xl font-bold text-site-ink">{t('packCredits', { count: p.credits ?? 0 })}</span>
                      <span className="num block text-[15px] text-site-text-2">{money(usd ? (p.usdCents ?? 0) : (p.vnd ?? 0) * 100, currency)}</span>
                    </span>
                  </label>
                );
              })}
            </div>
          </fieldset>
          <PromoField promo={promo} />
          <EarlierOrderNotice
            promo={promo}
            scope={`ai:${studentId}`}
            resume={async (earlier, code) =>
              (await api.post<Created>('/api/student/parent/ai-credit/orders', { credits: earlier.credits, provider: earlier.provider, requestId: earlier.requestId, locale, promoCode: code })).paymentUrl
            }
          />
          {discounted ? <DiscountLines code={discounted.code} list={money(discounted.list, currency)} discount={money(discounted.discount, currency)} /> : null}
          {discounted || newAmount !== null ? (
            <p className="flex items-baseline justify-between gap-3 text-base font-bold text-site-ink">
              <span>{t('total')}</span>
              <span className="num">{money(newAmount ?? due, currency)}</span>
            </p>
          ) : null}
          <InvoiceSection options={invoiceOptions.data} draft={invoice} error={buy.error} onFix={buy.reset} />
          {newPrice?.paymentUrl ? (
            <>
              <Notice tone="warning">{t('repriced', { amount: money(newPrice.order?.amountMinor, currency) })}</Notice>
              <button type="button" disabled={leaving} onClick={() => go(newPrice.paymentUrl!)} className={`${BTN_ORANGE} h-12 w-full rounded-xl text-base disabled:opacity-60`}>
                {t('pay', { amount: money(newPrice.order?.amountMinor, currency) })}
              </button>
            </>
          ) : (
            <button type="submit" disabled={buy.isPending || leaving || promo.checking} aria-busy={buy.isPending || undefined} className={`${BTN_ORANGE} h-12 w-full rounded-xl text-base disabled:opacity-60`}>
              {t('pay', { amount: money(due, currency) })}
            </button>
          )}
        </form>
      ) : null}
      {buy.isError && !locked ? (
        <p role="alert" className="mt-3 text-sm text-site-red-ink">
          {buy.error instanceof ApiError && buy.error.code.startsWith('PROMO_') ? promoErrorText(buy.error) : invoiceErrorText(buy.error)}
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

const ORDER_PAGE = 5;
const ORDER_TONES: Record<string, string> = {
  PENDING: 'bg-pill-warning-bg text-pill-warning-ink',
  PAID: 'bg-pill-positive-bg text-pill-positive-ink',
  FAILED: 'bg-pill-negative-bg text-pill-negative-ink',
  CANCELLED: 'bg-pill-neutral-bg text-pill-neutral-ink',
  EXPIRED: 'bg-pill-neutral-bg text-pill-neutral-ink',
};

/** Đơn mua Kim cương (mọi trung tâm, mới nhất trước) và hoá đơn của từng đơn. Chưa mua lần nào thì không hiện gì. */
function Orders() {
  const t = useTranslations('student.parent.ai');
  const format = useFormatter();
  const errorText = useErrorMessage();
  const money = useMinorMoney();
  const client = useQueryClient();
  const [page, setPage] = useState(0);
  const key = [...PARENT_KEY, 'ai-orders'];
  const orders = useQuery({
    queryKey: [...key, page],
    queryFn: () => api.get<OrderPage>('/api/student/parent/ai-credit/orders', { page, size: ORDER_PAGE }),
    placeholderData: keepPreviousData,
    staleTime: 0,
  });
  const locked = useLockedWatcher(orders.error);
  const items: Order[] = orders.data?.items ?? [];
  if (orders.data && items.length === 0 && page === 0) return null;
  const total = orders.data?.total ?? 0;
  const pages = Math.max(1, Math.ceil(total / ORDER_PAGE));
  return (
    <section aria-labelledby="ai-orders-title" className={`p-5 ${CARD}`}>
      <h2 id="ai-orders-title" className="font-display text-lg font-bold text-site-ink">
        {t('orders')}
      </h2>
      {orders.isError && !locked ? <div className="mt-3"><Notice tone="error">{errorText(orders.error)}</Notice></div> : null}
      {orders.isPending ? <p role="status" className="mt-3 text-[15px] text-site-text-2">{t('ordersLoading')}</p> : null}
      <ul className="mt-3 grid grid-cols-1 gap-2">
        {items.map((order) => (
          <li key={order.id} className="flex flex-col gap-1.5 rounded-xl bg-site-paper px-3 py-2.5 text-[15px]">
            <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
              <span className="num font-semibold text-site-ink">{t('packCredits', { count: order.credits ?? 0 })}</span>
              <span className="num text-site-text-2">{money(order.amountMinor, order.currency)}</span>
              <span className={`rounded-full px-2 py-0.5 text-xs font-semibold ${ORDER_TONES[order.status ?? ''] ?? ORDER_TONES.EXPIRED}`}>{t(`orderStatus.${(order.status ?? 'PENDING') as 'PENDING'}`)}</span>
              <span className="num ml-auto text-[13px] text-site-muted">{order.createdAt ? format.dateTime(new Date(order.createdAt), { dateStyle: 'short', timeStyle: 'short' }) : ''}</span>
            </div>
            {order.promoCode ? <p className="text-[13px] text-site-muted">{t('orderPromo', { code: order.promoCode, amount: money(order.discountMinor, order.currency) })}</p> : null}
            <InvoiceStatusBlock
              plain
              summary={order.invoice}
              save={(body) => api.put<InvoiceSummary>(`/api/student/parent/ai-credit/orders/${encodeURIComponent(order.id ?? '')}/invoice`, body)}
              onSaved={() => void client.invalidateQueries({ queryKey: key })}
            />
          </li>
        ))}
      </ul>
      {pages > 1 ? <Pager page={page} total={total} size={ORDER_PAGE} onPage={setPage} /> : null}
    </section>
  );
}

function Pager({ page, total, size = PAGE, onPage }: { page: number; total: number; size?: number; onPage: (page: number) => void }) {
  const t = useTranslations('student.parent.ai');
  const pages = Math.max(1, Math.ceil(total / size));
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
