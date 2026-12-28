'use client';

import { useMutation, useQuery } from '@tanstack/react-query';
import { useFormatter, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useStudentMe } from '@/features/student/ui/useStudentMe';
import { apiRequest, ApiError, isApiError } from '@/shared/api/http';
import { cleanCode, groupCode } from '@/shared/passCode';
import { formatUsd } from '@/shared/price';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { LoadError } from '@/shared/ui/LoadError';
import { Notice } from '@/shared/ui/Notice';
import { majorAmount, placeOrder, useSavedOrder, type PublicOrder, type SavedOrder } from './buyApi';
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
    queryKey: ['public', 'shop', 'order', orderId],
    enabled: !!saved,
    queryFn: () => apiRequest<PublicOrder>(`/api/public/shop/orders/${encodeURIComponent(orderId)}`, { headers: { 'X-Order-Token': saved!.token } }),
    // Đang chờ trả: hỏi lại để thấy mã ngay khi tiền về (IPN) hay người bán xác nhận.
    refetchInterval: (query) => (query.state.data?.status === 'PENDING' ? (query.state.data.provider === 'BANK_QR' ? 15_000 : 5_000) : false),
    retry: (count, error) => !(error instanceof ApiError && error.status === 404) && count < 2,
  });

  if (saved === undefined || (saved && order.isPending)) {
    return <p role="status" className="text-site-muted">{t('loading')}</p>;
  }
  if (!saved || (order.isError && order.error instanceof ApiError && order.error.status === 404)) {
    return <Missing />;
  }
  const data = order.data;
  if (order.isError) {
    return <LoadError error={order.error} onRetry={() => void order.refetch()} />;
  }
  if (!data) {
    return <Notice tone="error">{t('notFound')}</Notice>;
  }
  switch (data.status) {
    case 'PAID':
      return <Paid order={data} />;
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

function Closed({ title, body, order }: { title: string; body: string; order: PublicOrder }) {
  const t = useTranslations('buy.order');
  return (
    <div className="max-w-[560px]">
      <h1 className="font-display text-3xl font-bold">{title}</h1>
      <p className="mt-3 text-site-text-2">{body}</p>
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
  // Đang đăng nhập thì đi đường của em, như lúc đặt: có khoá từ mã khác trong lúc chờ thì api không cho trả tiền đơn này nữa.
  const me = useStudentMe();
  const sessionUnknown = me.isError && !me.data;
  // Gửi lại đúng yêu cầu đã gửi (cùng requestId): api trả đơn cũ kèm link thanh toán còn sống (VNPAY hết hạn thì cấp link mới).
  const resume = useMutation({
    mutationFn: () => placeOrder(saved.request, !!me.data?.student),
    onError: (error) => {
      if (isApiError(error, 'UNAUTHENTICATED')) void me.refetch();
    },
    onSuccess: (created) => {
      if (created.paymentUrl) window.location.assign(created.paymentUrl);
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

  if (order.provider === 'BANK_QR' && order.transfer) {
    return (
      <div className="mx-auto flex max-w-[460px] flex-col gap-5">
        <div>
          <h1 className="font-display text-3xl font-bold">{t('transferTitle')}</h1>
          <p className="num mt-1 text-sm font-semibold text-site-muted">{t('refLabel', { ref: order.ref ?? '' })}</p>
        </div>
        <TransferCard transfer={order.transfer} />
        <p className="rounded-2xl bg-site-paper-2 p-4 text-base text-site-text-2">{t('transferNote')}{until ? ` ${t('holdUntil', { date: until })}` : ''}</p>
        <Link href="/buy" className={BTN_LINE}>{t('back')}</Link>
      </div>
    );
  }
  return (
    <div className="mx-auto flex max-w-[460px] flex-col gap-5">
      <h1 className="font-display text-3xl font-bold">{t('waitingTitle')}</h1>
      <p className="num text-sm font-semibold text-site-muted">
        {t('refLabel', { ref: order.ref ?? '' })} · {order.currency === 'USD' ? formatUsd(order.amountMinor ?? 0) : format.number(majorAmount(order.amountMinor ?? 0), { style: 'currency', currency: order.currency ?? 'VND', maximumFractionDigits: order.currency === 'VND' ? 0 : 2 })}
      </p>
      <p role="status" className="text-lg text-site-text-2">{t('waitingGateway')}</p>
      {sessionUnknown ? (
        <SessionUnknown onRetry={() => void me.refetch()} />
      ) : resume.isError ? (
        <ErrorNotice error={resume.error} message={isApiError(resume.error, 'UNAUTHENTICATED') ? tSession('lost') : (ownedText(resume.error) ?? undefined)} />
      ) : null}
      <button type="button" onClick={() => resume.mutate()} disabled={resume.isPending || me.isPending || sessionUnknown} aria-busy={resume.isPending || undefined} className={BTN}>
        {t('payNow')}
      </button>
      <Link href="/buy" className={BTN_LINE} data-order={orderId}>{t('back')}</Link>
    </div>
  );
}

function Paid({ order }: { order: PublicOrder }) {
  const t = useTranslations('buy.order');
  const tTrial = useTranslations('buy.trial');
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
    </div>
  );
}
