'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useFormatter, useLocale, useTranslations } from 'next-intl';
import { useEffect, useState } from 'react';
import { api, ApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Button } from '@/shared/ui/Button';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { LoadError } from '@/shared/ui/LoadError';
import { Notice } from '@/shared/ui/Notice';
import { centerUrl } from '@/shared/urls';
import { useOrigin } from '@/shared/useOrigin';
import { orderMoney } from '../money';

type PayLinkInfo = components['schemas']['PayLinkInfo'];
type Created = components['schemas']['AiOrderCreated'];
type ReturnInfo = components['schemas']['AiReturnInfo'];

/**
 * Trang trả tiền công khai cho phụ huynh (link con gửi, Figma V2-09): không cần đăng nhập. Hiện ai mua, bao nhiêu credit, bao nhiêu tiền,
 * rồi sang cổng thanh toán. Link không lộ thông tin gì về em ngoài tên trung tâm. Link hết hạn hay đã dùng thì báo rõ để xin link mới.
 */
export function AiPayLink({ token }: { token: string }) {
  const t = useTranslations('payments.ai');
  const format = useFormatter();
  const locale = useLocale();
  const [leaving, setLeaving] = useState(false);
  const info = useQuery({
    queryKey: ['public', 'ai-pay', token],
    queryFn: () => api.get<PayLinkInfo>(`/api/public/ai-pay/${encodeURIComponent(token)}`),
    retry: (count, error) => !(error instanceof ApiError && error.status >= 400 && error.status < 500) && count < 2,
  });
  const pay = useMutation({
    mutationFn: () => api.post<Created>(`/api/public/ai-pay/${encodeURIComponent(token)}/checkout`, { locale }),
    onSuccess: (created) => {
      if (created.paymentUrl) {
        setLeaving(true);
        window.location.assign(created.paymentUrl);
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

  if (info.isPending) return <p role="status" className="text-[15px] text-muted">{t('loading')}</p>;
  if (info.isError && !info.data) return <LoadError error={info.error} onRetry={() => void info.refetch()} />;
  return (
    <div className="flex flex-col gap-4">
      <p className="text-[15px]">{t('intro', { center: info.data.centerName ?? '' })}</p>
      <dl className="grid grid-cols-2 gap-3 rounded-[var(--radius-card)] bg-surface p-4">
        <div>
          <dt className="text-sm text-muted">{t('credits')}</dt>
          <dd className="num text-2xl font-bold">{format.number(info.data.credits ?? 0)}</dd>
        </div>
        <div>
          <dt className="text-sm text-muted">{t('amount')}</dt>
          <dd className="num text-2xl font-bold">{info.data.currency === 'USD' ? format.number((info.data.amountMinor ?? 0) / 100, { style: 'currency', currency: 'USD' }) : format.number(info.data.amountVnd ?? 0, { style: 'currency', currency: 'VND' })}</dd>
        </div>
      </dl>
      {info.data.expiresAt ? <p className="text-sm text-muted">{t('expires', { time: format.dateTime(new Date(info.data.expiresAt), { dateStyle: 'short', timeStyle: 'short' }) })}</p> : null}
      <Button variant="primary" pending={pay.isPending || leaving} onClick={() => pay.mutate()}>
        {t('pay')}
      </Button>
      {pay.isError ? <ErrorNotice error={pay.error} /> : null}
      {pay.isSuccess && !pay.data.paymentUrl ? <Notice tone="warning">{t('payFailed')}</Notice> : null}
      <p className="text-xs text-muted">{t('note')}</p>
    </div>
  );
}

/** Số lần hỏi tối đa (3 giây một lần, khoảng 2 phút) trước khi báo "chưa thấy cổng xác nhận". */
const POLL_LIMIT = 40;

/**
 * Cổng thanh toán trả về đây: hỏi trạng thái đơn (kết quả thật là IPN, không phải tham số trên link) cho tới khi hết chờ. Thành công thì
 * nói đã cộng credit cho con và có lối về app của trung tâm.
 */
export function AiPayResult({ orderId }: { orderId: string }) {
  const t = useTranslations('payments.ai.result');
  const origin = useOrigin();
  const queryClient = useQueryClient();
  const key = ['public', 'ai-payments', orderId];
  const info = useQuery({
    queryKey: key,
    queryFn: () => api.get<ReturnInfo>(`/api/public/payments/ai/${encodeURIComponent(orderId)}`),
    // Hỏi lại mỗi 3 giây khi còn chờ cổng báo (IPN có thể tới sau vài giây), dừng ở trạng thái cuối hoặc sau ~2 phút (phụ huynh huỷ ở cổng
    // thì đơn nằm PENDING tới khi hết hạn: không hỏi mãi một endpoint công khai).
    refetchInterval: (query) => (query.state.data?.status === 'PENDING' && !query.state.data.promoRefused && query.state.dataUpdateCount < POLL_LIMIT ? 3000 : false),
    retry: (count, error) => !(error instanceof ApiError && error.status >= 400 && error.status < 500) && count < 2,
  });

  if (info.isPending) return <p role="status" className="text-[15px] text-muted">{t('checking')}</p>;
  // Hỏi lại mỗi 3 giây: một lượt hỏng không được thay trạng thái đang hiện bằng lỗi.
  if (info.isError && !info.data) {
    const missing = info.error instanceof ApiError && info.error.status === 404;
    return missing ? <Notice tone="error">{t('notFound')}</Notice> : <LoadError error={info.error} onRetry={() => void info.refetch()} />;
  }
  const status = info.data.status;
  // Bị từ chối vì mã: chưa thu tiền, đưa thẳng tới khu phụ huynh để đặt đơn mới.
  const refused = info.data.promoRefused === true && status !== 'PAID';
  const home = info.data.centerSlug && origin ? centerUrl(origin, info.data.centerSlug, refused ? '/parent' : '/') : null;
  return (
    <div className="flex flex-col gap-3">
      {status === 'PAID' ? (
        <Notice tone="success">{t('paid', { count: info.data.credits ?? 0 })}</Notice>
      ) : refused ? (
        // Mã giảm giá hết lượt lúc thanh toán: chưa thu tiền, không "đang chờ xác nhận".
        <Notice tone="warning">{t('refused')}</Notice>
      ) : status === 'PENDING' ? (
        <Notice>{(queryClient.getQueryState(key)?.dataUpdateCount ?? 0) >= POLL_LIMIT ? t('stale') : t('pending')}</Notice>
      ) : (
        <Notice tone="warning">{t('failed')}</Notice>
      )}
      {status === 'PAID' ? <Receipt orderId={orderId} info={info.data} /> : null}
      {home ? (
        <a href={home} className="font-semibold text-primary underline underline-offset-2">
          {t(refused ? 'newOrder' : 'back')}
        </a>
      ) : null}
    </div>
  );
}

/**
 * Biên nhận của đơn đã thanh toán (không phải hoá đơn thuế): mã đơn, số Kim cương, số tiền thật, cổng thanh toán và giờ thanh toán. Mã đơn rút ngắn
 * (8 ký tự đầu, chữ hoa) để đọc cho người hỗ trợ; trang này tra được bằng mã đơn đầy đủ trên link nên không cần lưu ở đâu khác.
 */
function Receipt({ orderId, info }: { orderId: string; info: ReturnInfo }) {
  const t = useTranslations('payments.ai.result.receipt');
  const format = useFormatter();
  const money = orderMoney(info.currency, info.amountMinor);
  const rows: [string, string][] = [
    [t('order'), orderId.slice(0, 8).toUpperCase()],
    [t('credits'), format.number(info.credits ?? 0)],
    ...(money ? [[t('amount'), format.number(money.value, { style: 'currency', currency: money.currency })] as [string, string]] : []),
    [t('method'), info.provider === 'PAYPAL' ? 'PayPal' : 'VNPAY'],
    ...(info.paidAt ? [[t('paidAt'), format.dateTime(new Date(info.paidAt), { dateStyle: 'medium', timeStyle: 'short' })] as [string, string]] : []),
  ];
  return (
    <section aria-label={t('title')} className="rounded-[var(--radius-card)] bg-surface p-4">
      <h2 className="text-sm font-semibold text-muted">{t('title')}</h2>
      <dl className="mt-2 grid grid-cols-[auto_1fr] gap-x-4 gap-y-1.5 text-[15px]">
        {rows.map(([label, value]) => (
          <div key={label} className="contents">
            <dt className="text-muted">{label}</dt>
            <dd className="num text-right font-semibold">{value}</dd>
          </div>
        ))}
      </dl>
    </section>
  );
}
