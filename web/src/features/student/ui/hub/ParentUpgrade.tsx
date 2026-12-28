'use client';

import { useMutation, useQuery } from '@tanstack/react-query';
import { useFormatter, useLocale, useTranslations } from 'next-intl';
import { useRouter } from 'next/navigation';
import { useId, useState, type FormEvent } from 'react';
import { saveOrder, type CreatedOrder, type OrderRequest } from '@/features/buy/buyApi';
import { useConsentLinks } from '@/shared/ui/LegalLinks';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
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
  const quote = useQuery({ queryKey: ['student', 'parent', 'shop', 'upgrade'], queryFn: () => api.get<Quote>('/api/student/parent/shop/upgrade'), retry: false });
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
  const errorText = useErrorMessage();
  const id = useId();
  const locale = useLocale();
  // requestId đi cùng nội dung đơn (email, cách trả): đổi một trong hai là đơn khác nên cấp requestId mới (xem BuyScreen).
  const [requestId, setRequestId] = useState(() => crypto.randomUUID());
  const renewRequest = () => setRequestId(crypto.randomUUID());
  const [email, setEmail] = useState('');
  const [provider, setProvider] = useState(methods[0]);
  const [agreed, setAgreed] = useState(false);
  const money = (vnd: number) => format.number(vnd, { style: 'currency', currency: 'VND', maximumFractionDigits: 0 });
  const emailOk = /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email.trim());

  const place = useMutation({
    mutationFn: async () => {
      const request: OrderRequest = { productId: option.productId!, email: email.trim(), locale, provider, acceptTerms: agreed, requestId };
      const created = await api.post<CreatedOrder>('/api/student/parent/shop/upgrade-orders', request);
      return { created, request };
    },
    onSuccess: ({ created, request }) => {
      saveOrder(created.id!, { token: created.accessToken!, request });
      if (created.paymentUrl) window.location.assign(created.paymentUrl);
      else router.push(`/buy/orders/${created.id}`);
    },
  });

  const submit = (event: FormEvent) => {
    event.preventDefault();
    if (emailOk && agreed) place.mutate();
  };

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
          <p className="num font-display text-2xl font-bold text-site-ink">{t('pay', { amount: money(option.payableVnd ?? 0) })}</p>
          <button type="button" aria-expanded={open} onClick={onToggle} className={`${BTN_NAVY} h-11`}>
            {t('upgrade')}
          </button>
        </div>
      </div>
      {open ? (
        <form onSubmit={submit} noValidate className="flex flex-col gap-3 border-t-2 border-site-lift pt-3">
          <label className="block">
            <span className="mb-1.5 block text-sm font-semibold">{tBuy('email')}</span>
            <input type="email" inputMode="email" autoComplete="email" required value={email} onChange={(e) => { setEmail(e.target.value); renewRequest(); }} placeholder={emailHint} className={KID_INPUT} maxLength={254} />
            <span className="mt-1 block text-sm text-site-muted">{t('emailHint')}</span>
          </label>
          <fieldset className="flex flex-col gap-2">
            <legend className="mb-1 text-sm font-semibold">{tBuy('payTitle')}</legend>
            {methods.map((m) => (
              <label key={m} className={`flex min-h-12 cursor-pointer items-center gap-3 rounded-xl px-3 py-2 ${m === provider ? 'bg-site-navy text-white' : 'bg-white text-site-ink'} has-[:focus-visible]:outline-3 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-site-navy`}>
                <input type="radio" name={`${id}-pay`} checked={m === provider} onChange={() => { setProvider(m); renewRequest(); }} className="size-5 flex-none accent-site-orange" />
                <span className="text-base font-semibold">{tBuy(`methods.${m as 'VNPAY'}.title`)}</span>
              </label>
            ))}
          </fieldset>
          <label className="flex cursor-pointer items-start gap-3 text-[15px]">
            <input type="checkbox" checked={agreed} onChange={(e) => setAgreed(e.target.checked)} className="mt-1 size-6 flex-none accent-site-navy" />
            <span>{tBuy.rich('terms', consent.tags)}</span>
          </label>
          {place.isError ? <Notice tone="error">{errorText(place.error)}</Notice> : null}
          <button type="submit" disabled={!emailOk || !agreed || place.isPending} aria-busy={place.isPending || undefined} className={`${BTN_ORANGE} w-full disabled:opacity-60 ${FOCUS}`}>
            {t('submit', { amount: money(option.payableVnd ?? 0) })}
          </button>
        </form>
      ) : null}
    </div>
  );
}
