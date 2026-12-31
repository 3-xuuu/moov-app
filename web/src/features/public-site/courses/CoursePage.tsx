import { getLocale, getTranslations } from 'next-intl/server';
import type { ReactNode } from 'react';
import { localeTag } from '@/i18n/config';
import type { CenterShopProduct, DirectoryEntry, LandingCustom } from '@/shared/api/server';
import { countryName } from '@/shared/countries';
import type { Category } from '@/features/public-site/categories';
import { CenterIcon } from '@/features/public-site/ui/CenterIcon';
import { CountryGuess } from '@/features/public-site/ui/CountryGuess';
import { CountryPicker } from '@/features/public-site/ui/CountryPicker';
import { CONTACT } from '@/features/public-site/contact';
import { JsonLd, pageUrl, SITE_ORIGIN } from '@/features/public-site/seo';
import { ArrowRightIcon, ChevronIcon, ZaloIcon } from '@/features/public-site/ui/icons';
import { SiteFooter } from '@/features/public-site/ui/SiteFooter';
import { SiteHeader } from '@/features/public-site/ui/SiteHeader';
import { BTN_ORANGE, BTN_OUTLINE, BTN_OUTLINE_LIGHT, FOCUS, FOCUS_LIGHT, H2, WRAP } from '@/features/public-site/ui/styles';
import { CourseIntro } from '@/features/course-intro/CourseIntro';
import type { CourseIntroData } from '@/features/course-intro/types';
import { cheapestFor, formatUsd, paysInUsd, usdFor } from '@/shared/price';
import { worldOfCourse } from '@/shared/worlds';
import { buyHref } from './data';
import { isInVietnam } from './inquiry';
import { InquiryForm } from './InquiryForm';

/** Cổng thu bằng đô la; còn lại (VNPAY, chuyển khoản) thu tiền Việt. */
const USD_METHODS = ['PAYPAL', 'STRIPE'];
const METHODS = ['VNPAY', 'BANK_QR', ...USD_METHODS];

/** Gói đang bán của trung tâm có chứa khoá này (học phí thật lấy từ cửa hàng, không nhập tay ở trang). */
function pricesFor(course: CourseRef, products: readonly CenterShopProduct[]) {
  const mine = products.filter((p) => p.courseDetails?.some((d) => d.id === course.courseId));
  return {
    single: mine.filter((p) => p.kind === 'SINGLE').sort((a, b) => a.durationMonths - b.durationMonths),
    combo: mine.filter((p) => p.kind === 'COMBO').sort((a, b) => a.priceVnd - b.priceVnd),
  };
}

/** Khoá của trang: id và tên ngắn trên URL; mọi nội dung đọc từ `intro`. */
export type CourseRef = { key: string; courseId: string; name: string };

const SECTION = `site-reveal ${WRAP} py-12 md:py-20`;

/**
 * Trang giới thiệu khoá học cho phụ huynh mọi nước. Chỉ dùng nội dung thật của Moov App (`data.ts`) và dữ liệu khoá. Phần riêng của trung tâm (`custom`) do Studio nhập, mục trống thì ẩn.
 * Chữ của khoá chỉ có vi và en: phần nào khác tiếng giao diện mang `lang`, và khoá không dạy bằng tiếng đang xem thì nói rõ trước nút mua. Zalo chỉ cho khách ở Việt Nam. Khung, màu, chữ và nút dùng lại của trang `/parents/<trung tâm>`. Điện thoại là bố cục gốc; thanh "Đăng ký" dính đáy chỉ ở điện thoại.
 */
export async function CoursePage({ course, intro, world: worldSlug, products, paymentMethods, appBase, zaloOnly, centerSlug, centerName, formCourses, custom, center, category, country, restricted, urlCountry, countries }: {
  course: CourseRef;
  intro: CourseIntroData;
  world: string | null;
  products: readonly CenterShopProduct[];
  /** Cách trả tiền trung tâm đang nhận (`VNPAY`, `BANK_QR`, `PAYPAL`, `STRIPE`); rỗng khi chưa biết. */
  paymentMethods: readonly string[];
  appBase: string;
  zaloOnly: boolean;
  centerSlug: string;
  centerName: string;
  formCourses: readonly { key: string; name: string }[];
  custom?: LandingCustom;
  /** Null khi trung tâm không lên danh bạ: hiện tên mà không có link sang trang trung tâm. */
  center: DirectoryEntry | null;
  category: Category | null;
  /** Nước của khách; rỗng là chưa biết. */
  country: string;
  /** Khoá hay một gói có khoá này chỉ bán ở vài nước: phải cho khách đổi nước, vì gói đã lọc theo nước đoán được. */
  restricted: boolean;
  /** `?country=` của link chia sẻ, rỗng khi không có: không được nhớ ở cookie nên link quay lại phải mang theo. */
  urlCountry: string;
  /** Nước khoá được bán; null là mọi nước. */
  countries: string[] | null;
}) {
  const td = await getTranslations('site.directory');
  const tp = await getTranslations('site.coursePage');
  const locale = await getLocale();
  const world = worldOfCourse(course.courseId, worldSlug);
  // Chưa biết nước thì không chặn: trang mua hỏi nước và api kiểm lại.
  const unavailable = Boolean(country && countries && !countries.includes(country));
  const query = urlCountry ? `?country=${urlCountry}` : '';
  const back = category ? { href: `/parents/category/${category}${query}`, label: td(`categories.${category}`) } : { href: `/parents${query}`, label: td('title') };
  // Zalo chỉ cho khách ở Việt Nam: của trung tâm nếu có, ba khoá Future Education có sẵn kênh chung của Moov. Khách nước khác dùng điện thoại của trung tâm hoặc email.
  const inVietnam = isInVietnam(country, locale);
  const known = course.key !== course.courseId;
  const phone = custom?.phone || null;
  const telHref = phone ? `tel:${phone.replace(/[^+\d]/g, '')}` : null;
  const zalo = inVietnam ? custom?.zaloUrl || (known ? CONTACT.zalo : null) : null;
  const email = !inVietnam && (known || !phone) ? CONTACT.email : null;
  const mailHref = `mailto:${CONTACT.email}?subject=${encodeURIComponent(course.name)}`;
  const testimonials = custom?.testimonials ?? [];
  const prices = pricesFor(course, products);
  // Thời hạn gói thật của trung tâm (không viết cứng): mỗi trung tâm tự đặt gói.
  const durations = [...new Set(prices.single.map((p) => p.durationMonths))].sort((a, b) => a - b);
  // Giá hiện ở CTA: gói rẻ nhất có khoá này, kể cả Combo, đúng gói mà thẻ khoá ghi giá và trang mua chọn sẵn; có nhiều gói cùng loại thì ghi "Từ".
  const cheapest = cheapestFor(paysInUsd(country), [...prices.single, ...prices.combo]);
  const cheapestUsd = cheapest ? usdFor(country, cheapest.priceUsdCents) : null;
  const usdOf = (p: CenterShopProduct) => usdFor(country, p.priceUsdCents);
  const tag = localeTag(locale);
  const money = (vnd: number) => new Intl.NumberFormat(tag, { style: 'currency', currency: 'VND', maximumFractionDigits: 0 }).format(vnd);
  const priceOf = (p: CenterShopProduct) => {
    const usd = usdOf(p);
    return usd !== null ? formatUsd(usd) : money(p.priceVnd);
  };
  // Có giá USD thì cũng cần ô đổi nước: nước đoán ở server theo ngôn ngữ máy (máy tiếng Anh ở Việt Nam ra Mỹ), ô này đoán lại theo múi giờ và cho sửa.
  const pickCountry = restricted || [...prices.single, ...prices.combo].some((p) => p.priceUsdCents);
  const buy = buyHref(appBase, { course: course.courseId, product: cheapest?.id, country: pickCountry ? country : '' });

  // Chữ của khoá, kể cả tên khoá này, ở tiếng api đã chọn; tên gói vẫn ở tiếng gốc. Cùng tiếng giao diện thì không đặt `lang`.
  // Tên khoá khác trong form đã theo tiếng người xem nhưng api không nói rơi về tiếng nào: không đặt `lang`.
  const otherLang = (code: string | null | undefined) => (code && code !== locale ? code : undefined);
  const contentLang = { title: otherLang(intro.language), text: otherLang(intro.language) };
  const originalLang = otherLang(intro.languages[0] ?? intro.language);
  const languageNames = new Intl.DisplayNames([tag], { type: 'language' });
  const languageName = (code: string) => {
    const name = languageNames.of(code) ?? code;
    // `Intl` viết hoa "Tiếng Anh"; giữa câu tiếng Việt thì viết thường.
    return locale === 'vi' ? name.charAt(0).toLocaleLowerCase(tag) + name.slice(1) : name;
  };
  const listOf = (items: string[], type: 'conjunction' | 'disjunction' = 'conjunction') => new Intl.ListFormat(tag, { type }).format(items);
  const lessonLanguages = listOf(intro.languages.map(languageName));
  const languageLine = intro.languages.length ? tp('lessonsIn', { languages: lessonLanguages }) : null;
  const mismatch = intro.languages.length > 0 && !intro.languages.includes(locale);

  const age = intro.ageMin && intro.ageMax ? tp('ageRange', { min: intro.ageMin, max: intro.ageMax }) : intro.ageMin ? tp('ageFrom', { min: intro.ageMin }) : null;
  const content = [
    tp('summary.stages', { lessons: tp('summary.lessons', { n: intro.lessonsTotal }), n: intro.stages.length }),
    ...(intro.projects.length ? [tp('summary.projects', { n: intro.projects.length })] : []),
  ];

  // Cách trả tiền: nói đúng cái trung tâm này nhận, và nói thật khi khách ngoài Việt Nam chỉ có tiền Việt. PayPal, Stripe cần gói có giá USD.
  const usdPriced = [...prices.single, ...prices.combo].some((p) => p.priceUsdCents);
  const accepted = METHODS.filter((method) => paymentMethods.includes(method) && (usdPriced || !USD_METHODS.includes(method)));
  const usdMethods = accepted.filter((method) => USD_METHODS.includes(method));
  const vndMethods = accepted.filter((method) => !USD_METHODS.includes(method));
  const methodList = (methods: string[]) => listOf(methods.map((method) => tp(`methods.${method}` as never)), 'disjunction');
  const payment = !accepted.length
    ? [tp('faq.payUnknown')]
    : !paysInUsd(country)
      ? [tp('faq.payAll', { methods: methodList(accepted) })]
      : usdMethods.length
        ? [tp('faq.payUsd', { methods: methodList(usdMethods) }), ...(vndMethods.length ? [tp('faq.payAlsoVnd', { methods: methodList(vndMethods) })] : [])]
        : [tp('faq.payOnlyVnd', { methods: methodList(vndMethods) })];
  if (accepted.includes('BANK_QR')) payment.push(tp('faq.payBank'));
  // Câu tiếng Trung không cách nhau bằng dấu cách.
  const sentences = (parts: string[]) => parts.join(locale === 'zh' ? '' : ' ');

  const faq: { q: string; a: ReactNode }[] = [
    ...(intro.languages.length ? [{ q: tp('faq.languageQ'), a: tp(intro.languages.length > 1 ? 'faq.languageMany' : 'faq.languageOne', { languages: lessonLanguages }) }] : []),
    { q: tp('faq.codeQ'), a: tp('faq.codeA') },
    { q: tp('faq.installQ'), a: tp(intro.projects.length ? 'faq.installProjects' : 'faq.installA') },
    { q: tp('faq.timeQ'), a: tp('faq.timeA') },
    { q: tp('faq.payQ'), a: sentences(payment) },
    { q: tp('faq.trialQ'), a: tp('faq.trialA') },
    { q: tp('faq.refundQ'), a: tp('faq.refundA') },
    // Ba khoá Future Education là khoá lập trình từ đầu; khoá của trung tâm khác thì Moov không biết cần nền tảng gì.
    ...(known ? [{ q: tp('faq.beginnerQ'), a: tp('faq.beginnerA') }] : []),
    ...(intro.hasCertificate && intro.certificate.length > 0
      ? [{ q: tp('faq.certificateQ'), a: <><span lang={contentLang.text}>{intro.certificate.map((step) => `${step.title}. ${step.body}`).join(' ')}</span> {tp('faq.certificateVerify')}</> }]
      : []),
    { q: tp('faq.safetyQ'), a: tp('faq.safetyA') },
  ];
  const summary: { label: string; value: ReactNode }[] = [
    { label: tp('summary.name'), value: <span lang={contentLang.title}>{course.name}</span> },
    ...(age ? [{ label: tp('summary.age'), value: age }] : []),
    { label: tp('summary.content'), value: listOf(content) },
    ...(intro.languages.length ? [{ label: tp('summary.language'), value: lessonLanguages }] : []),
    { label: tp('summary.pace'), value: durations.length ? tp('summary.paceValue', { durations: listOf(durations.map((n) => tp('summary.months', { n })), 'disjunction') }) : tp('summary.paceNoPlan') },
    { label: tp('summary.format'), value: tp('summary.formatValue') },
    { label: tp('summary.learning'), value: tp('summary.learningValue') },
    { label: tp('summary.device'), value: tp(intro.projects.length ? 'summary.deviceProjects' : 'summary.deviceValue') },
  ];
  const b = (chunks: ReactNode) => <b className="text-site-text">{chunks}</b>;
  const contactLink = (href: string) => function Link(chunks: ReactNode) {
    return (
      <a href={href} className={`inline-block py-2.5 font-bold break-all text-white underline ${FOCUS_LIGHT}`}>
        {chunks}
      </a>
    );
  };
  const url = await pageUrl(`/parents/${centerSlug}/courses/${course.key}`);

  return (
    <>
      <JsonLd
        data={{
          '@context': 'https://schema.org',
          '@type': 'Course',
          name: course.name,
          description: intro.description ?? course.name,
          url,
          inLanguage: intro.languages,
          ...(intro.ageMin ? { typicalAgeRange: `${intro.ageMin}-${intro.ageMax ?? ''}` } : {}),
          provider: { '@type': 'EducationalOrganization', name: centerName, url: `${SITE_ORIGIN}/parents/${centerSlug}` },
          ...(cheapest && !unavailable ? { offers: { '@type': 'Offer', ...(cheapestUsd !== null ? { price: cheapestUsd / 100, priceCurrency: 'USD' } : { price: cheapest.priceVnd, priceCurrency: 'VND' }) } } : {}),
        }}
      />
      <SiteHeader area="family" current="parents" />
      <main>
        <CourseIntro
          mode="public"
          data={intro}
          world={world}
          locale={locale}
          back={back}
          contentLang={contentLang}
          ctaNote={mismatch ? (languageLine ?? undefined) : undefined}
          byline={
            <div className="mt-4 flex flex-col items-start gap-3">
              {mismatch ? (
                // Nói rõ TRƯỚC nút mua: phụ huynh đọc trang bằng tiếng của họ nhưng con sẽ học bằng tiếng khác.
                <div role="note" className="w-full max-w-[34rem] rounded-2xl border-2 border-site-night bg-white p-4">
                  <p className="font-display text-lg leading-snug font-extrabold">{tp('notInLanguageTitle', { language: languageName(locale) })}</p>
                  <p className="mt-1 text-[15px] leading-[1.55] text-site-text-2">{tp('notInLanguageBody', { languages: lessonLanguages })}</p>
                </div>
              ) : languageLine ? (
                <p className="font-display text-base leading-snug font-extrabold">{languageLine}</p>
              ) : null}
              <Provider center={center} name={centerName} label={td('course.centerTitle')} linkLabel={td('course.centerLink')} locale={locale} />
              {pickCountry ? (
                <div className="flex w-full max-w-[34rem] flex-col gap-2 sm:flex-row sm:items-center sm:justify-between">
                  {countries ? <p className="text-[15px] font-semibold text-site-text-2">{td('course.availableIn', { countries: countries.map((code) => countryName(code, locale)).join(', ') })}</p> : null}
                  <div className="w-full sm:w-[220px]">
                    <CountryPicker value={country} locale={locale} label={td('countryLabel')} placeholder={td('countryPlaceholder')} className="h-12 w-full cursor-pointer appearance-none truncate rounded-full border border-site-line bg-white pr-10 pl-4 text-base outline-none focus:border-site-navy" />
                  </div>
                </div>
              ) : (
                <CountryGuess value={country} />
              )}
              {unavailable ? (
                <div role="status" className="w-full max-w-[34rem] rounded-2xl bg-site-night p-5 text-white">
                  <p className="font-display text-xl leading-[1.3] font-extrabold">{td('course.unavailableTitle', { country: countryName(country, locale) })}</p>
                  <p className="mt-1 text-[15px] leading-[1.55] text-site-sky-text">{td('course.unavailableBody')}</p>
                  <a href={back.href} className={`${BTN_ORANGE} mt-4 h-12 px-5 text-[15px] ${FOCUS_LIGHT}`}>
                    {td('course.browse')}
                  </a>
                </div>
              ) : null}
            </div>
          }
          cta={unavailable ? undefined : { price: cheapest ? { priceVnd: cheapest.priceVnd, usdCents: cheapestUsd, listPriceVnd: cheapest.listPriceVnd, durationMonths: cheapest.durationMonths, several: (cheapest.kind === 'COMBO' ? prices.combo : prices.single).length > 1 } : null, action: { label: tp('buy'), href: buy } }}
        />

        {/* 9. Cảm nhận: chỉ hiện khi trung tâm đã nhập lời thật của phụ huynh (không khung trống, không đánh giá giả). */}
        {testimonials.length > 0 ? (
          <section className="bg-site-paper-2">
            <div className={SECTION}>
              <h2 className={`${H2} max-w-[640px]`}>{tp('testimonials')}</h2>
              <ul className="mt-8 grid gap-4 md:grid-cols-3">
                {testimonials.map((item, index) => (
                  <li key={index} className="flex min-h-40 flex-col justify-between gap-4 rounded-3xl bg-white p-6">
                    <blockquote className="text-base leading-[1.65]">{item.quote}</blockquote>
                    <p className="text-sm font-bold">{item.author}</p>
                  </li>
                ))}
              </ul>
            </div>
          </section>
        ) : null}

        {/* 10. Thông tin tóm tắt */}
        <section className={SECTION}>
          <h2 className={`${H2} max-w-[640px]`}>{tp('summary.title')}</h2>
          <dl className="mt-8 grid gap-2.5 md:max-w-[880px]">
            {summary.map(({ label, value }) => (
              <div key={label} className="grid gap-1 rounded-xl bg-site-paper-2 px-5 py-4 sm:grid-cols-[180px_minmax(0,1fr)] sm:gap-4">
                <dt className="font-display text-base font-extrabold">{label}</dt>
                <dd className="text-base leading-[1.6] text-site-text-2">{value}</dd>
              </div>
            ))}
            {unavailable ? null : (
              <div className="grid gap-1 rounded-xl bg-site-paper-2 px-5 py-4 sm:grid-cols-[180px_minmax(0,1fr)] sm:gap-4">
                <dt className="font-display text-base font-extrabold">{tp('summary.price')}</dt>
                <dd className="text-base leading-[1.6] text-site-text-2">
                  {prices.single.length > 0 || prices.combo.length > 0 ? (
                    <ul className="flex flex-col gap-1.5">
                      {prices.single.map((p) => (
                        <li key={p.id}>
                          {tp.rich('summary.priceSingle', { b, price: priceOf(p), n: p.durationMonths })}
                          {usdOf(p) === null && p.listPriceVnd && p.listPriceVnd > p.priceVnd ? <s className="ml-2 text-site-muted">{money(p.listPriceVnd)}</s> : null}
                        </li>
                      ))}
                      {prices.combo.map((p) => (
                        <li key={p.id}>
                          {tp.rich('summary.priceCombo', { b, n: (chunks) => <span lang={originalLang}>{chunks}</span>, price: priceOf(p), name: p.name, months: p.durationMonths, courses: p.courses.length })}
                        </li>
                      ))}
                    </ul>
                  ) : (
                    tp('summary.priceAsk')
                  )}
                </dd>
              </div>
            )}
          </dl>
        </section>

        {/* 11. FAQ */}
        <section className="bg-site-paper-2">
          <div className={SECTION}>
            <h2 className={`${H2} max-w-[640px]`}>{tp('faq.title')}</h2>
            <ul className="mt-8 flex max-w-[880px] flex-col gap-3">
              {faq.map((item) => (
                <li key={item.q} className="rounded-2xl bg-white">
                  <details className="group">
                    <summary className={`flex min-h-14 cursor-pointer list-none items-center gap-3 rounded-2xl px-5 py-4 [&::-webkit-details-marker]:hidden ${FOCUS}`}>
                      <span className="min-w-0 flex-1 font-display text-base leading-snug font-extrabold md:text-lg">{item.q}</span>
                      <span aria-hidden="true" className="shrink-0 text-site-muted transition-transform group-open:rotate-180">
                        ▾
                      </span>
                    </summary>
                    <p className="px-5 pb-5 text-base leading-[1.65] text-site-text-2">{item.a}</p>
                  </details>
                </li>
              ))}
            </ul>
          </div>
        </section>

        {/* 12. Kêu gọi cuối trang */}
        {unavailable ? null : (
          <section id="tu-van" className="scroll-mt-20 bg-site-night text-white">
            <div className={`${WRAP} grid gap-8 py-12 md:py-20 lg:grid-cols-[minmax(0,1fr)_460px] lg:items-start lg:gap-14`}>
              <div>
                <h2 className={H2}>{tp('contact.title')}</h2>
                <p className="mt-3 max-w-[560px] text-[17px] leading-[1.6] text-site-sky-text">{tp('contact.lead')}</p>
                {languageLine ? <p className="mt-3 text-base font-bold">{languageLine}</p> : null}
                <div className="mt-6 flex flex-col gap-3 sm:flex-row">
                  {zalo ? (
                    <a href={zalo} target="_blank" rel="noopener noreferrer" className={`${BTN_OUTLINE_LIGHT} h-[52px] px-[22px] text-[15px] ${FOCUS_LIGHT}`}>
                      <ZaloIcon size={20} />
                      {tp('contact.zalo')}
                    </a>
                  ) : null}
                  <a href={buy} className={`${BTN_ORANGE} h-[52px] px-[22px] text-[15px] ${FOCUS_LIGHT}`}>
                    {tp('buy')}
                    <ArrowRightIcon size={18} stroke={2.4} />
                  </a>
                </div>
                <div className="mt-4 flex flex-col text-base text-site-sky-text">
                  {phone && telHref ? <p>{tp.rich('contact.phone', { phone, a: contactLink(telHref) })}</p> : null}
                  {email ? <p>{tp.rich('contact.email', { email, a: contactLink(mailHref) })}</p> : null}
                </div>
              </div>
              {zaloOnly ? (
                // Trang không có api (bản tạm): nhắn Zalo ở Việt Nam, gửi email ở nước khác.
                <div className="rounded-3xl bg-white p-6 text-site-text md:p-8">
                  <p className="font-display text-xl font-extrabold">{tp(inVietnam ? 'contact.zaloTitle' : 'contact.emailTitle')}</p>
                  <p className="mt-2 text-base leading-[1.6] text-site-text-2">{tp(inVietnam ? 'contact.zaloBody' : 'contact.emailBody')}</p>
                  {inVietnam ? (
                    <a href={zalo ?? CONTACT.zalo} target="_blank" rel="noopener noreferrer" className={`${BTN_ORANGE} mt-5 h-[52px] w-full px-[22px] text-[15px] ${FOCUS}`}>
                      <ZaloIcon size={20} />
                      {tp('contact.zalo')}
                    </a>
                  ) : (
                    <a href={mailHref} className={`${BTN_ORANGE} mt-5 h-[52px] w-full px-[22px] text-[15px] ${FOCUS}`}>
                      {tp('contact.emailButton')}
                    </a>
                  )}
                </div>
              ) : (
                <InquiryForm centerSlug={centerSlug} courses={formCourses.map((item) => ({ ...item, lang: item.key === course.key ? contentLang.title : undefined }))} initialCourse={course.key} country={country} inVietnam={inVietnam} />
              )}
            </div>
          </section>
        )}
      </main>
      <SiteFooter area="family" />

      {/* Thanh dính đáy, chỉ ở điện thoại. Khoảng đệm bên dưới để chân trang không bị che. */}
      {unavailable ? null : (
        <>
          <div aria-hidden="true" className={`${mismatch ? 'h-[104px]' : 'h-[76px]'} md:hidden`} />
          <div className="fixed inset-x-0 bottom-0 z-40 bg-white p-3 pb-[max(12px,env(safe-area-inset-bottom))] shadow-[0_-6px_18px_rgba(11,31,68,0.12)] md:hidden">
            {mismatch && languageLine ? <p className="mb-2 text-center text-[13px] leading-[1.4] font-bold text-site-text">{languageLine}</p> : null}
            <div className="flex gap-2">
              <a href={buy} className={`${BTN_ORANGE} h-12 min-w-0 flex-1 px-3 text-[15px] ${FOCUS}`}>
                {tp('bar.buy')}
              </a>
              <a href="#tu-van" className={`${BTN_OUTLINE} h-12 min-w-0 flex-1 px-3 text-[15px] ${FOCUS}`}>
                {tp('bar.ask')}
              </a>
              {zalo ? (
                <a href={zalo} target="_blank" rel="noopener noreferrer" className={`${BTN_OUTLINE} h-12 px-4 text-[15px] ${FOCUS}`}>
                  {tp('bar.zalo')}
                </a>
              ) : phone && telHref ? (
                <a href={telHref} className={`${BTN_OUTLINE} h-12 px-4 text-[15px] ${FOCUS}`}>
                  {tp('bar.call')}
                </a>
              ) : email ? (
                <a href={mailHref} className={`${BTN_OUTLINE} h-12 px-4 text-[15px] ${FOCUS}`}>
                  {tp('bar.email')}
                </a>
              ) : null}
            </div>
          </div>
        </>
      )}
    </>
  );
}

/** Trung tâm dạy khoá này, như dòng nhà phát triển của một app: biểu tượng, tên, nước; bấm vào là trang trung tâm. */
function Provider({ center, name, label, linkLabel, locale }: { center: DirectoryEntry | null; name: string; label: string; linkLabel: string; locale: string }) {
  const body = (
    <>
      {center ? <CenterIcon center={center} className="size-12 rounded-xl" /> : null}
      <span className="min-w-0 text-left">
        <span className="block text-[13px] leading-[1.45] font-semibold text-site-muted">{label}</span>
        <span className="block font-display text-base leading-[1.35] font-extrabold break-words">{name}</span>
        {center ? <span className="block text-[13px] leading-[1.45] text-site-muted">{countryName(center.country, locale)}</span> : null}
      </span>
    </>
  );
  const box = 'flex min-h-16 max-w-full items-center gap-3 rounded-2xl bg-white p-3 pr-4';
  return center ? (
    <a href={`/parents/${center.slug}`} className={`${box} group ${FOCUS}`}>
      {body}
      <ChevronIcon dir="right" size={20} stroke={2.6} className="shrink-0 text-site-muted transition-transform duration-150 group-hover:translate-x-0.5" />
      <span className="sr-only">{linkLabel}</span>
    </a>
  ) : (
    <div className={box}>{body}</div>
  );
}
