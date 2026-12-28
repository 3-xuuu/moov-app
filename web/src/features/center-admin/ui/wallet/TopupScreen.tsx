'use client';

import { useFormatter, useTranslations } from 'next-intl';
import { useQueryClient } from '@tanstack/react-query';
import Link from 'next/link';
import { useSearchParams } from 'next/navigation';
import { useEffect, useRef, useState, type FormEvent } from 'react';
import { InvoiceSection, useInvoiceErrorText } from '@/features/invoice/ui/BuyerInvoice';
import { useInvoiceDraft } from '@/features/invoice/useInvoiceDraft';
import { rememberOrder } from '@/features/promo/earlierOrder';
import { EarlierOrderNotice } from '@/features/promo/ui/EarlierOrderNotice';
import { DiscountLines, PromoField, usePromoErrorText } from '@/features/promo/ui/PromoField';
import { usePromo, type PromoQuote } from '@/features/promo/usePromo';
import { api, ApiError } from '@/shared/api/http';
import { Button } from '@/shared/ui/Button';
import { ArrowLeftIcon } from '@/shared/ui/icons';
import { Notice } from '@/shared/ui/Notice';
import { useErrorMessage } from '@/shared/ui/useErrorMessage';
import { createTopup, packageFor, TOPUP_OPTIONS_KEY, useCreateTopup, useTopupOptions, useWallet, type TopupCreated, type TopupOptions, type Wallet } from './queries';

/**
 * Nạp credit (Figma V5-03; api B8): chọn gói, cổng VNPAY, tóm tắt, rồi chuyển sang trang thanh toán của VNPAY. Khác Figma:
 * không có ô "số khác" (api chỉ nhận các gói trong setting `topup.packages`), VietQR, Stripe, PayPal (GĐ2) và QR trên trang
 * (trang VNPAY đã có QR). Giá lấy từ setting, không viết cứng.
 */
export function TopupScreen() {
  const t = useTranslations('centerAdmin.wallet.topup');
  const tCommon = useTranslations('common');
  const errorText = useErrorMessage();
  const options = useTopupOptions();
  const wallet = useWallet();

  return (
    <div className="flex flex-col gap-5">
      <div>
        <Link href="/admin/wallet" className="inline-flex items-center gap-1.5 text-[13px] font-semibold text-accent hover:underline">
          <ArrowLeftIcon />
          {t('back')}
        </Link>
        <h1 className="mt-2 text-2xl leading-8 font-bold">{t('title')}</h1>
        <p className="mt-1 text-sm text-muted">{t('subtitle')}</p>
      </div>

      {options.isPending || wallet.isPending ? (
        <p className="text-sm text-muted">{tCommon('loading')}</p>
      ) : options.isError || wallet.isError ? (
        <div className="flex flex-col items-start gap-3">
          <Notice tone="error">{errorText(options.error ?? wallet.error)}</Notice>
          <Button
            onClick={() => {
              void options.refetch();
              void wallet.refetch();
            }}
          >
            {tCommon('retry')}
          </Button>
        </div>
      ) : !options.data.available || (options.data.packages ?? []).length === 0 ? (
        <Notice tone="error">{t('unavailable')}</Notice>
      ) : (
        <TopupForm options={options.data} wallet={wallet.data} />
      )}
    </div>
  );
}

const CARD = 'rounded-[var(--radius-card)] border border-border bg-surface p-5';

function TopupForm({ options, wallet }: { options: TopupOptions; wallet: Wallet }) {
  const t = useTranslations('centerAdmin.wallet.topup');
  const format = useFormatter();
  const params = useSearchParams();
  const create = useCreateTopup();
  const [leaving, setLeaving] = useState(false);
  const [noLink, setNoLink] = useState(false);
  // Sang VNPAY rồi bấm Back: trình duyệt có thể khôi phục trang từ bộ nhớ (bfcache) với nút vẫn đang chờ. Mở khoá lại.
  useEffect(() => {
    const restore = (event: PageTransitionEvent) => {
      if (event.persisted) setLeaving(false);
    };
    window.addEventListener('pageshow', restore);
    return () => window.removeEventListener('pageshow', restore);
  }, []);

  const packages = [...(options.packages ?? [])].sort((a, b) => a - b);
  // Giá và tiền tệ theo cổng của trung tâm (VNPAY: đồng; PayPal: cent USD), không luôn là VND: trung tâm ngoài Việt Nam trả USD.
  const currency = options.currency ?? 'VND';
  const paypal = options.provider === 'PAYPAL';
  const unit = currency === 'VND' ? (options.unitPrice ?? options.vndPerCredit ?? 0) : (options.unitPrice ?? 0) / 100;
  const money = (value: number) => format.number(value, { style: 'currency', currency });
  const min = wallet.minTopup;
  // Chọn sẵn: gói trên link (?credits= từ banner khoá tạo mã), rồi gói nhỏ nhất đủ bù phần còn thiếu, rồi gói nhỏ nhất.
  const wanted = Number(params.get('credits'));
  const initial = packages.includes(wanted) ? wanted : (packageFor(packages, min?.exempt ? 0 : (min?.shortfall ?? 0)) ?? packages[0]);
  const [credits, setCredits] = useState(initial);
  const amount = credits * unit;
  const balanceAfter = (wallet.balance ?? 0) + credits;

  // requestId gắn với gói: bấm lại (mạng lỗi, bấm đúp) thì cùng đơn; đổi gói thì đơn mới (api từ chối cùng requestId mà
  // khác số credit). Sinh lúc bấm, không lúc render.
  const request = useRef<{ content: string; id: string } | null>(null);
  const promo = usePromo([credits], (code) => api.post<PromoQuote>('/api/admin/topups/promo-quote', { credits, code }));
  const promoErrorText = usePromoErrorText();
  const invoice = useInvoiceDraft('COMPANY');
  const invoiceErrorText = useInvoiceErrorText(invoice);
  const queryClient = useQueryClient();
  const [repriced, setRepriced] = useState<{ created: TopupCreated; content: string } | null>(null);
  // Số phải trả theo đơn vị nhỏ nhất của api (VND x 100, cent USD): đúng số trên nút.
  const listMinor = Math.round(amount * 100);
  const due = promo.quote?.payableMinor ?? listMinor;
  const amountLabel = (minor: number) => money(minor / 100);
  const draft = { credits, promoCode: promo.quote?.code, invoice: invoice.request(options.invoice) };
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

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setNoLink(false);
    setRepriced(null);
    if (promo.holdSubmit() || promo.checking) return;
    if (request.current?.content !== content) request.current = { content, id: crypto.randomUUID() };
    const requestId = request.current.id;
    create.mutate(
      { ...draft, requestId },
      {
        onSuccess: (created) => {
          if (!created.paymentUrl) {
            // Gửi lặp một đơn đã hết hạn thanh toán: api không đưa link nữa, cần đơn mới.
            request.current = null;
            setNoLink(true);
            return;
          }
          if (draft.promoCode) {
            rememberOrder('topup', draft.promoCode, { requestId, credits, amountMinor: created.order?.amountMinor ?? due, currency });
          }
          if (created.order?.amountMinor === due) {
            go(created.paymentUrl);
            return;
          }
          setRepriced({ created, content });
          // Giá nạp vừa đổi: đọc lại đơn giá. KHÔNG hỏi lại mã: lượt đang giữ cho chính đơn vừa tạo.
          void queryClient.invalidateQueries({ queryKey: TOPUP_OPTIONS_KEY });
        },
        // Mã vừa hết lượt, hay đang giữ cho đơn khác: hỏi giá lại để bỏ mức giảm và nói vì sao.
        onError: (error) => {
          if (error instanceof ApiError && error.code.startsWith('PROMO_')) promo.recheck();
        },
      },
    );
  }

  return (
    <form onSubmit={submit} className="grid items-start gap-5 lg:grid-cols-[minmax(0,1fr)_380px]">
      <div className="flex flex-col gap-5">
        <fieldset className={CARD}>
          <legend className="float-left mb-4 w-full text-base font-semibold">{t('step1')}</legend>
          <div className="clear-left grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-2 xl:grid-cols-3 2xl:grid-cols-5">
            {packages.map((option) => {
              const checked = option === credits;
              return (
                <label
                  key={option}
                  className={`relative flex cursor-pointer flex-col gap-2 rounded-[10px] border-[1.5px] bg-surface p-4 has-focus-visible:outline-2 has-focus-visible:outline-offset-2 has-focus-visible:outline-accent ${
                    checked ? 'border-primary shadow-[0_0_0_3px_var(--accent-track)]' : 'border-control hover:border-muted'
                  }`}
                >
                  <input
                    type="radio"
                    name="credits"
                    value={option}
                    checked={checked}
                    onChange={() => setCredits(option)}
                    className="absolute top-3 right-3 size-[18px] accent-[var(--primary)]"
                  />
                  <span className="pr-6">
                    <b className="num text-[26px] leading-none font-bold">{format.number(option)}</b>{' '}
                    <span className="text-[13px] text-muted">{t('credit')}</span>
                  </span>
                  {min && !min.exempt && option === min.periodCredits ? (
                    <span className="w-fit rounded-[5px] bg-site-orange-soft px-1.5 py-1 text-[11px] font-semibold text-site-orange-ink">
                      {t(min.period === 'YEAR' ? 'minYear' : 'minMonth')}
                    </span>
                  ) : null}
                  <span className="num mt-auto text-[13px] font-semibold">{t('vnd', { amount: money(option * unit) })}</span>
                </label>
              );
            })}
          </div>
          <p className="num mt-4 text-[13px] text-muted">{t('rate', { price: money(unit) })}</p>
        </fieldset>

        <fieldset className={CARD}>
          <legend className="float-left mb-4 w-full text-base font-semibold">{t('step2')}</legend>
          {/* Một cổng theo nước thanh toán của trung tâm (VNPAY hoặc PayPal): hiện như lựa chọn đã chọn sẵn để người dùng biết sẽ sang trang nào. */}
          <div className="clear-left flex items-center gap-3 rounded-[10px] border-[1.5px] border-primary p-3.5 shadow-[0_0_0_3px_var(--accent-track)] sm:max-w-[420px]">
            <span aria-hidden="true" className="grid h-7 w-10 shrink-0 place-items-center rounded-md bg-raised text-xs font-extrabold text-accent">
              {paypal ? 'PP' : 'VN'}
            </span>
            <span>
              <b className="block text-sm font-semibold">{paypal ? 'PayPal' : 'VNPAY'}</b>
              <span className="block text-xs text-muted">{paypal ? t('paypalHint') : t('vnpayHint')}</span>
            </span>
          </div>
        </fieldset>

        {options.invoice?.available ? (
          <div className={CARD}>
            <InvoiceSection options={options.invoice} draft={invoice} error={create.error} onFix={create.reset} />
          </div>
        ) : null}
      </div>

      <section aria-labelledby="topup-summary" className={`${CARD} lg:sticky lg:top-6`}>
        <h2 id="topup-summary" className="text-base font-semibold">
          {t('summary')}
        </h2>
        <dl className="mt-3 text-sm">
          <div className="flex items-baseline justify-between py-2">
            <dt className="text-muted">{t('package')}</dt>
            <dd className="num font-semibold">{t('credits', { credits: format.number(credits) })}</dd>
          </div>
          <div className="flex items-baseline justify-between py-2">
            <dt className="text-muted">{t('unitPrice')}</dt>
            <dd className="num font-semibold">{t('perCredit', { price: money(unit) })}</dd>
          </div>
          <div className="flex items-baseline justify-between py-2">
            <dt className="text-muted">{t('balanceAfter')}</dt>
            <dd className="num font-semibold">{t('credits', { credits: format.number(balanceAfter) })}</dd>
          </div>
        </dl>
        <div className="mt-2 flex flex-col gap-3">
          <PromoField promo={promo} />
          <EarlierOrderNotice
            promo={promo}
            scope="topup"
            resume={async (earlier, code) => (await createTopup({ credits: earlier.credits, requestId: earlier.requestId, promoCode: code })).paymentUrl}
          />
          {discounted ? <DiscountLines code={discounted.code} list={amountLabel(discounted.list)} discount={amountLabel(discounted.discount)} /> : null}
        </div>
        <dl className="text-sm">
          <div className="mt-3 flex items-baseline justify-between border-t border-dashed border-control pt-3.5">
            <dt className="font-semibold">{t('total')}</dt>
            <dd className="num text-[26px] font-bold">{t('vnd', { amount: amountLabel(newAmount ?? due) })}</dd>
          </div>
        </dl>

        {create.isError ? (
          <div className="mt-4">
            <Notice tone="error">{create.error instanceof ApiError && create.error.code.startsWith('PROMO_') ? promoErrorText(create.error) : invoiceErrorText(create.error)}</Notice>
          </div>
        ) : null}
        {noLink ? (
          <div className="mt-4">
            <Notice tone="error">{t('noLink')}</Notice>
          </div>
        ) : null}

        {newPrice?.paymentUrl ? (
          <div className="mt-4 flex flex-col gap-3">
            <Notice tone="warning">{t('repriced', { amount: amountLabel(newPrice.order?.amountMinor ?? 0) })}</Notice>
            <Button variant="credit" pending={leaving} onClick={() => go(newPrice.paymentUrl!)} className="h-12 w-full text-[15px]">
              {t('pay', { amount: amountLabel(newPrice.order?.amountMinor ?? 0) })}
            </Button>
          </div>
        ) : (
          <Button type="submit" variant="credit" pending={create.isPending || leaving} disabled={promo.checking} className="mt-5 h-12 w-full text-[15px]">
            {t('pay', { amount: amountLabel(due) })}
          </Button>
        )}
        <p className="mt-3 text-[13px] text-muted">{paypal ? t('redirectHintPaypal') : t('redirectHint')}</p>
        <p className="mt-2 text-[13px] text-muted">{t('once')}</p>
      </section>
    </form>
  );
}
