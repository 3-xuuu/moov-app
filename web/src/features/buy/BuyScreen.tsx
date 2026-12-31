'use client';

import { keepPreviousData, useMutation, useQuery } from '@tanstack/react-query';
import { useFormatter, useLocale, useTranslations } from 'next-intl';
import { useRouter } from 'next/navigation';
import { useId, useMemo, useRef, useState, useSyncExternalStore, type FormEvent } from 'react';
import { InvoiceSection, useInvoiceErrorText } from '@/features/invoice/ui/BuyerInvoice';
import { useInvoiceDraft, type InvoiceOptions } from '@/features/invoice/useInvoiceDraft';
import { DiscountLines, PromoField, usePromoErrorText } from '@/features/promo/ui/PromoField';
import { usePromo, type PromoQuote } from '@/features/promo/usePromo';
import { useStudentMe } from '@/features/student/ui/useStudentMe';
import { defaultLocale, isLocale } from '@/i18n/config';
import { ErrorNotice } from '@/shared/ui/ErrorNotice';
import { LanguageOptions } from '@/shared/ui/languageChoice';
import { api, ApiError, isApiError } from '@/shared/api/http';
import { COUNTRY_CODES, countryName, guessCountry } from '@/shared/countries';
import { cheapestFor, formatUsd, paysInUsd } from '@/shared/price';
import { useConsentLinks } from '@/shared/ui/LegalLinks';
import { Notice } from '@/shared/ui/Notice';
import { isUsdProvider, placeOrder, PROVIDER_ORDER, saveOrder, type CreatedOrder, type HeldCourse, type OrderRequest, type Provider, type PublicOrder, type PublicProduct } from './buyApi';
import { CancelledNotice, SavedUnpaidOrders } from './SavedUnpaidOrders';
import { SessionUnknown } from './SessionUnknown';

const FOCUS = 'focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy';
const BTN = `inline-flex min-h-14 w-full items-center justify-center rounded-2xl bg-site-orange px-7 py-2 text-lg font-bold text-site-night shadow-[0_5px_0_var(--site-orange-edge)] active:translate-y-px active:shadow-[0_3px_0_var(--site-orange-edge)] disabled:opacity-60 ${FOCUS}`;
const noopSubscribe = () => () => undefined;

/** Nước đoán cho ô chọn: `?country=` từ trang khoá (cookie của trang Moov không sang host của trung tâm), rồi múi giờ và ngôn ngữ máy. */
function guessedCountry(): string {
  const fromUrl = new URLSearchParams(window.location.search).get('country')?.toUpperCase();
  if (fromUrl && COUNTRY_CODES.includes(fromUrl)) return fromUrl;
  return guessCountry(Intl.DateTimeFormat().resolvedOptions().timeZone, navigator.languages);
}

/** `?course=` và `?product=` của nút "Mua ngay" (`buyHref`): khoá phụ huynh vừa bấm, và gói đã thấy giá nếu biết. */
const courseFromUrl = (): string => new URLSearchParams(window.location.search).get('course') ?? '';
const productFromUrl = (): string => new URLSearchParams(window.location.search).get('product') ?? '';

/** Gói rẻ nhất có khoá này: đúng gói mà thẻ khoá ở trang tìm khoá đang ghi giá (`CourseStoreService.search`). */
function cheapestWith(courseId: string, products: PublicProduct[], inUsd: boolean): PublicProduct | undefined {
  return cheapestFor(inUsd, products.filter((p) => p.courseDetails?.some((c) => c.id === courseId)));
}

/**
 * Trang mua khoá của trung tâm (Figma V6-01, V6-02): phụ huynh chọn gói, điền email, chọn cách trả tiền rồi sang trang đơn. Không cần đăng nhập; đang đăng nhập
 * thì gói gồm toàn khoá em đã có không mua được. Mỗi lần
 * mở trang sinh một `requestId`: bấm đúp hay mạng lỗi gửi lại thì api trả lại đúng đơn đó, không tạo đơn thứ hai.
 */
export function BuyScreen() {
  const t = useTranslations('buy');
  const format = useFormatter();
  const locale = useLocale();
  const router = useRouter();
  const consent = useConsentLinks();
  const formId = useId();
  // requestId đi cùng nội dung đơn (gói, cách trả, email, ngôn ngữ thư, tên bé, mã giảm giá, thông tin hoá đơn): đổi một trong số đó là đơn khác nên cấp requestId
  // mới, nếu không api trả lại đơn cũ (hoặc 409 IDEMPOTENCY_KEY_REUSED) khi phụ huynh quay lại từ trang cổng thanh toán rồi đổi ý. Giữ nguyên nội dung thì gửi
  // lại ra đúng đơn cũ. Chỉ nằm trong bộ nhớ.
  const request = useRef<{ content: string; id: string } | null>(null);
  // Đơn vừa tạo có số tiền khác số đã hiện (giá vừa đổi): nói rõ rồi mới đưa đi trả.
  const [repriced, setRepriced] = useState<{ created: CreatedOrder; content: string } | null>(null);

  // Tên và mô tả khoá theo tiếng giao diện (api lùi về tiếng Anh, rồi chữ gốc): tiếng nằm trong key để mỗi tiếng một bản nhớ. Đổi tiếng giữa chừng thì
  // giữ danh sách cũ trong lúc tải, không thì form tháo ra và mất chữ phụ huynh đã gõ.
  const products = useQuery({ queryKey: ['public', 'shop', 'products', locale], queryFn: () => api.get<PublicProduct[]>(`/api/public/shop/products?lang=${encodeURIComponent(locale)}`), placeholderData: keepPreviousData });
  const methods = useQuery({ queryKey: ['public', 'shop', 'methods'], queryFn: () => api.get<string[]>('/api/public/shop/payment-methods') });

  // Đang đăng nhập trên máy này: khoá em đã có thì không cho mua lại, dù email nhận mã là email khác (không hoàn tiền, và mã không kích hoạt được).
  const me = useStudentMe();
  const studentId = me.data?.student?.id;
  const held = useQuery({
    queryKey: ['student', 'course-store', 'held', studentId],
    queryFn: () => api.get<HeldCourse[]>('/api/student/course-store/held'),
    enabled: studentId !== undefined,
  });
  const checkingOwned = me.isPending || (studentId !== undefined && held.isPending);
  // Không hỏi được ai đang đăng nhập (mạng, api lỗi): đặt đơn như khách là bỏ qua bước kiểm tra trên, nên chờ thử lại.
  const sessionUnknown = me.isError && !me.data;
  /** Gói mà em đã có đủ mọi khoá: khoá tới hạn sớm nhất. Còn một khoá chưa có thì gói vẫn mua được. */
  const heldOf = (p: PublicProduct): HeldCourse | null => {
    const mine = (p.courseDetails ?? []).map((c) => held.data?.find((h) => h.courseId === c.id));
    if (mine.length === 0 || mine.some((h) => !h)) return null;
    return (mine as HeldCourse[]).reduce((a, b) => ((a.accessEnd ?? '') <= (b.accessEnd ?? '') ? a : b));
  };
  // Có giờ: lúc mở gia hạn tính theo giờ hết hạn, chỉ ghi ngày thì sáng hôm đó vẫn bị chặn mà không hiểu vì sao.
  const moment = (iso?: string) => (iso ? format.dateTime(new Date(iso), { hour: '2-digit', minute: '2-digit', day: '2-digit', month: '2-digit', year: 'numeric' }) : '');
  const day = (iso?: string) => (iso ? format.dateTime(new Date(iso), { day: '2-digit', month: '2-digit', year: 'numeric' }) : '');

  const [selected, setSelected] = useState<string | null>(null);
  const [email, setEmail] = useState('');
  const [child, setChild] = useState('');
  const [mailLocale, setMailLocale] = useState<string>(isLocale(locale) ? locale : defaultLocale);
  const [provider, setProvider] = useState<Provider | null>(null);
  const [agreed, setAgreed] = useState(false);
  const [touched, setTouched] = useState(false);

  // Nước chỉ hỏi khi có gói giới hạn nước; chưa biết thì ẩn gói giới hạn (api cũng từ chối đơn thiếu nước).
  const guessed = useSyncExternalStore(noopSubscribe, guessedCountry, () => '');
  const [pickedCountry, setPickedCountry] = useState<string | null>(null);
  const country = pickedCountry ?? guessed;
  const restricted = (products.data ?? []).some((p) => p.countries);
  const sellable = useMemo(() => (products.data ?? []).filter((p) => !p.countries || p.countries.includes(country)), [products.data, country]);
  const trials = useMemo(() => sellable.filter((p) => p.kind === 'TRIAL'), [sellable]);
  const list = useMemo(() => sellable.filter((p) => p.kind !== 'TRIAL'), [sellable]);
  // Loại tiền khi khách chưa chọn cách trả: ngoài Việt Nam là USD nếu trung tâm có cổng USD; trung tâm chỉ có cổng USD thì ai cũng trả USD.
  const accepted = PROVIDER_ORDER.filter((p) => (methods.data ?? []).includes(p));
  const defaultUsd = accepted.some(isUsdProvider) && (paysInUsd(country) || accepted.every(isUsdProvider));
  const wantedCourse = useSyncExternalStore(noopSubscribe, courseFromUrl, () => '');
  const wantedProduct = useSyncExternalStore(noopSubscribe, productFromUrl, () => '');
  const picked = list.find((p) => p.id === selected) ?? list.find((p) => p.id === wantedProduct) ?? cheapestWith(wantedCourse, list, defaultUsd) ?? null;
  // Khoá vừa bấm không còn bán (hay không bán ở nước đang chọn): phụ huynh phải tự chọn gói. Chọn sẵn gói đầu là để họ trả tiền nhầm khoá, mà không hoàn tiền.
  const mustPick = picked === null && wantedCourse !== '';
  // Khoá chỉ mở học thử: có bán, nhưng ở phần học thử đầu trang, nên không được báo là không bán rồi mời mua khoá khác.
  const onlyTrial = mustPick && trials.some((p) => p.courseDetails?.some((c) => c.id === wantedCourse));
  // Link quảng cáo (`?product=` hay `?course=` của gói học thử): mở sẵn form của gói đó.
  const wantedTrial = trials.find((p) => p.id === wantedProduct) ?? trials.find((p) => p.courseDetails?.some((c) => c.id === wantedCourse)) ?? null;
  // Học thử đứng đầu trang, trừ khi phụ huynh vừa bấm mua một gói trả tiền. Chỉ xét URL, không xét gói đang chọn: bấm đổi gói mà trang nhảy là bấm nhầm.
  const wantsPaid = list.some((p) => p.id === wantedProduct || p.courseDetails?.some((c) => c.id === wantedCourse));
  const trialsFirst = trials.length > 0 && (wantedTrial !== null || !wantsPaid);
  // Gói chọn sẵn đã hiện ra thì giữ nguyên: `held` tải lại (vừa có khoá ở máy khác) mà tự nhảy sang gói kế thì lần bấm sau trả tiền cho khoá khác.
  const [offeredId, setOfferedId] = useState<string | null>(null);
  const offered = list.find((p) => p.id === offeredId) ?? list.find((p) => !heldOf(p)) ?? list[0] ?? null;
  if (offered?.id && offered.id !== offeredId && !checkingOwned && !sessionUnknown) setOfferedId(offered.id);
  const product = picked ?? offered;
  const owned = product && !mustPick ? heldOf(product) : null;
  // Cách trả tiền dùng được cho gói đang chọn: PayPal cần giá USD của gói. Chưa chọn thì khách ngoài Việt Nam được chọn sẵn cổng USD,
  // khách còn lại cách trả VND; trung tâm chỉ có một loại thì lấy loại đó.
  const available = accepted.filter((p) => !isUsdProvider(p) || (product?.priceUsdCents ?? 0) > 0);
  const chosen: Provider | null = provider && available.includes(provider) ? provider : (available.find((p) => isUsdProvider(p) === defaultUsd) ?? available[0] ?? null);

  const money = (vnd: number) => format.number(vnd, { style: 'currency', currency: 'VND', maximumFractionDigits: 0 });
  const priceLabel = (p: PublicProduct, via: Provider | null) => (isUsdProvider(via) ? formatUsd(p.priceUsdCents ?? 0) : money(p.priceVnd ?? 0));

  // Danh sách gói hiện cùng loại tiền khách sẽ trả: theo cách trả đã chọn, chưa chọn thì theo cách trả được chọn sẵn. Gói chưa có giá USD vẫn hiện VND.
  const listInUsd = provider ? isUsdProvider(provider) : defaultUsd;
  const showsUsd = (p: PublicProduct) => listInUsd && (p.priceUsdCents ?? 0) > 0;

  const promo = usePromo(product?.id && chosen && !mustPick ? [product.id, chosen] : null, (code) =>
    api.post<PromoQuote>('/api/public/shop/promo-quote', { productId: product!.id, provider: chosen, code }),
  );
  const promoErrorText = usePromoErrorText();
  const invoiceOptions = useQuery({ queryKey: ['public', 'shop', 'invoice-options'], queryFn: () => api.get<InvoiceOptions>('/api/public/shop/invoice-options') });
  const invoice = useInvoiceDraft();
  const invoiceErrorText = useInvoiceErrorText(invoice);
  // Đơn vừa huỷ từ ô "mở hay huỷ", kèm mã lúc đó: lời báo ở lại tới khi người mua đổi mã hay đặt đơn.
  const [cancelled, setCancelled] = useState<{ order: PublicOrder; code: string } | null>(null);
  if (cancelled && promo.draft.trim().toUpperCase() !== cancelled.code) setCancelled(null);

  // Số phải trả, đơn vị nhỏ nhất của api: đúng số trên nút trả tiền.
  const listDue = isUsdProvider(chosen) ? (product?.priceUsdCents ?? 0) : (product?.priceVnd ?? 0) * 100;
  const due = promo.quote?.payableMinor ?? listDue;
  const amountLabel = (minor: number) => (isUsdProvider(chosen) ? formatUsd(minor) : money(minor / 100));

  const draft: Omit<OrderRequest, 'requestId'> = {
    productId: product?.id ?? '',
    email: email.trim(),
    childName: child.trim() || undefined,
    locale: mailLocale,
    provider: chosen ?? '',
    acceptTerms: agreed,
    country: restricted && country ? country : undefined,
    promoCode: promo.quote?.code,
    invoice: invoice.request(invoiceOptions.data),
  };
  const content = JSON.stringify(draft);

  const go = (created: CreatedOrder) => {
    // Cổng thanh toán (VNPAY, PayPal, Stripe): sang trang của cổng; cổng đưa khách về trang đơn. Chuyển khoản: thẳng tới trang đơn có mã QR.
    if (created.paymentUrl) window.location.assign(created.paymentUrl);
    else router.push(`/buy/orders/${created.id}`);
  };

  const place = useMutation({
    mutationFn: async (sent: { body: OrderRequest; due: number; content: string }) => placeOrder(sent.body, studentId !== undefined),
    // Thân đơn có thể mang thông tin hoá đơn: không giữ lại trong bộ nhớ đệm.
    gcTime: 0,
    // Em vừa có khoá này ở máy khác, hay phiên vừa hết: tải lại để trang hiện đúng. Mã vừa hết lượt: hỏi giá lại để bỏ mức giảm.
    onError: (error) => {
      if (isApiError(error, 'COURSE_ALREADY_OWNED')) void held.refetch();
      if (isApiError(error, 'UNAUTHENTICATED')) void me.refetch();
      if (error instanceof ApiError && error.code.startsWith('PROMO_')) promo.recheck();
    },
    onSuccess: (created, sent) => {
      saveOrder(created.id!, { token: created.accessToken!, request: sent.body });
      if (created.amountMinor === sent.due) {
        go(created);
        return;
      }
      setRepriced({ created, content: sent.content });
      // Giá gói vừa đổi: đọc lại để danh sách gói và lần đặt sau theo giá mới. KHÔNG hỏi lại mã: lượt đang giữ cho chính đơn vừa tạo.
      void products.refetch();
    },
  });
  const newPrice = repriced && repriced.content === content ? repriced.created : null;

  if (products.isPending || methods.isPending) {
    return <p role="status" className="text-site-muted">{t('order.loading')}</p>;
  }
  // Chỉ chặn cả trang khi CHƯA có dữ liệu: lượt đọc lại hỏng (mạng chập chờn) không được nuốt form đang điền hay nút "tiếp tục trả".
  if (!products.data || !methods.data) {
    return (
      <div className="flex flex-col items-start gap-3">
        <ErrorNotice error={products.error ?? methods.error} />
        <button type="button" onClick={() => { void products.refetch(); void methods.refetch(); }} className={`h-11 rounded-xl px-4 font-semibold text-site-navy underline ${FOCUS}`}>
          {t('retry')}
        </button>
      </div>
    );
  }
  // Gói học thử tính cả ở nước khác: không cần cách trả tiền, chỉ cần chọn đúng nước.
  const anyTrial = (products.data ?? []).some((p) => p.kind === 'TRIAL');
  // Nước còn quyết định loại tiền và cổng chọn sẵn: gói có giá USD thì cũng phải đổi được nước đoán sai.
  const countryField = restricted || list.some((p) => p.priceUsdCents) ? <CountryField value={country} onChange={setPickedCountry} /> : null;
  // Gói có đó nhưng không gói nào bán ở nước đang chọn: giữ ô chọn nước để đổi được.
  if (restricted && sellable.length === 0 && ((methods.data ?? []).length > 0 || anyTrial)) {
    return (
      <div className="flex max-w-[560px] flex-col gap-5">
        <h1 className="font-display text-3xl leading-tight font-bold sm:text-4xl">{t('title')}</h1>
        {countryField}
        <p className="text-site-text-2">{t(country ? 'country.none' : 'country.choose')}</p>
      </div>
    );
  }
  // Chưa có cách trả tiền nào và cũng không có học thử: cửa hàng đóng. Có học thử thì vẫn mở phần học thử (không cần thanh toán).
  if ((methods.data ?? []).length === 0 && trials.length === 0) {
    return (
      <div className="flex max-w-[560px] flex-col gap-3">
        <h1 className="font-display text-3xl font-bold">{t('closedTitle')}</h1>
        <p className="text-site-text-2">{t('closed')}</p>
        {anyTrial ? countryField : null}
      </div>
    );
  }
  const trialSection = trials.length > 0 ? <TrialSection trials={trials} country={restricted ? country : ''} initialOpen={wantedTrial?.id ?? null} /> : null;
  if ((list.length === 0 || !product || (methods.data ?? []).length === 0) && trials.length > 0) {
    return (
      <div className="flex flex-col gap-8">
        <h1 className="font-display text-3xl leading-tight font-bold sm:text-4xl">{t('title')}</h1>
        {countryField}
        {trialSection}
      </div>
    );
  }
  if (list.length === 0 || !product) {
    return <p className="text-site-text-2">{t('empty')}</p>;
  }

  const listPrice = (product.listPriceVnd ?? 0) > (product.priceVnd ?? 0) ? product.listPriceVnd! : null;
  const quote = promo.quote;
  const emailOk = /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email.trim());
  const canPay = !mustPick && !owned && !checkingOwned && !sessionUnknown && emailOk && agreed && chosen !== null && !promo.checking && !place.isPending;

  const onSubmit = (event: FormEvent) => {
    event.preventDefault();
    setTouched(true);
    if (promo.holdSubmit() || !canPay) return;
    if (request.current?.content !== content) request.current = { content, id: crypto.randomUUID() };
    setRepriced(null);
    setCancelled(null);
    place.mutate({ body: { ...draft, requestId: request.current.id }, due, content });
  };
  // Mã hết lượt (báo lúc hỏi giá hay lúc đặt): có thể chính đơn chưa trả của người mua đang giữ lượt đó.
  const noUseLeft = (error: unknown) => isApiError(error, 'PROMO_ALREADY_USED') || isApiError(error, 'PROMO_USED_UP');
  const usedCode = noUseLeft(promo.error) ? promo.applied : noUseLeft(place.error) ? (place.variables?.body.promoCode ?? null) : null;
  // Đơn vừa tạo khác giá đã hiện: mọi dòng tiền bên dưới theo ĐƠN đó, không theo báo giá cũ.
  const newAmount = newPrice?.amountMinor ?? null;
  const discounted = newPrice
    ? newPrice.promoCode
      ? { code: newPrice.promoCode, list: (newPrice.amountMinor ?? 0) + (newPrice.discountMinor ?? 0), discount: newPrice.discountMinor ?? 0 }
      : null
    : quote
      ? { code: quote.code ?? '', list: quote.listMinor ?? 0, discount: quote.discountMinor ?? 0 }
      : null;

  const heading = <h1 className="font-display text-3xl leading-tight font-bold sm:text-4xl">{t('title')}</h1>;

  return (
    <div className="flex flex-col gap-12">
    {trialsFirst ? (
      <div className="flex flex-col gap-6">
        {heading}
        {/* Có gói giới hạn nước thì nước quyết định học thử có hiện không: ô chọn nước phải đứng trước. */}
        {restricted ? countryField : null}
        {trialSection}
      </div>
    ) : null}
    <form onSubmit={onSubmit} noValidate className="grid gap-8 lg:grid-cols-[minmax(0,1fr)_380px] lg:items-start">
      <div className="flex min-w-0 flex-col gap-8">
        <div>
          {trialsFirst ? null : heading}
          <p className={`${trialsFirst ? '' : 'mt-3 '}max-w-[560px] text-lg text-site-text-2`}>{t('lead')}</p>
        </div>

        {trialsFirst && restricted ? null : countryField}

        <fieldset className="flex flex-col gap-3">
          <legend className="mb-1 font-display text-xl font-bold">{t('product.chooseTitle')}</legend>
          {mustPick ? <Notice tone={onlyTrial ? 'info' : 'error'}>{t(onlyTrial ? 'product.trialAbove' : 'product.courseGone')}</Notice> : null}
          {list.map((p) => {
            const on = !mustPick && p.id === product.id;
            const has = heldOf(p);
            return (
              <label key={p.id} className={`flex min-h-16 cursor-pointer items-center gap-4 rounded-2xl px-4 py-3 ${on ? 'bg-site-navy text-white' : 'bg-site-paper-2 text-site-text'} has-[:focus-visible]:outline-3 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-site-navy`}>
                <input type="radio" name={`${formId}-product`} checked={on} onChange={() => setSelected(p.id!)} className="size-5 flex-none accent-site-orange" />
                <span className="min-w-0 flex-1">
                  <span className="block text-base font-bold">{p.name}</span>
                  <span className={`block text-sm ${on ? 'text-white/80' : 'text-site-muted'}`}>
                    {p.kind === 'COMBO' ? `${t('product.combo')} · ` : ''}
                    {t('product.learnFor', { months: p.durationMonths ?? 0 })}
                    {p.kind === 'COMBO' && (p.courses ?? []).length > 0 ? ` · ${t('product.includes', { courses: (p.courses ?? []).join(', ') })}` : ''}
                  </span>
                  {p.description ? <span className={`mt-1 block text-sm ${on ? 'text-white/90' : 'text-site-text-2'}`}>{p.description}</span> : null}
                  {has ? <span className="num mt-1 block text-sm font-bold">{t('owned.badge', { date: day(has.accessEnd) })}</span> : null}
                </span>
                <span className="num flex-none text-right text-lg font-bold">
                  {showsUsd(p) ? formatUsd(p.priceUsdCents ?? 0) : priceLabel(p, null)}
                  {!showsUsd(p) && (p.listPriceVnd ?? 0) > (p.priceVnd ?? 0) ? <s className={`block text-sm font-normal ${on ? 'text-white/70' : 'text-site-muted'}`}>{money(p.listPriceVnd ?? 0)}</s> : null}
                </span>
              </label>
            );
          })}
        </fieldset>

        <section className="flex flex-col gap-4">
          <h2 className="font-display text-xl font-bold">{t('form.parentTitle')}</h2>
          <Field label={t('form.email')} hint={t('form.emailHint')} error={touched && !emailOk ? t('errors.INVALID_EMAIL') : undefined}>
            <input type="email" inputMode="email" autoComplete="email" required value={email} onChange={(e) => setEmail(e.target.value)} className={INPUT} maxLength={254} />
          </Field>
          <div className="grid gap-4 sm:grid-cols-2">
            <Field label={t('form.child')}>
              <input type="text" autoComplete="off" value={child} onChange={(e) => setChild(e.target.value)} className={INPUT} maxLength={60} />
            </Field>
            <Field label={t('form.language')}>
              <select value={mailLocale} onChange={(e) => setMailLocale(e.target.value)} className={INPUT}>
                <LanguageOptions />
              </select>
            </Field>
          </div>
        </section>

        <fieldset className="flex flex-col gap-3">
          <legend className="mb-1 font-display text-xl font-bold">{t('form.payTitle')}</legend>
          {available.map((p) => {
            const on = p === chosen;
            return (
              <label key={p} className={`flex min-h-16 cursor-pointer items-center gap-4 rounded-2xl px-4 py-3 ${on ? 'bg-site-navy text-white' : 'bg-site-paper-2 text-site-text'} has-[:focus-visible]:outline-3 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-site-navy`}>
                <input type="radio" name={`${formId}-pay`} checked={on} onChange={() => setProvider(p)} className="size-5 flex-none accent-site-orange" />
                <span className="min-w-0 flex-1">
                  <span className="block text-base font-bold">{t(`form.methods.${p}.title`)}</span>
                  <span className={`block text-sm ${on ? 'text-white/80' : 'text-site-muted'}`}>{t(`form.methods.${p}.hint`)}</span>
                </span>
              </label>
            );
          })}
        </fieldset>

        <InvoiceSection options={invoiceOptions.data} draft={invoice} error={place.error} onFix={place.reset} />

        <label className="flex cursor-pointer items-start gap-3 text-base">
          <input type="checkbox" checked={agreed} onChange={(e) => setAgreed(e.target.checked)} className="mt-1 size-6 flex-none accent-site-navy" />
          <span>{t.rich('form.terms', consent.tags)}</span>
        </label>
        {touched && !agreed ? <Notice tone="error">{t('form.needTerms')}</Notice> : null}
      </div>

      <aside className="flex flex-col gap-4 rounded-3xl bg-site-paper-2 p-6 lg:sticky lg:top-6" aria-label={t('form.summaryTitle')}>
        <h2 className="font-display text-xl font-bold">{t('form.summaryTitle')}</h2>
        {mustPick ? (
          <p className="text-base text-site-text-2">{t('product.pickFirst')}</p>
        ) : (
          <>
            <p className="text-base font-bold">{product.name}</p>
            <PromoField promo={promo} />
            {discounted ? (
              <DiscountLines code={discounted.code} list={amountLabel(discounted.list)} discount={amountLabel(discounted.discount)} />
            ) : !newPrice && listPrice && !isUsdProvider(chosen) ? (
              <>
                <Line label={t('form.listPrice')} value={money(listPrice)} />
                <Line label={t('form.discount')} value={`−${money(listPrice - (product.priceVnd ?? 0))}`} />
              </>
            ) : null}
            <div className="flex items-baseline justify-between gap-3 text-lg font-bold">
              <span>{t('form.total')}</span>
              <span className="num text-2xl">{newAmount !== null ? amountLabel(newAmount) : chosen ? amountLabel(due) : priceLabel(product, chosen)}</span>
            </div>
            {owned ? (
              <Notice tone="error">
                {t(product.kind === 'COMBO' ? 'owned.combo' : 'owned.text', { contact: me.data?.student?.contact ?? '', date: day(owned.accessEnd), renewFrom: moment(owned.renewFrom) })}
              </Notice>
            ) : sessionUnknown ? (
              <SessionUnknown onRetry={() => void me.refetch()} />
            ) : place.isError ? (
              <ErrorNotice
                error={place.error}
                message={
                  isApiError(place.error, 'UNAUTHENTICATED')
                    ? t('session.lost')
                    : place.error instanceof ApiError && place.error.code.startsWith('PROMO_')
                      ? promoErrorText(place.error)
                      : invoiceErrorText(place.error)
                }
              />
            ) : null}
            {cancelled ? <CancelledNotice order={cancelled.order} /> : null}
            {usedCode ? (
              <SavedUnpaidOrders
                code={usedCode}
                onCancelled={(orderId, order) => {
                  setCancelled({ order, code: usedCode });
                  request.current = null;
                  // Đơn vừa huỷ có thể chính là đơn đang mời "tiếp tục trả" (giá đổi lúc đặt): bỏ, không thì đổi form về như cũ lại thấy nút trả cho đơn đã huỷ.
                  if (repriced?.created.id === orderId) setRepriced(null);
                  // Lỗi "hết lượt" của lần đặt trước đã cũ; còn hết lượt thật thì lượt hỏi lại giá báo lại.
                  place.reset();
                  promo.recheck();
                }}
              />
            ) : null}
            {newPrice ? (
              <>
                <Notice tone="warning">{t('form.repriced', { amount: amountLabel(newPrice.amountMinor ?? 0) })}</Notice>
                <button type="button" onClick={() => go(newPrice)} className={BTN}>
                  {t('form.continuePay', { amount: amountLabel(newPrice.amountMinor ?? 0) })}
                </button>
              </>
            ) : (
              <button type="submit" disabled={chosen === null || owned !== null || checkingOwned || sessionUnknown || promo.checking || place.isPending} aria-busy={place.isPending || undefined} className={BTN}>
                {chosen === 'BANK_QR' ? t('form.payTransfer', { amount: amountLabel(due) }) : t('form.pay', { amount: chosen ? amountLabel(due) : priceLabel(product, chosen) })}
              </button>
            )}
            <p className="text-sm text-site-muted">{t('form.fine', { months: product.durationMonths ?? 0 })}</p>
          </>
        )}
      </aside>
    </form>
    {trialsFirst ? null : trialSection}
    </div>
  );
}

/**
 * Học thử miễn phí (K4b): phụ huynh chỉ nhập email, không thanh toán; mã học thử gửi ngay vào email và hiện ở trang đơn. Mỗi email một lần cho mỗi sản phẩm học thử.
 * Gửi lặp cùng `requestId` (bấm đúp, mạng lỗi) trả đúng đơn đó.
 */
function TrialSection({ trials, country, initialOpen }: { trials: PublicProduct[]; country: string; initialOpen: string | null }) {
  const t = useTranslations('buy.trial');
  const consent = useConsentLinks();
  const router = useRouter();
  const locale = useLocale();
  const [open, setOpen] = useState<string | null>(initialOpen);
  // Như ở BuyScreen: đổi sản phẩm, email hay tên bé là đơn khác nên cấp requestId mới.
  const [requestId, setRequestId] = useState(() => crypto.randomUUID());
  const renewRequest = () => setRequestId(crypto.randomUUID());
  const [email, setEmail] = useState('');
  const [child, setChild] = useState('');
  const [agreed, setAgreed] = useState(false);
  const emailOk = /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email.trim());

  const start = useMutation({
    mutationFn: async (productId: string) => {
      const request: OrderRequest = { productId, email: email.trim(), childName: child.trim() || undefined, locale: isLocale(locale) ? locale : defaultLocale, provider: 'FREE', acceptTerms: agreed, requestId, country: country || undefined };
      const created = await api.post<CreatedOrder>('/api/public/shop/trials', request);
      return { created, request };
    },
    onSuccess: ({ created, request }) => {
      saveOrder(created.id!, { token: created.accessToken!, request });
      router.push(`/buy/orders/${created.id}`);
    },
  });

  return (
    <section aria-labelledby="trial-title" className="flex flex-col gap-5 rounded-3xl bg-site-navy p-5 sm:p-8">
      <div className="text-white">
        <h2 id="trial-title" className="font-display text-3xl leading-tight font-bold sm:text-4xl">{t('title')}</h2>
        <p className="mt-2 max-w-[640px] text-lg">{t('lead')}</p>
      </div>
      {trials.map((p) => (
        <div key={p.id} className="flex flex-col gap-5 rounded-2xl bg-white p-5 text-site-text">
          <div className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between sm:gap-8">
            <div className="min-w-0">
              <p className="text-xl font-bold">{p.name}</p>
              {p.description ? <p className="text-site-text-2">{p.description}</p> : null}
            </div>
            <button type="button" aria-expanded={open === p.id} onClick={() => { setOpen(open === p.id ? null : p.id!); renewRequest(); }} className={open === p.id ? `inline-flex min-h-12 flex-none items-center justify-center rounded-2xl bg-site-lift px-5 font-semibold text-site-night ${FOCUS}` : `${BTN} sm:w-auto sm:flex-none`}>
              {t('cta')}
            </button>
          </div>
          {open === p.id ? (
            <form
              noValidate
              onSubmit={(event) => {
                event.preventDefault();
                if (emailOk && agreed) start.mutate(p.id!);
              }}
              className="flex flex-col gap-3"
            >
              <Field label={t('email')} hint={t('emailHint')}>
                <input type="email" inputMode="email" autoComplete="email" required value={email} onChange={(e) => { setEmail(e.target.value); renewRequest(); }} className={INPUT} maxLength={254} />
              </Field>
              <Field label={t('child')}>
                <input type="text" autoComplete="off" value={child} onChange={(e) => { setChild(e.target.value); renewRequest(); }} className={INPUT} maxLength={60} />
              </Field>
              <label className="flex cursor-pointer items-start gap-3 text-base">
                <input type="checkbox" checked={agreed} onChange={(e) => setAgreed(e.target.checked)} className="mt-1 size-6 flex-none accent-site-navy" />
                <span>{t.rich('terms', consent.tags)}</span>
              </label>
              {start.isError ? <ErrorNotice error={start.error} /> : null}
              <button type="submit" disabled={!emailOk || !agreed || start.isPending} aria-busy={start.isPending || undefined} className={BTN}>
                {t('submit')}
              </button>
            </form>
          ) : null}
        </div>
      ))}
    </section>
  );
}

/** "Bạn ở nước nào": chỉ có khi trung tâm có gói giới hạn nước. */
function CountryField({ value, onChange }: { value: string; onChange: (code: string) => void }) {
  const t = useTranslations('buy.country');
  const locale = useLocale();
  const options = COUNTRY_CODES.map((code) => ({ code, name: countryName(code, locale) })).sort((a, b) => a.name.localeCompare(b.name, locale));
  return (
    <div className="max-w-[360px]">
      <Field label={t('label')} hint={t('hint')}>
        <select value={value} onChange={(e) => onChange(e.target.value)} className={INPUT}>
          <option value="" disabled>
            {t('placeholder')}
          </option>
          {options.map((o) => (
            <option key={o.code} value={o.code}>
              {o.name}
            </option>
          ))}
        </select>
      </Field>
    </div>
  );
}

const INPUT = `block h-12 w-full rounded-xl border-2 border-site-lift bg-white px-3 text-base ${FOCUS}`;

function Line({ label, value }: { label: string; value: string }) {
  return (
    <div className="flex items-baseline justify-between gap-3 text-base text-site-text-2">
      <span>{label}</span>
      <span className="num">{value}</span>
    </div>
  );
}

function Field({ label, hint, error, children }: { label: string; hint?: string; error?: string; children: React.ReactNode }) {
  return (
    <label className="block">
      <span className="mb-1.5 block text-sm font-semibold">{label}</span>
      {children}
      {hint ? <span className="mt-1 block text-sm text-site-muted">{hint}</span> : null}
      {error ? <span role="alert" className="mt-1 block text-sm font-semibold text-negative">{error}</span> : null}
    </label>
  );
}
