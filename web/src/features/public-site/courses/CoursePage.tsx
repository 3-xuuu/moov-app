import { getLocale, getTranslations } from 'next-intl/server';
import type { CenterShopProduct, DirectoryEntry, LandingCustom } from '@/shared/api/server';
import { countryName } from '@/shared/countries';
import type { Category } from '@/features/public-site/categories';
import { CenterIcon } from '@/features/public-site/ui/CenterIcon';
import { CountryPicker } from '@/features/public-site/ui/CountryPicker';
import { CONTACT } from '@/features/public-site/contact';
import { JsonLd, SITE_ORIGIN } from '@/features/public-site/seo';
import { ArrowRightIcon, ChevronIcon, ZaloIcon } from '@/features/public-site/ui/icons';
import { SiteFooter } from '@/features/public-site/ui/SiteFooter';
import { SiteHeader } from '@/features/public-site/ui/SiteHeader';
import { BTN_ORANGE, BTN_OUTLINE, BTN_OUTLINE_LIGHT, FOCUS, FOCUS_LIGHT, H2, WRAP } from '@/features/public-site/ui/styles';
import { CourseIntro } from '@/features/course-intro/CourseIntro';
import type { CourseIntroData } from '@/features/course-intro/types';
import { cheapestFor, formatUsd, paysInUsd, usdFor } from '@/shared/price';
import { worldOfCourse } from '@/shared/worlds';
import { buyHref } from './data';
import { InquiryForm } from './InquiryForm';

const money = (vnd: number) => new Intl.NumberFormat('vi-VN', { style: 'currency', currency: 'VND', maximumFractionDigits: 0 }).format(vnd);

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
 * Trang giới thiệu khoá học cho phụ huynh. Chỉ dùng nội dung thật của Moov App (`data.ts`) và dữ liệu khoá. Phần riêng của trung tâm (`custom`) do Studio nhập, mục trống thì ẩn. Khung, màu, chữ và nút dùng lại của trang `/parents/<trung tâm>`. Điện thoại là bố cục gốc; thanh "Đăng ký" dính đáy chỉ ở điện thoại.
 */
export async function CoursePage({ course, intro, world: worldSlug, products, appBase, zaloOnly, centerSlug, centerName, formCourses, custom, center, category, country, restricted, urlCountry, countries }: {
  course: CourseRef;
  intro: CourseIntroData;
  world: string | null;
  products: readonly CenterShopProduct[];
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
  const t = await getTranslations('courseIntro');
  const locale = await getLocale();
  const world = worldOfCourse(course.courseId, worldSlug);
  // Chưa biết nước thì không chặn: trang mua hỏi nước và api kiểm lại.
  const unavailable = Boolean(country && countries && !countries.includes(country));
  const query = urlCountry ? `?country=${urlCountry}` : '';
  const back = category ? { href: `/parents/category/${category}${query}`, label: td(`categories.${category}`) } : { href: `/parents${query}`, label: td('title') };
  const phone = custom?.phone || null;
  const telHref = phone ? `tel:${phone.replace(/[^+\d]/g, '')}` : null;
  // Zalo: của trung tâm nếu có; ba khoá Future Education có sẵn kênh chung của Moov.
  const zalo = custom?.zaloUrl || (course.key !== course.courseId ? CONTACT.zalo : null);
  const testimonials = custom?.testimonials ?? [];
  const prices = pricesFor(course, products);
  // Thời hạn gói thật của trung tâm (không viết cứng): mỗi trung tâm tự đặt gói.
  const durations = [...new Set(prices.single.map((p) => p.durationMonths))].sort((a, b) => a - b);
  // Giá hiện ở CTA: gói rẻ nhất có khoá này, kể cả Combo, đúng gói mà thẻ khoá ghi giá và trang mua chọn sẵn; có nhiều gói cùng loại thì ghi "Từ".
  const cheapest = cheapestFor(paysInUsd(country), [...prices.single, ...prices.combo]);
  const lowest = cheapest;
  const lowestUsd = lowest ? usdFor(country, lowest.priceUsdCents) : null;
  const usdOf = (p: CenterShopProduct) => usdFor(country, p.priceUsdCents);
  const priceOf = (p: CenterShopProduct) => {
    const usd = usdOf(p);
    return usd !== null ? formatUsd(usd) : money(p.priceVnd);
  };
  // Có giá USD thì cũng cần ô đổi nước: nước đoán ở server theo ngôn ngữ máy (máy tiếng Anh ở Việt Nam ra Mỹ), ô này đoán lại theo múi giờ và cho sửa.
  const pickCountry = restricted || [...prices.single, ...prices.combo].some((p) => p.priceUsdCents);
  const buy = buyHref(appBase, { course: course.courseId, product: cheapest?.id, country: pickCountry ? country : '' });
  const ageLabel = intro.ageMin && intro.ageMax ? `${intro.ageMin} đến ${intro.ageMax} tuổi` : intro.ageMin ? `từ ${intro.ageMin} tuổi` : '';
  const pageUrl = `${SITE_ORIGIN}/parents/${centerSlug}/courses/${course.key}`;
  const faq = [
    { q: 'Con nghỉ vài hôm thì sao?', a: 'Khoá học tự học theo nhịp của con, không có buổi cố định. Tiến độ được lưu, con nghỉ hôm nào thì hôm sau học tiếp đúng chỗ đang dở, miễn là còn trong thời hạn gói.' },
    { q: 'Có học thử không?', a: 'Nếu trung tâm đang mở học thử cho khoá này, ba mẹ sẽ thấy mục "Học thử miễn phí" ở trang đăng ký: chỉ cần nhập email để nhận mã.' },
    { q: 'Chính sách hoàn phí thế nào?', a: 'Học phí không hoàn lại sau khi ba mẹ đã nhận mã kích hoạt, nên ba mẹ nên cho con học thử trước (nếu có) hoặc nhắn chúng tôi để được tư vấn. Chính sách chính thức ghi ở trang đăng ký.' },
    { q: 'Con chưa có nền tảng thì có học được không?', a: 'Được. Khoá bắt đầu từ bài đầu tiên, không đòi con biết lập trình trước.' },
    { q: 'Con học xong khi nào?', a: 'Con tự quyết tốc độ trong thời hạn gói (ba mẹ chọn thời hạn khi đăng ký).' },
    ...(intro.hasCertificate && intro.certificate.length > 0 ? [{ q: 'Con nhận chứng chỉ ra sao?', a: intro.certificate.map((step) => `${step.title}. ${step.body}`).join(' ') }] : []),
    { q: 'Thông tin của con có an toàn không?', a: 'Giáo viên chỉ thấy biệt danh của con, không thấy tên thật. Sản phẩm con làm không được chứa số điện thoại, email hay đường link. Ba mẹ có chế độ phụ huynh riêng, mở bằng mã PIN.' },
  ];

  return (
    <>
      <JsonLd
        data={{
          '@context': 'https://schema.org',
          '@type': 'Course',
          name: course.name,
          description: [intro.description, ageLabel ? `Dành cho trẻ ${ageLabel}.` : ''].filter(Boolean).join(' '),
          url: pageUrl,
          inLanguage: 'vi',
          educationalLevel: ageLabel,
          provider: { '@type': 'EducationalOrganization', name: centerName, url: `${SITE_ORIGIN}/parents/${centerSlug}` },
          ...(lowest && !unavailable ? { offers: { '@type': 'Offer', ...(lowestUsd !== null ? { price: lowestUsd / 100, priceCurrency: 'USD' } : { price: lowest.priceVnd, priceCurrency: 'VND' }) } } : {}),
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
          byline={
            <div className="mt-4 flex flex-col items-start gap-3">
              <Provider center={center} name={centerName} label={td('course.centerTitle')} linkLabel={td('course.centerLink')} locale={locale} />
              {pickCountry ? (
                <div className="flex w-full max-w-[34rem] flex-col gap-2 sm:flex-row sm:items-center sm:justify-between">
                  {countries ? <p className="text-[15px] font-semibold text-site-text-2">{td('course.availableIn', { countries: countries.map((code) => countryName(code, locale)).join(', ') })}</p> : null}
                  <div className="w-full sm:w-[220px]">
                    <CountryPicker value={country} locale={locale} label={td('countryLabel')} placeholder={td('countryPlaceholder')} className="h-12 w-full cursor-pointer appearance-none truncate rounded-full border border-site-line bg-white pr-10 pl-4 text-base outline-none focus:border-site-navy" />
                  </div>
                </div>
              ) : null}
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
          languageBlock={
            intro.languages.length >= 2 ? (
              <>
                <p className="font-display text-[15px] font-semibold text-site-text-2">{t('public.languagesInfo')}</p>
                <p className="mt-1 font-display text-lg font-bold">{intro.languages.map((code) => (code === 'en' ? 'English' : 'Tiếng Việt')).join(' · ')}</p>
                <p className="mt-2 text-xs text-site-muted">{t('public.languageNote')}</p>
              </>
            ) : undefined
          }
          cta={unavailable ? undefined : { price: cheapest ? { priceVnd: cheapest.priceVnd, usdCents: lowestUsd, listPriceVnd: cheapest.listPriceVnd, durationMonths: cheapest.durationMonths, several: (cheapest.kind === 'COMBO' ? prices.combo : prices.single).length > 1 } : null, action: { label: t('public.register'), href: buy } }}
        />

        {/* 9. Cảm nhận: chỉ hiện khi trung tâm đã nhập lời thật của phụ huynh (không khung trống, không đánh giá giả). */}
        {testimonials.length > 0 ? (
          <section className="bg-site-paper-2">
            <div className={SECTION}>
              <h2 className={`${H2} max-w-[640px]`}>Cảm nhận của phụ huynh</h2>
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
          <h2 className={`${H2} max-w-[640px]`}>Thông tin khoá học</h2>
          <dl className="mt-8 grid gap-2.5 md:max-w-[880px]">
            {(
              [
                ['Tên khoá', course.name],
                ...(ageLabel ? ([['Độ tuổi', ageLabel]] as const) : []),
                ['Nội dung', `${intro.lessonsTotal} bài học, chia ${intro.stages.length} chặng${intro.projects.length ? `, ${intro.projects.length} dự án con tự làm` : ''}`],
                ['Thời lượng', durations.length ? `Con tự học theo nhịp của mình trong thời hạn gói (ba mẹ chọn ${durations.join(', ')} tháng)` : 'Con tự học theo nhịp của mình trong thời hạn gói'],
                ['Hình thức', 'Học trực tuyến trên Moov App. Ba mẹ nhận mã kích hoạt qua email và con bắt đầu học ngay'],
                ['Cách học', 'Con học một mình theo nhịp riêng, ba mẹ có thể ngồi cùng'],
              ] as const
            ).map(([label, value]) => (
              <div key={label} className="grid gap-1 rounded-xl bg-site-paper-2 px-5 py-4 sm:grid-cols-[180px_minmax(0,1fr)] sm:gap-4">
                <dt className="font-display text-base font-extrabold">{label}</dt>
                <dd className="text-base leading-[1.6] text-site-text-2">{value}</dd>
              </div>
            ))}
            {unavailable ? null : (
              <div className="grid gap-1 rounded-xl bg-site-paper-2 px-5 py-4 sm:grid-cols-[180px_minmax(0,1fr)] sm:gap-4">
                <dt className="font-display text-base font-extrabold">Học phí</dt>
                <dd className="text-base leading-[1.6] text-site-text-2">
                  {prices.single.length > 0 || prices.combo.length > 0 ? (
                    <ul className="flex flex-col gap-1.5">
                      {prices.single.map((p) => (
                        <li key={p.id}>
                          <b className="text-site-text">{priceOf(p)}</b> cho gói {p.durationMonths} tháng (một khoá)
                          {usdOf(p) === null && p.listPriceVnd && p.listPriceVnd > p.priceVnd ? <s className="ml-2 text-site-muted">{money(p.listPriceVnd)}</s> : null}
                        </li>
                      ))}
                      {prices.combo.map((p) => (
                        <li key={p.id}>
                          <b className="text-site-text">{priceOf(p)}</b> cho {p.name} ({p.durationMonths} tháng, gồm {p.courses.length} khoá)
                        </li>
                      ))}
                    </ul>
                  ) : (
                    'Liên hệ trung tâm để biết học phí'
                  )}
                </dd>
              </div>
            )}
          </dl>
        </section>

        {/* 11. FAQ */}
        <section className="bg-site-paper-2">
          <div className={SECTION}>
            <h2 className={`${H2} max-w-[640px]`}>Câu hỏi thường gặp</h2>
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
                <h2 className={H2}>Để lại thông tin, chúng tôi gọi tư vấn cho ba mẹ</h2>
                <p className="mt-3 max-w-[560px] text-[17px] leading-[1.6] text-site-sky-text">Ba mẹ muốn đăng ký luôn cũng được: bấm &ldquo;Đăng ký ngay&rdquo; để chọn gói và thanh toán.</p>
                <div className="mt-6 flex flex-col gap-3 sm:flex-row">
                  {zalo ? (
                    <a href={zalo} target="_blank" rel="noopener noreferrer" className={`${BTN_OUTLINE_LIGHT} h-[52px] px-[22px] text-[15px] ${FOCUS_LIGHT}`}>
                      <ZaloIcon size={20} />
                      Nhắn Zalo
                    </a>
                  ) : null}
                  <a href={buy} className={`${BTN_ORANGE} h-[52px] px-[22px] text-[15px] ${FOCUS_LIGHT}`}>
                    Đăng ký ngay
                    <ArrowRightIcon size={18} stroke={2.4} />
                  </a>
                </div>
                {phone && telHref ? (
                  <p className="mt-5 text-base text-site-sky-text">
                    Điện thoại: <a href={telHref} className={`font-bold text-white underline ${FOCUS_LIGHT}`}>{phone}</a>
                  </p>
                ) : null}
              </div>
              {zaloOnly ? (
                <div className="rounded-3xl bg-white p-6 text-site-text md:p-8">
                  <p className="font-display text-xl font-extrabold">Ba mẹ nhắn Zalo cho chúng tôi nhé</p>
                  <p className="mt-2 text-base leading-[1.6] text-site-text-2">Gửi tên ba mẹ, số điện thoại, tên và tuổi của con, chúng tôi sẽ gọi lại.</p>
                  <a href={zalo ?? CONTACT.zalo} target="_blank" rel="noopener noreferrer" className={`${BTN_ORANGE} mt-5 h-[52px] w-full px-[22px] text-[15px] ${FOCUS}`}>
                    <ZaloIcon size={20} />
                    Nhắn Zalo
                  </a>
                </div>
              ) : (
                <InquiryForm centerSlug={centerSlug} courses={formCourses} initialCourse={course.key} />
              )}
            </div>
          </section>
        )}
      </main>
      <SiteFooter area="family" />

      {/* Thanh dính đáy, chỉ ở điện thoại. Khoảng đệm bên dưới để chân trang không bị che. */}
      {unavailable ? null : (
        <>
          <div aria-hidden="true" className="h-[76px] md:hidden" />
          <div className="fixed inset-x-0 bottom-0 z-40 flex gap-2 bg-white p-3 pb-[max(12px,env(safe-area-inset-bottom))] shadow-[0_-6px_18px_rgba(11,31,68,0.12)] md:hidden">
            <a href={buy} className={`${BTN_ORANGE} h-12 flex-1 px-4 text-[15px] ${FOCUS}`}>
              Đăng ký
            </a>
            <a href="#tu-van" className={`${BTN_OUTLINE} h-12 flex-1 px-4 text-[15px] ${FOCUS}`}>
              Tư vấn
            </a>
            {zalo ? (
              <a href={zalo} target="_blank" rel="noopener noreferrer" className={`${BTN_OUTLINE} h-12 px-4 text-[15px] ${FOCUS}`}>
                Zalo
              </a>
            ) : phone && telHref ? (
              <a href={telHref} className={`${BTN_OUTLINE} h-12 px-4 text-[15px] ${FOCUS}`}>
                Gọi
              </a>
            ) : null}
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
