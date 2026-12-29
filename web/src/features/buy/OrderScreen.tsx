'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { InvoiceStatusBlock } from '@/features/invoice/ui/BuyerInvoice';
import { DiscountLines, useHeldUntil } from '@/features/promo/ui/PromoField';
import { useStudentMe } from '@/features/student/ui/useStudentMe';
import { ApiError, isApiError } from '@/shared/api/http';
import { cleanCode, groupCode } from '@/shared/passCode';
import { formatUsd } from '@/shared/price';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { LoadError } from '@/shared/ui/LoadError';
import { Notice } from '@/shared/ui/Notice';
import { majorAmount, placeOrder, readOrder, saveOrderInvoice, useSavedOrder, type PublicOrder, type SavedOrder } from './buyApi';
import { CancelOrder } from './CancelOrder';
import { SessionUnknown } from './SessionUnknown';
import { CopyButton, TransferCard } from './TransferCard';

const FOCUS = 'focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy';
const BTN = `inline-flex h-14 w-full items-center justify-center rounded-2xl bg-site-orange px-7 text-lg font-bold text-site-night shadow-[0_5px_0_var(--site-orange-edge)] active:translate-y-px active:shadow-[0_3px_0_var(--site-orange-edge)] disabled:opacity-60 ${FOCUS}`;
const BTN_LINE = `inline-flex h-12 w-full items-center justify-center rounded-2xl border-2 border-site-lift px-6 text-base font-semibold text-site-navy ${FOCUS}`;

/**
 * Trang đơn của phụ huynh (Figma V6-03, V6-04): chuyển khoản thì hiện mã QR, đã trả thì hiện mã kích hoạt và nút kích hoạt cho bé. Token xem đơn nằm ở
 * localStorage của trình duyệt đã đặt đơn (không ở URL); tự cập nhật khi đơn còn chờ trả. Mở ở máy khác thì không có token: báo rõ và chỉ về email.
 */
export function OrderScreen({ orderId }: { orderId: string }) {
  const t = useTranslations('buy.order');
  // localStorage chỉ có ở trình duyệt: `undefined` là chưa đọc, `null` là không có.
  const saved = useSavedOrder(orderId);

  const order = useQuery({
    queryKey: orderKey(orderId),
    enabled: !!saved,
    queryFn: () => readOrder(orderId, saved!.token),
    // Đang chờ trả: hỏi lại để thấy mã ngay khi tiền về (IPN) hay người bán xác nhận. Đơn bị từ chối vì mã thì không còn gì để chờ.
    refetchInterval: (query) => {
      const data = query.state.data;
      if (data?.status !== 'PENDING' || data.promoRefused) return false;
      return data.provider === 'BANK_QR' ? 15_000 : 5_000;
    },
    retry: (count, error) => !(error instanceof ApiError && error.status === 404) && count < 2,
  });

  if (saved === undefined || (saved && order.isPending)) {
    return <p role="status" className="text-site-muted">{t('loading')}</p>;
  }
  if (!saved || (order.isError && order.error instanceof ApiError && order.error.status === 404)) {
    return <Missing />;
  }
  const data = order.data;
  // Lượt hỏi lại nền bị lỗi (mạng chập chờn) mà đã có dữ liệu thì giữ trang: mã kích hoạt, mã QR đang xem không được biến mất.
  if (order.isError && !data) {
    return <LoadError error={order.error} onRetry={() => void order.refetch()} />;
  }
  if (!data) {
    return <Notice tone="error">{t('notFound')}</Notice>;
  }
  // Cổng đã từ chối thu tiền vì mã hết lượt: không bao giờ "đang chờ xác nhận", cũng không đưa chỗ trả tiền.
  if (data.promoRefused && data.status !== 'PAID') {
    return <Refused order={data} productId={saved.request.productId} />;
  }
  switch (data.status) {
    case 'PAID':
      return <Paid order={data} orderId={orderId} token={saved.token} />;
    case 'PENDING':
      return <Pending order={data} orderId={orderId} saved={saved} />;
    case 'CANCELLED':
      return <Closed title={t('cancelledTitle')} body={t('cancelled')} order={data} />;
    default:
      return <Closed title={t('expiredTitle')} body={t('expired')} order={data} />;
  }
}

function Missing() {
  const t = useTranslations('buy.order');
  return (
    <div className="max-w-[560px]">
      <p className="text-lg text-site-text-2">{t('notFound')}</p>
      <Link href="/buy" className={`${BTN_LINE} mt-6 max-w-[280px]`}>{t('back')}</Link>
    </div>
  );
}

const orderKey = (orderId: string) => ['public', 'shop', 'order', orderId] as const;

/** Số tiền của đơn theo tiền tệ của đơn, cùng cách viết với trang mua. */
function useOrderAmount() {
  const format = useFormatter();
  return (minor: number, currency: string | undefined) =>
    currency === 'USD' ? formatUsd(minor) : format.number(majorAmount(minor), { style: 'currency', currency: currency ?? 'VND', maximumFractionDigits: 0 });
}

/** Giá gốc, mức giảm và số phải trả của đơn có mã giảm giá; đơn không mã thì không hiện gì. */
function OrderDiscount({ order }: { order: PublicOrder }) {
  const t = useTranslations('buy.order');
  const amount = useOrderAmount();
  if (!order.promoCode || !order.discountMinor) return null;
  return (
    <div className="flex flex-col gap-1 rounded-2xl bg-site-paper-2 p-4">
      <DiscountLines code={order.promoCode} list={amount((order.amountMinor ?? 0) + order.discountMinor, order.currency)} discount={amount(order.discountMinor, order.currency)} />
      <p className="flex items-baseline justify-between gap-3 text-base font-bold">
        <span>{t('toPay')}</span>
        <span className="num">{amount(order.amountMinor ?? 0, order.currency)}</span>
      </p>
    </div>
  );
}

/** Mã giảm giá hết lượt lúc thanh toán: chưa thu tiền, đặt đơn mới. */
function Refused({ order, productId }: { order: PublicOrder; productId: string }) {
  const t = useTranslations('buy.order');
  return (
    <div className="max-w-[560px]">
      <h1 className="font-display text-3xl font-bold">{t('refusedTitle')}</h1>
      <p role="status" className="mt-3 text-lg text-site-text-2">{t('refused')}</p>
      <p className="num mt-4 text-sm font-semibold text-site-muted">{t('refLabel', { ref: order.ref ?? '' })}</p>
      <Link href={`/buy?product=${encodeURIComponent(productId)}`} className={`${BTN} mt-6 max-w-[320px]`}>{t('newOrder')}</Link>
    </div>
  );
}

function Closed({ title, body, order }: { title: string; body: string; order: PublicOrder }) {
  const t = useTranslations('buy.order');
  return (
    <div className="max-w-[560px]">
      <h1 className="font-display text-3xl font-bold">{title}</h1>
      <p className="mt-3 text-site-text-2">{body}</p>
      {order.status === 'CANCELLED' && order.promoCode && (order.provider === 'VNPAY' || order.provider === 'STRIPE') ? (
        <p className="mt-2 text-site-text-2">{t('codeReturnsLater')}</p>
      ) : null}
      <p className="num mt-4 text-sm font-semibold text-site-muted">{t('refLabel', { ref: order.ref ?? '' })}</p>
      <Link href="/buy" className={`${BTN_LINE} mt-6 max-w-[280px]`}>{t('back')}</Link>
    </div>
  );
}

function Pending({ order, orderId, saved }: { order: PublicOrder; orderId: string; saved: SavedOrder }) {
  const t = useTranslations('buy.order');
  const tSession = useTranslations('buy.session');
  const tOwned = useTranslations('buy.owned');
  const format = useFormatter();
  const amount = useOrderAmount();
  const heldUntil = useHeldUntil();
  const client = useQueryClient();
  const reload = () => void client.invalidateQueries({ queryKey: orderKey(orderId) });
  // Đang đăng nhập thì đi đường của em, như lúc đặt: có khoá từ mã khác trong lúc chờ thì api không cho trả tiền đơn này nữa.
  const me = useStudentMe();
  const sessionUnknown = me.isError && !me.data;
  // Gửi lại đúng yêu cầu đã gửi (cùng requestId): api trả đơn cũ kèm link thanh toán còn sống (VNPAY hết hạn thì cấp link mới); chuyển khoản hết giữ mã thì
  // giành lại lượt và trả lại chỗ chuyển tiền.
  const resume = useMutation({
    mutationFn: () => placeOrder(saved.request, !!me.data?.student),
    onError: (error) => {
      if (isApiError(error, 'UNAUTHENTICATED')) void me.refetch();
      // Đơn vừa bị từ chối vì mã (PayPal) hay vừa đổi trạng thái: đọc lại.
      if (isApiError(error, 'PROMO_USED_UP')) reload();
    },
    onSuccess: (created) => {
      if (created.paymentUrl) window.location.assign(created.paymentUrl);
      else reload();
    },
  });
  // Đơn có thể là của bé khác trong nhà (máy vừa đổi hồ sơ): nói rõ ai đã có khoá và cách trả tiền cho bé kia.
  const ownedText = (error: unknown): string | null => {
    if (!isApiError(error, 'COURSE_ALREADY_OWNED')) return null;
    const d = error.details as { courseTitle?: string; currentEnd?: string; renewFrom?: string };
    const at = (iso: string | undefined, time?: 'short') => (iso ? format.dateTime(new Date(iso), { dateStyle: 'medium', timeStyle: time }) : '');
    return tOwned('order', { contact: me.data?.student?.contact ?? '', course: d.courseTitle ?? '', date: at(d.currentEnd), renewFrom: at(d.renewFrom, 'short') });
  };
  const until = order.expiresAt ? format.dateTime(new Date(order.expiresAt), { dateStyle: 'medium', timeStyle: 'short' }) : null;
  const usedUp = isApiError(resume.error, 'PROMO_USED_UP');

  const problem = sessionUnknown ? (
    <SessionUnknown onRetry={() => void me.refetch()} />
  ) : resume.isError ? (
    <ErrorNotice error={resume.error} message={isApiError(resume.error, 'UNAUTHENTICATED') ? tSession('lost') : usedUp ? t('usedUp') : (ownedText(resume.error) ?? undefined)} />
  ) : null;
  const newWithoutCode = usedUp ? (
    <Link href={`/buy?product=${encodeURIComponent(saved.request.productId)}`} className={BTN_LINE}>{t('newWithoutCode')}</Link>
  ) : null;
  const pay = (label: string) => (
    <button type="button" onClick={() => resume.mutate()} disabled={resume.isPending || me.isPending || sessionUnknown} aria-busy={resume.isPending || undefined} className={BTN}>
      {label}
    </button>
  );
  // Đơn nâng cấp và học thử người mua không tự huỷ được.
  const footer = (
    <>
      <InvoiceStatusBlock summary={order.invoice} save={(body) => saveOrderInvoice(orderId, saved.token, body)} onSaved={reload} />
      {order.upgrade || order.trial ? null : (
        <CancelOrder orderId={orderId} token={saved.token} className={BTN_LINE} onCancelled={(result) => client.setQueryData(orderKey(orderId), result)} onFailed={reload} />
      )}
      <Link href="/buy" className={BTN_LINE} data-order={orderId}>{t('back')}</Link>
    </>
  );

  // Hết thời gian giữ mã: không đưa QR (chuyển đúng số đã giảm lúc này có thể không còn được nhận mức giảm), mời giữ lại.
  if (order.provider === 'BANK_QR' && order.promoHeld === false) {
    return (
      <div className="mx-auto flex max-w-[460px] flex-col gap-5">
        <div>
          <h1 className="font-display text-3xl font-bold">{t('lapsedTitle')}</h1>
          <p className="num mt-1 text-sm font-semibold text-site-muted">{t('refLabel', { ref: order.ref ?? '' })}</p>
        </div>
        <p role="status" className="text-lg text-site-text-2">{t('lapsed')}</p>
        <OrderDiscount order={order} />
        {problem}
        {usedUp ? newWithoutCode : pay(t('keepDiscount'))}
        {footer}
      </div>
    );
  }
  if (order.provider === 'BANK_QR' && order.transfer) {
    return (
      <div className="mx-auto flex max-w-[460px] flex-col gap-5">
        <div>
          <h1 className="font-display text-3xl font-bold">{t('transferTitle')}</h1>
          <p className="num mt-1 text-sm font-semibold text-site-muted">{t('refLabel', { ref: order.ref ?? '' })}</p>
        </div>
        <OrderDiscount order={order} />
        {order.promoHeldUntil ? (
          <p className="rounded-2xl bg-pill-warning-bg p-4 text-base font-semibold text-pill-warning-ink">{t('discountUntil', { time: heldUntil(order.promoHeldUntil) })}</p>
        ) : null}
        <TransferCard transfer={order.transfer} />
        <p className="rounded-2xl bg-site-paper-2 p-4 text-base text-site-text-2">
          {t('transferNote')}
          {until && !order.promoHeldUntil ? ` ${t('holdUntil', { date: until })}` : ''}
        </p>
        {footer}
      </div>
    );
  }
  return (
    <div className="mx-auto flex max-w-[460px] flex-col gap-5">
      <h1 className="font-display text-3xl font-bold">{t('waitingTitle')}</h1>
      <p className="num text-sm font-semibold text-site-muted">
        {t('refLabel', { ref: order.ref ?? '' })} · {amount(order.amountMinor ?? 0, order.currency)}
      </p>
      <p role="status" className="text-lg text-site-text-2">{t('waitingGateway')}</p>
      <OrderDiscount order={order} />
      {problem}
      {newWithoutCode}
      {pay(t('payNow'))}
      {footer}
    </div>
  );
}

function Paid({ order, orderId, token }: { order: PublicOrder; orderId: string; token: string }) {
  const t = useTranslations('buy.order');
  const tTrial = useTranslations('buy.trial');
  const client = useQueryClient();
  const invoice = (
    <InvoiceStatusBlock summary={order.invoice} save={(body) => saveOrderInvoice(orderId, token, body)} onSaved={() => void client.invalidateQueries({ queryKey: orderKey(orderId) })} />
  );
  if (order.upgrade) {
    // Nâng cấp lên Combo: mã đã kích hoạt luôn cho bé, không có mã để nhập.
    return (
      <div className="mx-auto flex max-w-[460px] flex-col gap-5">
        <div>
          <h1 className="font-display text-3xl font-bold">{t('upgradedTitle')}</h1>
          <p className="mt-1 text-site-text-2">{order.productName}</p>
          <p className="num mt-1 text-sm font-semibold text-site-muted">{t('refLabel', { ref: order.ref ?? '' })}</p>
        </div>
        <p className="rounded-2xl bg-site-paper-2 p-4 text-base text-site-text-2">{t('upgradedBody', { months: order.durationMonths ?? 0 })}</p>
        <Link href="/" className={BTN}>{t('openApp')}</Link>
        {invoice}
      </div>
    );
  }
  // Api trả mã đã nhóm sẵn (XXXX-XXXX-...): chuẩn hoá về 16 ký tự rồi nhóm lại một lần.
  const code = order.code ? cleanCode(order.code) : null;
  const months = order.durationMonths ?? 0;
  return (
    <div className="mx-auto flex max-w-[460px] flex-col gap-5">
      <div>
        <h1 className="font-display text-3xl font-bold">{order.trial ? tTrial('title2') : t('paidTitle')}</h1>
        <p className="mt-1 text-site-text-2">{order.trial ? tTrial('for', { name: order.productName ?? '', months }) : t('paidFor', { name: order.productName ?? '', months })}</p>
        <p className="num mt-1 text-sm font-semibold text-site-muted">{t('refLabel', { ref: order.ref ?? '' })}</p>
      </div>
      {code ? (
        <>
          <div className="flex flex-col items-center gap-2 rounded-3xl bg-site-paper-2 p-5 text-center">
            <p className="text-sm text-site-muted">{t('codeLabel')}</p>
            <p className="num font-display text-[clamp(1.125rem,6.2vw,1.5rem)] font-bold tracking-[0.02em] whitespace-nowrap">{groupCode(code)}</p>
            <CopyButton value={groupCode(code)} label={t('copyCode')} />
          </div>
          <p className="text-base text-site-text-2">{order.trial ? tTrial('note') : t('mailed')}</p>
          <ol className="flex list-decimal flex-col gap-2 pl-6 text-base">
            <li>{t('step1')}</li>
            <li>{t('step2')}</li>
            <li>{t('step3', { months })}</li>
          </ol>
          <Link href={`/activate?code=${encodeURIComponent(code)}`} className={BTN}>{t('activate')}</Link>
        </>
      ) : (
        <p className="rounded-2xl bg-site-paper-2 p-4 text-base text-site-text-2">{t('codeUsed')}</p>
      )}
      {invoice}
    </div>
  );
}
