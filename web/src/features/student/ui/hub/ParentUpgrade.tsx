'use client';

import { keepPreviousData, useMutation, useQuery } from '@tanstack/react-query';
import { useFormatter, useLocale, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useId, useRef, useState, type FormEvent } from 'react';
import { deleteOrderInvoice, readSavedOrders, saveOrder, saveOrderInvoice, type CreatedOrder, type OrderRequest } from '@/features/buy/buyApi';
import { InvoiceSection, useInvoiceErrorText } from '@/features/invoice/ui/BuyerInvoice';
import { useInvoiceDraft, type InvoiceBody, type InvoiceOptions } from '@/features/invoice/useInvoiceDraft';
import { useStudentMe } from '@/features/student/ui/useStudentMe';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { useConsentLinks } from '@/shared/ui/LegalLinks';
import { Notice } from '@/shared/ui/Notice';
import { api, isApiError } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { BTN_NAVY, BTN_ORANGE, CARD, FOCUS, H2, KID_INPUT } from './styles';

type Quote = components['schemas']['ShopUpgradeQuote'];
type Option = components['schemas']['Option'];

/**
 * Nâng cấp lẻ lên Combo trong chế độ phụ huynh (Nhóm 11, K4a). Chỉ hiện khi bé đã mua một gói lẻ qua cửa hàng còn hạn và trung tâm có Combo mở thêm khoá cho
 * bé: giá phải trả là giá Combo trừ số tiền đã trả. Mua xong thì cả Combo mở luôn cho bé (không cần nhập mã). Sang trang đơn mua `/buy/orders/<id>` hay trang của cổng
 * thanh toán như một đơn mua thường.
 */
export function ParentUpgrade({ emailHint }: { emailHint?: string }) {
  const t = useTranslations('student.parent.upgrade');
  const locale = useLocale();
  const quote = useQuery({ queryKey: ['student', 'parent', 'shop', 'upgrade', locale], queryFn: () => api.get<Quote>(`/api/student/parent/shop/upgrade?lang=${encodeURIComponent(locale)}`), placeholderData: keepPreviousData, retry: false });
  const options = quote.data?.options ?? [];
  const methods = quote.data?.methods ?? [];
  const [open, setOpen] = useState<string | null>(null);
  if (options.length === 0 || methods.length === 0) return null;

  return (
    <section aria-labelledby="upgrade-title" className={`flex flex-col gap-4 p-5 ${CARD}`}>
      <div>
        <h2 id="upgrade-title" className={H2}>{t('title')}</h2>
        <p className="mt-1 text-[15px] text-site-text-2">{t('lead')}</p>
      </div>
      {options.map((option) => (
        <OptionRow key={option.productId} option={option} methods={methods} emailHint={emailHint} open={open === option.productId} onToggle={() => setOpen(open === option.productId ? null : option.productId!)} />
      ))}
    </section>
  );
}

function OptionRow({ option, methods, emailHint, open, onToggle }: { option: Option; methods: string[]; emailHint?: string; open: boolean; onToggle: () => void }) {
  const t = useTranslations('student.parent.upgrade');
  const tBuy = useTranslations('buy.form');
  const consent = useConsentLinks();
  const format = useFormatter();
  const router = useRouter();
  const id = useId();
  const locale = useLocale();
  // requestId đi cùng nội dung đơn (email, cách trả), KHÔNG cùng thông tin hoá đơn: còn một đơn nâng cấp chưa trả thì api không cho đơn thứ hai và người mua
  // không tự huỷ được, nên sửa hoá đơn là gửi lại đúng đơn đó rồi ghi hoá đơn qua đường của đơn. Nhớ theo TỪNG nội dung: sửa email rồi sửa lại như cũ vẫn
  // phải ra đúng đơn đã tạo, không phải một yêu cầu mới bị từ chối.
  const requests = useRef(new Map<string, string>());
  // Số tiền của đơn đã tạo cho đúng nội dung này: nút ghi số đó.
  const [known, setKnown] = useState<{ base: string; amountMinor: number } | null>(null);
  // Đơn vừa tạo có số tiền khác số đã hiện: chỉ đưa đi trả khi form còn đúng nội dung đó.
  const [repriced, setRepriced] = useState<{ created: CreatedOrder; content: string } | null>(null);
  // Đơn đã tạo nhưng ghi hay bỏ hoá đơn hỏng: giữ đơn lại để còn trả được. `removing`: bỏ yêu cầu hỏng nên chưa được đi trả.
  const [unsynced, setUnsynced] = useState<{ created: CreatedOrder; base: string; error: unknown; removing: boolean } | null>(null);
  // Theo đơn: thông tin hoá đơn đã ghi được gần nhất, null là có thể đã tới server mà chưa rõ. Không có mục nào là đơn chưa có yêu cầu. Chỉ trong bộ nhớ.
  const invoices = useRef(new Map<string, string | null>());
  const studentId = useStudentMe().data?.student?.id;
  const invoiceOptions = useQuery({ queryKey: ['public', 'shop', 'invoice-options'], queryFn: () => api.get<InvoiceOptions>('/api/public/shop/invoice-options') });
  const invoice = useInvoiceDraft();
  const invoiceErrorText = useInvoiceErrorText(invoice);
  const [email, setEmail] = useState('');
  const [provider, setProvider] = useState(methods[0]);
  const [agreed, setAgreed] = useState(false);
  const money = (vnd: number) => format.number(vnd, { style: 'currency', currency: 'VND', maximumFractionDigits: 0 });
  const emailOk = /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email.trim());

  const draft = { productId: option.productId!, email: email.trim(), locale, provider, acceptTerms: agreed, invoice: invoice.request(invoiceOptions.data) };
  const base = JSON.stringify({ ...draft, invoice: undefined });
  const content = JSON.stringify(draft);
  const newPrice = repriced && repriced.content === content ? repriced.created : null;
  const due = newPrice?.amountMinor ?? (known?.base === base ? known.amountMinor : (option.payableVnd ?? 0) * 100);

  const go = (created: CreatedOrder) => {
    if (created.paymentUrl) window.location.assign(created.paymentUrl);
    else router.push(`/buy/orders/${created.id}`);
  };
  /** Cho yêu cầu hoá đơn của một đơn chờ trả đã có khớp với form: ghi khi đổi, bỏ khi người mua bỏ tích. */
  const syncInvoice = async (created: CreatedOrder, details: InvoiceBody | undefined) => {
    const orderId = created.id!;
    if (details) {
      const next = JSON.stringify(details);
      if (invoices.current.get(orderId) === next) return;
      invoices.current.set(orderId, null);
      await saveOrderInvoice(orderId, created.accessToken!, details);
      invoices.current.set(orderId, next);
    } else if (invoices.current.has(orderId)) {
      await deleteOrderInvoice(orderId, created.accessToken!);
      invoices.current.delete(orderId);
    }
  };
  const place = useMutation({
    mutationFn: async (sent: { body: OrderRequest; due: number; base: string; content: string; studentId: string | undefined }) => {
      const created = await api.post<CreatedOrder>('/api/student/parent/shop/upgrade-orders', sent.body);
      saveOrder(created.id!, { token: created.accessToken!, request: sent.body, studentId: sent.studentId });
      // Đơn mới đã ghi hoá đơn trong thân đơn. Đơn từ lượt trước thì api bỏ qua trường đó khi gửi lặp, nên ghi hay bỏ qua đường của đơn TRƯỚC khi đưa đi trả.
      if (created.created) {
        if (sent.body.invoice) invoices.current.set(created.id!, JSON.stringify(sent.body.invoice));
      } else if (created.status === 'PENDING') {
        try {
          await syncInvoice(created, sent.body.invoice);
        } catch (error) {
          return { created, invoiceError: error };
        }
      }
      return { created, invoiceError: null };
    },
    // Thân đơn có thể mang thông tin hoá đơn: không giữ lại trong bộ nhớ đệm.
    gcTime: 0,
    onSuccess: ({ created, invoiceError }, sent) => {
      setKnown({ base: sent.base, amountMinor: created.amountMinor ?? 0 });
      setUnsynced(invoiceError ? { created, base: sent.base, error: invoiceError, removing: !sent.body.invoice } : null);
      // Giá nâng cấp tính lại ở server: khác số trên nút thì nói rõ trước khi đưa đi trả.
      if (created.amountMinor !== sent.due) setRepriced({ created, content: sent.content });
      else if (!invoiceError) go(created);
    },
  });
  // "Tiếp tục trả" sau khi ghi hoá đơn hỏng mà người mua bỏ tích: rút yêu cầu (có thể đã có trên server) rồi mới đi trả.
  const dropAndPay = useMutation({
    mutationFn: (created: CreatedOrder) => syncInvoice(created, undefined),
    onSuccess: (_, created) => go(created),
    onError: (error, created) => setUnsynced({ created, base, error, removing: true }),
  });
  const failed = unsynced && unsynced.base === base ? unsynced : null;
  const payable = newPrice ?? (failed && !failed.removing ? failed.created : null);
  const clearInvoiceError = () => setUnsynced((current) => (current ? { ...current, error: null } : current));
  // Đơn nâng cấp chưa trả đang giữ khoản trừ: api từ chối đơn mới.
  const reserved = isApiError(place.error, 'UPGRADE_CHANGED') || isApiError(place.error, 'UPGRADE_NOT_AVAILABLE');

  const submit = (event: FormEvent) => {
    event.preventDefault();
    if (!emailOk || !agreed) return;
    const requestId = requests.current.get(base) ?? crypto.randomUUID();
    requests.current.set(base, requestId);
    setRepriced(null);
    clearInvoiceError();
    place.mutate({ body: { ...draft, requestId }, due, base, content, studentId });
  };
  const busy = place.isPending || dropAndPay.isPending;

  return (
    <div className="flex flex-col gap-3 rounded-2xl bg-site-paper-2 p-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="min-w-0">
          <p className="font-display text-lg font-bold text-site-ink">{option.name}</p>
          <p className="text-[15px] text-site-text-2">{t('opens', { courses: (option.newCourses ?? []).join(', '), months: option.durationMonths ?? 0 })}</p>
          <p className="num mt-1 text-[15px] text-site-text-2">
            {t('credit', { credit: money(option.creditVnd ?? 0), price: money(option.priceVnd ?? 0) })}
          </p>
        </div>
        <div className="flex flex-col items-end gap-2">
          <p className="num font-display text-2xl font-bold text-site-ink">{t('pay', { amount: money(due / 100) })}</p>
          <button type="button" aria-expanded={open} onClick={onToggle} className={`${BTN_NAVY} h-11`}>
            {t('upgrade')}
          </button>
        </div>
      </div>
      {open ? (
        <form onSubmit={submit} noValidate className="flex flex-col gap-3 border-t-2 border-site-lift pt-3">
          <label className="block">
            <span className="mb-1.5 block text-sm font-semibold">{tBuy('email')}</span>
            <input type="email" inputMode="email" autoComplete="email" required value={email} onChange={(e) => setEmail(e.target.value)} placeholder={emailHint} className={KID_INPUT} maxLength={254} />
            <span className="mt-1 block text-sm text-site-muted">{t('emailHint')}</span>
          </label>
          <fieldset className="flex flex-col gap-2">
            <legend className="mb-1 text-sm font-semibold">{tBuy('payTitle')}</legend>
            {methods.map((m) => (
              <label key={m} className={`flex min-h-12 cursor-pointer items-center gap-3 rounded-xl px-3 py-2 ${m === provider ? 'bg-site-navy text-white' : 'bg-white text-site-ink'} has-[:focus-visible]:outline-3 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-site-navy`}>
                <input type="radio" name={`${id}-pay`} checked={m === provider} onChange={() => setProvider(m)} className="size-5 flex-none accent-site-orange" />
                <span className="text-base font-semibold">{tBuy(`methods.${m as 'VNPAY'}.title`)}</span>
              </label>
            ))}
          </fieldset>
          <InvoiceSection options={invoiceOptions.data} draft={invoice} error={failed?.error ?? place.error} onFix={() => { place.reset(); clearInvoiceError(); }} />
          <label className="flex cursor-pointer items-start gap-3 text-[15px]">
            <input type="checkbox" checked={agreed} onChange={(e) => setAgreed(e.target.checked)} className="mt-1 size-6 flex-none accent-site-navy" />
            <span>{tBuy.rich('terms', consent.tags)}</span>
          </label>
          {reserved ? (
            <UnpaidUpgrade studentId={studentId} error={place.error} />
          ) : place.isError ? (
            <ErrorNotice error={place.error} message={invoiceErrorText(place.error)} />
          ) : null}
          {failed ? (
            <Notice tone="error">
              {t(failed.removing ? 'invoiceNotRemoved' : 'invoiceNotSaved')}
              {failed.error ? <span className="mt-1 block">{invoiceErrorText(failed.error)}</span> : null}
            </Notice>
          ) : null}
          {newPrice ? <Notice tone="warning">{tBuy('repriced', { amount: money(due / 100) })}</Notice> : null}
          {!newPrice || failed ? (
            <button type="submit" disabled={!emailOk || !agreed || busy} aria-busy={place.isPending || undefined} className={`${BTN_ORANGE} w-full disabled:opacity-60 ${FOCUS}`}>
              {t('submit', { amount: money(due / 100) })}
            </button>
          ) : null}
          {payable ? (
            <button
              type="button"
              disabled={busy}
              onClick={() => (!draft.invoice && invoices.current.has(payable.id!) ? dropAndPay.mutate(payable) : go(payable))}
              className={`${BTN_ORANGE} w-full disabled:opacity-60 ${FOCUS}`}
            >
              {tBuy('continuePay', { amount: money(due / 100) })}
            </button>
          ) : null}
        </form>
      ) : null}
    </div>
  );
}

/**
 * Đơn nâng cấp chưa trả của ĐÚNG em này mà trình duyệt đã đặt, gói nào cũng được (một đơn đang giữ khoản trừ chặn mọi gói): dẫn tới để trả. Không bao giờ
 * đưa đơn của anh chị em. Không có (đặt ở máy khác) thì nói lỗi của api.
 */
function UnpaidUpgrade({ studentId, error }: { studentId: string | undefined; error: unknown }) {
  const t = useTranslations('student.parent.upgrade');
  const unpaid = useQuery({
    queryKey: ['public', 'shop', 'saved-upgrade', studentId],
    gcTime: 0,
    enabled: studentId !== undefined,
    // Chỉ đơn nâng cấp được ghi studentId.
    queryFn: async () => (await readSavedOrders((saved) => saved.studentId === studentId, 20)).find(({ order }) => order.upgrade && order.status === 'PENDING') ?? null,
  });
  if (studentId !== undefined && unpaid.isPending) return null;
  if (!unpaid.data) return <ErrorNotice error={error} />;
  return (
    <Notice tone="warning">
      <span className="block">{t('unpaid', { ref: unpaid.data.order.ref ?? '' })}</span>
      <Link href={`/buy/orders/${unpaid.data.orderId}`} className={`inline-flex min-h-11 items-center font-semibold underline underline-offset-2 ${FOCUS}`}>
        {t('openUnpaid')}
      </Link>
    </Notice>
  );
}
