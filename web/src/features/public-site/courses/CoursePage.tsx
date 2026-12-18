import Link from 'next/link';
import type { CenterShopProduct, LandingCustom } from '@/shared/api/server';
import { CONTACT } from '@/features/public-site/contact';
import { JsonLd, SITE_ORIGIN } from '@/features/public-site/seo';
import { ArrowRightIcon, CheckIcon, ClockIcon, ZaloIcon } from '@/features/public-site/ui/icons';
import { SiteFooter } from '@/features/public-site/ui/SiteFooter';
import { SiteHeader } from '@/features/public-site/ui/SiteHeader';
import { BTN_ORANGE, BTN_OUTLINE, BTN_OUTLINE_LIGHT, FOCUS, FOCUS_LIGHT, H2, LEAD, WRAP } from '@/features/public-site/ui/styles';
import { CERTIFICATE, PARENT_BENEFITS, type CourseContent } from './data';
import { Photo } from './Photo';
import { InquiryForm } from './InquiryForm';

const money = (vnd: number) => new Intl.NumberFormat('vi-VN', { style: 'currency', currency: 'VND', maximumFractionDigits: 0 }).format(vnd);

/** Gói đang bán của trung tâm có chứa khoá này (học phí thật lấy từ cửa hàng, không nhập tay ở trang). */
function pricesFor(course: CourseContent, products: readonly CenterShopProduct[]) {
  const mine = products.filter((p) => p.courseDetails?.some((d) => d.id === course.courseId));
  return {
    single: mine.filter((p) => p.kind === 'SINGLE').sort((a, b) => a.durationMonths - b.durationMonths),
    combo: mine.filter((p) => p.kind === 'COMBO').sort((a, b) => a.priceVnd - b.priceVnd),
  };
}

const SECTION = `site-reveal ${WRAP} py-12 md:py-20`;

/**
 * Trang giới thiệu khoá học cho phụ huynh. Chỉ dùng nội dung thật của Moov App (`data.ts`) và dữ liệu khoá. Phần riêng của trung tâm (`custom`) do Studio nhập, mục trống thì ẩn. Khung, màu, chữ và nút dùng lại của trang `/parents/<trung tâm>`. Điện thoại là bố cục gốc; thanh "Đăng ký" dính đáy chỉ ở điện thoại.
 */
export function CoursePage({ course, products, appBase, zaloOnly, centerSlug, centerName, formCourses, custom }: {
  course: CourseContent;
  products: readonly CenterShopProduct[];
  appBase: string;
  zaloOnly: boolean;
  centerSlug: string;
  centerName: string;
  formCourses: readonly { key: string; name: string }[];
  custom?: LandingCustom;
}) {
  const images = custom?.images ?? {};
  const phone = custom?.phone || null;
  const telHref = phone ? `tel:${phone.replace(/[^+\d]/g, '')}` : null;
  // Zalo: của trung tâm nếu có; ba khoá Future Education có sẵn kênh chung của Moov.
  const zalo = custom?.zaloUrl || (course.key !== course.courseId ? CONTACT.zalo : null);
  const hasGrader = Boolean(custom?.graderName || custom?.graderBio);
  const testimonials = custom?.testimonials ?? [];
  // Bản viết tay (3 khoá Future Education) có lời và con số riêng; khoá tự dựng chỉ nói những gì dữ liệu khoá có.
  const handwritten = course.key !== course.courseId;
  const lessonCount = course.chapters.reduce((sum, chapter) => sum + chapter.projects.length, 0);
  const prices = pricesFor(course, products);
  const buyHref = `${appBase}/buy`;
  const lowest = prices.single[0];
  const pageUrl = `${SITE_ORIGIN}/parents/${centerSlug}/courses/${course.key}`;
  const faq = [
    { q: 'Con nghỉ vài hôm thì sao?', a: 'Khoá học tự học theo nhịp của con, không có buổi cố định. Tiến độ được lưu, con nghỉ hôm nào thì hôm sau học tiếp đúng chỗ đang dở, miễn là còn trong thời hạn gói.' },
    { q: 'Có học thử không?', a: 'Nếu trung tâm đang mở học thử cho khoá này, ba mẹ sẽ thấy mục "Học thử miễn phí" ở trang đăng ký: chỉ cần nhập email để nhận mã.' },
    { q: 'Chính sách hoàn phí thế nào?', a: 'Học phí không hoàn lại sau khi ba mẹ đã nhận mã kích hoạt, nên ba mẹ nên cho con học thử trước (nếu có) hoặc nhắn chúng tôi để được tư vấn. Chính sách chính thức ghi ở trang đăng ký.' },
    { q: 'Con chưa có nền tảng thì có học được không?', a: `Được. Khoá bắt đầu từ bài đầu tiên, không đòi con biết lập trình trước. ${course.needs}` },
    course.extraFaq,
    { q: 'Con học xong khi nào?', a: 'Con tự quyết tốc độ trong thời hạn gói (ba mẹ chọn thời hạn khi đăng ký).' },
    ...(course.hasCertificate ? [{ q: 'Con nhận chứng chỉ ra sao?', a: handwritten ? 'Con nhận chứng chỉ khi bài thi chứng chỉ đạt từ 70 điểm và dự án tốt nghiệp được giáo viên duyệt.' : 'Khoá có bài thi chứng chỉ cuối khoá. Điều kiện nhận chứng chỉ ghi ở mục Chứng chỉ trên trang này.' }] : []),
    { q: 'Thông tin của con có an toàn không?', a: 'Giáo viên chỉ thấy biệt danh của con, không thấy tên thật. Sản phẩm con làm không được chứa số điện thoại, email hay đường link. Ba mẹ có chế độ phụ huynh riêng, mở bằng mã PIN.' },
  ];

  return (
    <>
      <JsonLd
        data={{
          '@context': 'https://schema.org',
          '@type': 'Course',
          name: course.name,
          description: course.ageLabel ? `${course.benefit} Dành cho trẻ ${course.ageLabel}.` : course.benefit,
          url: pageUrl,
          inLanguage: 'vi',
          educationalLevel: course.ageLabel,
          provider: { '@type': 'EducationalOrganization', name: centerName, url: `${SITE_ORIGIN}/parents/${centerSlug}` },
          ...(lowest ? { offers: { '@type': 'Offer', price: lowest.priceVnd, priceCurrency: 'VND' } } : {}),
        }}
      />
      <SiteHeader area="family" current="parents" />
      <main>
        {/* 1. Hero */}
        <section className="bg-site-night text-white">
          <div className={`${WRAP} grid gap-8 py-10 md:py-16 lg:grid-cols-[minmax(0,1fr)_380px] lg:items-center lg:gap-14`}>
            <div>
              <Link href={`/parents/${centerSlug}`} className={`inline-flex h-10 items-center gap-2 rounded-full bg-white/10 px-4 font-display text-sm font-bold text-white transition-colors hover:bg-white/20 ${FOCUS_LIGHT}`}>
                <ArrowRightIcon size={16} stroke={2.4} className="rotate-180" />
                {centerName}
              </Link>
              <h1 className="mt-5 font-display text-[32px] leading-[1.12] font-extrabold tracking-[-0.01em] md:text-[48px]">{course.name}</h1>
              <p className="mt-4 max-w-[600px] text-[17px] leading-[1.6] text-site-sky-text md:text-xl">{custom?.intro || course.benefit}</p>
              <ul className="mt-6 flex flex-wrap gap-2.5 text-sm font-bold">
                {course.ageLabel ? <li className="rounded-full bg-white/12 px-4 py-2">Dành cho bé {course.ageLabel}</li> : null}
                <li className="inline-flex items-center gap-1.5 rounded-full bg-white/12 px-4 py-2">
                  <ClockIcon size={15} />
                  Học ngay sau khi nhận mã
                </li>
              </ul>
              <div className="mt-8 flex flex-col gap-3 sm:flex-row">
                <a href={buyHref} className={`${BTN_ORANGE} h-[52px] px-[22px] text-[15px] ${FOCUS_LIGHT}`}>
                  Đăng ký ngay
                  <ArrowRightIcon size={18} stroke={2.4} />
                </a>
                <a href="#tu-van" className={`${BTN_OUTLINE_LIGHT} h-[52px] px-[22px] text-[15px] ${FOCUS_LIGHT}`}>
                  Nhận tư vấn miễn phí
                </a>
              </div>
            </div>
            <div className="mx-auto aspect-[4/3] w-full max-w-[420px] lg:max-w-none">
              <Photo src={images.hero} planet={course.planet} className="bg-white/10" />
            </div>
          </div>
        </section>

        {/* 2. Vì sao cần */}
        <section className={SECTION}>
          <h2 className={`${H2} max-w-[640px]`}>Ba mẹ đang lo điều gì? Khoá học này giải quyết như sau</h2>
          <ul className="mt-8 grid gap-4 md:grid-cols-2">
            {course.worries.map((item) => (
              <li key={item.title} className="rounded-2xl bg-site-paper-2 p-5 md:p-6">
                <h3 className="font-display text-lg leading-[1.3] font-extrabold md:text-xl">{item.title}</h3>
                <p className="mt-2 text-base leading-[1.65] text-site-text-2">{item.body}</p>
              </li>
            ))}
          </ul>
        </section>

        {/* 3. Lộ trình */}
        {course.chapters.length > 0 ? (
        <section className="bg-site-paper-2">
          <div className={SECTION}>
            <h2 className={`${H2} max-w-[640px]`}>Con sẽ học những gì</h2>
            <p className={LEAD}>{course.chapters.length} chặng, {lessonCount} bài học. Mở từng chặng để xem tên các bài học.</p>
            <ol className="mt-8 flex flex-col gap-3">
              {course.chapters.map((chapter, index) => (
                <li key={chapter.name} className="rounded-2xl bg-white">
                  <details className="group" open={index === 0}>
                    <summary className={`flex min-h-16 cursor-pointer list-none items-center gap-4 rounded-2xl px-5 py-4 [&::-webkit-details-marker]:hidden ${FOCUS}`}>
                      <span aria-hidden="true" className="grid size-9 shrink-0 place-items-center rounded-full bg-site-orange font-display text-base font-extrabold text-site-night">
                        {index + 1}
                      </span>
                      <span className="min-w-0 flex-1 font-display text-lg leading-snug font-extrabold md:text-xl">
                        <span className="sr-only">Chặng {index + 1}: </span>
                        {chapter.name}
                      </span>
                      <span aria-hidden="true" className="shrink-0 text-site-muted transition-transform group-open:rotate-180">
                        ▾
                      </span>
                    </summary>
                    <div className="px-5 pb-5 pl-5 md:pl-[76px]">
                      {chapter.result ? (
                        <p className="text-base leading-[1.65] text-site-text-2">
                          <b className="text-site-text">Sau chặng này: </b>
                          {chapter.result}
                        </p>
                      ) : null}
                      <ul className="mt-3 flex flex-wrap gap-2">
                        {chapter.projects.map((project) => (
                          <li key={project} className="rounded-full bg-site-paper-2 px-3.5 py-1.5 text-sm font-bold text-site-text-2">
                            {project}
                          </li>
                        ))}
                      </ul>
                    </div>
                  </details>
                </li>
              ))}
            </ol>
            {handwritten ? (
              <p className="mt-5 max-w-[720px] text-base leading-[1.65] text-site-text-2">
                Mỗi chặng kết thúc bằng một thử thách ngắn. Sau bốn chặng là hai bài thi thử, bài thi chứng chỉ và dự án tốt nghiệp. Mỗi bài học có câu chuyện mở đầu, hướng dẫn từng bước, dự án chấm tự động và ba câu hỏi nhanh.
              </p>
            ) : null}
          </div>
        </section>
        ) : null}

        {/* 4. Trải nghiệm */}
        <section className={SECTION}>
          <h2 className={`${H2} max-w-[640px]`}>Con sẽ được trải nghiệm gì</h2>
          <p className={LEAD}>{handwritten ? `Công cụ: ${course.tool}. ` : ''}Thiết bị: {course.device}.</p>
          <div className="mt-8 grid gap-4 md:grid-cols-2">
            {course.experiences.map((item, index) => (
              <article key={item.title} className="overflow-hidden rounded-3xl bg-site-paper-2">
                <div className="aspect-[16/9]">
                  <Photo src={images[`activity${index + 1}`]} planet={index % 2 ? 'planet-ocean' : course.planet} className="rounded-none" />
                </div>
                <div className="p-5 md:p-6">
                  <h3 className="font-display text-lg font-extrabold md:text-xl">{item.title}</h3>
                  <p className="mt-2 text-base leading-[1.65] text-site-text-2">{item.body}</p>
                </div>
              </article>
            ))}
          </div>
        </section>

        {/* 5. Học xong được gì */}
        <section className="bg-site-night text-white">
          <div className={SECTION}>
            <h2 className={`${H2} max-w-[640px]`}>Học xong, con được gì</h2>
            <div className="mt-8 grid gap-4 lg:grid-cols-3">
              {(
                [
                  ['Kiến thức', course.outcomes.knowledge],
                  ['Kỹ năng', course.outcomes.skills],
                  ['Thái độ và sự tự tin', course.outcomes.attitude],
                ] as const
              ).map(([title, items]) => (
                <div key={title} className="rounded-3xl bg-site-night-raised p-6">
                  <h3 className="font-display text-xl font-extrabold">{title}</h3>
                  <ul className="mt-4 flex flex-col gap-3.5">
                    {items.map((item) => (
                      <li key={item} className="flex items-start gap-3 text-base leading-[1.55] text-site-sky-text">
                        <CheckIcon size={18} className="mt-1 shrink-0 text-site-cyan" />
                        {item}
                      </li>
                    ))}
                  </ul>
                </div>
              ))}
            </div>
          </div>
        </section>

        {/* 6. Chứng chỉ */}
        {course.hasCertificate || course.hasCapstone ? (
        <section className={SECTION}>
          <div className="grid gap-8 lg:grid-cols-[minmax(0,1fr)_minmax(0,1fr)] lg:items-center lg:gap-14">
            <div className="aspect-[1.414/1]">
              <Photo src={images.certificate} planet="badge-trophy" />
            </div>
            <div>
              <h2 className={H2}>Chứng chỉ cuối khoá</h2>
              <p className={LEAD}>Chứng chỉ của trung tâm, ghi nhận con đã hoàn thành khoá{course.hasCapstone ? ' và dự án tốt nghiệp' : ''}.</p>
              {handwritten ? (
              <>
              <h3 className="mt-6 font-display text-lg font-extrabold">Con nhận chứng chỉ khi</h3>
              <ul className="mt-3 flex flex-col gap-2.5">
                {CERTIFICATE.conditions.map((item) => (
                  <li key={item} className="flex items-start gap-3 text-base leading-[1.55] text-site-text-2">
                    <CheckIcon size={18} className="mt-1 shrink-0 text-site-green" />
                    {item}
                  </li>
                ))}
              </ul>
              </>
              ) : null}
            </div>
          </div>
        </section>
        ) : null}

        {/* 7. Phương pháp và giáo viên */}
        <section className="bg-site-paper-2">
          <div className={SECTION}>
            <h2 className={`${H2} max-w-[640px]`}>Phương pháp học và giáo viên chấm dự án</h2>
            <p className={LEAD}>Con học bằng cách làm: mỗi bài có hướng dẫn từng bước và phần luyện tập, con làm xong là biết ngay kết quả.</p>
            {course.hasCapstone && hasGrader ? (
            <div className="mt-8 grid gap-4 md:grid-cols-[minmax(0,1fr)_minmax(0,1fr)] md:items-center">
              <div className="aspect-[4/3]">
                <Photo src={images.grader} planet="mascot-wave" />
              </div>
              <div className="rounded-3xl bg-white p-6">
                <h3 className="font-display text-xl font-extrabold">Giáo viên chấm dự án tốt nghiệp</h3>
                <p className="mt-2 text-base leading-[1.65] text-site-text-2">Giáo viên xem dự án của con, chấm theo bốn tiêu chí và viết nhận xét. Kết quả có trong 3 ngày làm việc, con được nộp lại nếu chưa đạt.</p>
                {custom?.graderName ? <p className="mt-3 font-display text-lg font-extrabold">{custom.graderName}</p> : null}
                {custom?.graderBio ? <p className="text-base leading-[1.6] text-site-text-2">{custom.graderBio}</p> : null}
              </div>
            </div>
            ) : null}
          </div>
        </section>

        {/* 8. Phụ huynh nhận được gì */}
        <section className={SECTION}>
          <h2 className={`${H2} max-w-[640px]`}>Ba mẹ nhận được gì</h2>
          <ul className="mt-8 grid gap-4 md:grid-cols-2">
            {PARENT_BENEFITS.map((item) => (
              <li key={item.title} className="rounded-2xl bg-site-paper-2 p-5 md:p-6">
                <h3 className="font-display text-lg font-extrabold md:text-xl">{item.title}</h3>
                <p className="mt-2 text-base leading-[1.65] text-site-text-2">{item.body}</p>
              </li>
            ))}
          </ul>
        </section>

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
                ...(course.ageLabel ? ([['Độ tuổi', course.ageLabel]] as const) : []),
                ['Nội dung', handwritten ? '20 dự án, 4 thử thách chặng, 2 bài thi thử, thi chứng chỉ, dự án tốt nghiệp' : `${lessonCount} bài học, chia ${course.chapters.length} chặng`],
                ['Thời lượng', 'Con tự học theo nhịp của mình trong thời hạn gói (ba mẹ chọn 1, 3, 6, 9 hoặc 12 tháng)'],
                ['Hình thức', 'Học trực tuyến trên Moov App. Ba mẹ nhận mã kích hoạt qua email và con bắt đầu học ngay'],
                ['Cách học', 'Con học một mình theo nhịp riêng, ba mẹ có thể ngồi cùng'],
              ] as const
            ).map(([label, value]) => (
              <div key={label} className="grid gap-1 rounded-xl bg-site-paper-2 px-5 py-4 sm:grid-cols-[180px_minmax(0,1fr)] sm:gap-4">
                <dt className="font-display text-base font-extrabold">{label}</dt>
                <dd className="text-base leading-[1.6] text-site-text-2">{value}</dd>
              </div>
            ))}
            <div className="grid gap-1 rounded-xl bg-site-paper-2 px-5 py-4 sm:grid-cols-[180px_minmax(0,1fr)] sm:gap-4">
              <dt className="font-display text-base font-extrabold">Học phí</dt>
              <dd className="text-base leading-[1.6] text-site-text-2">
                {prices.single.length > 0 || prices.combo.length > 0 ? (
                  <ul className="flex flex-col gap-1.5">
                    {prices.single.map((p) => (
                      <li key={p.id}>
                        <b className="text-site-text">{money(p.priceVnd)}</b> cho gói {p.durationMonths} tháng (một khoá)
                        {p.listPriceVnd && p.listPriceVnd > p.priceVnd ? <s className="ml-2 text-site-muted">{money(p.listPriceVnd)}</s> : null}
                      </li>
                    ))}
                    {prices.combo.map((p) => (
                      <li key={p.id}>
                        <b className="text-site-text">{money(p.priceVnd)}</b> cho {p.name} ({p.durationMonths} tháng, gồm {p.courses.length} khoá)
                      </li>
                    ))}
                  </ul>
                ) : (
                  'Liên hệ trung tâm để biết học phí'
                )}
              </dd>
            </div>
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
                <a href={buyHref} className={`${BTN_ORANGE} h-[52px] px-[22px] text-[15px] ${FOCUS_LIGHT}`}>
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
      </main>
      <SiteFooter area="family" />

      {/* Thanh dính đáy, chỉ ở điện thoại. Khoảng đệm bên dưới để chân trang không bị che. */}
      <div aria-hidden="true" className="h-[76px] md:hidden" />
      <div className="fixed inset-x-0 bottom-0 z-40 flex gap-2 bg-white p-3 pb-[max(12px,env(safe-area-inset-bottom))] shadow-[0_-6px_18px_rgba(11,31,68,0.12)] md:hidden">
        <a href={buyHref} className={`${BTN_ORANGE} h-12 flex-1 px-4 text-[15px] ${FOCUS}`}>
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
  );
}
