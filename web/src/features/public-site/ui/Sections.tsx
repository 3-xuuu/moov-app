import { getTranslations } from 'next-intl/server';
import Link from 'next/link';
import type { ReactNode } from 'react';
import { JsonLd } from '../seo';
import { WORLDS } from '../worlds';
import { ArrowRightIcon, CheckIcon } from './icons';
import { BTN_ORANGE, BTN_OUTLINE_LIGHT, FOCUS, FOCUS_LIGHT, H2, LEAD, WRAP } from './styles';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */

/**
 * Khối nội dung dùng chung của trang công khai, cả hai khu. Khối riêng của khu trung tâm ở `EduSections.tsx`, của khu gia
 * đình ở `FamilySections.tsx`.
 */

/** Hai bộ câu hỏi thường gặp: phụ huynh (trang chủ) và trung tâm (/educators). */
const FAQ_SETS = {
  family: { ns: 'site.home', items: ['faq1', 'faq2', 'faq3', 'faq4', 'faq5', 'faq6', 'faq7', 'faq8'] },
  educators: { ns: 'site.edu', items: ['faq1', 'faq2', 'faq3', 'faq4', 'faq5', 'faq6'] },
} as const;
export type FaqSet = keyof typeof FAQ_SETS;

/** Nhãn "Sắp ra mắt" thay cho nhãn GĐ2/GĐ3 của thiết kế: người xem trang không biết giai đoạn dự án là gì. */
export function Soon({ children }: { children: ReactNode }) {
  return <span className="inline-flex h-6 shrink-0 items-center rounded-full bg-site-navy px-2.5 font-body text-[13px] leading-none font-bold whitespace-nowrap text-white">{children}</span>;
}

export function Check({ className = 'text-site-green' }: { className?: string }) {
  return <CheckIcon className={`mt-[3px] shrink-0 ${className}`} />;
}

/** Link "xem chi tiết" ở cuối một khối của trang chủ, dẫn sang trang riêng của khối đó. */
export function MoreLink({ href, children, light = false }: { href: string; children: ReactNode; light?: boolean }) {
  return (
    <Link href={href} className={`mt-8 inline-flex items-center gap-1.5 rounded font-display text-[15px] font-bold underline-offset-4 hover:underline ${light ? `text-white ${FOCUS_LIGHT}` : `text-site-navy ${FOCUS}`}`}>
      {children}
      <ArrowRightIcon size={16} stroke={2.5} />
    </Link>
  );
}

/**
 * Đầu trang của một trang riêng (cùng kiểu với đầu /parents): tiêu đề lớn, mô tả, nút. Bên phải là `image` (robot nhỏ
 * trôi nhẹ) hoặc `art` (một ảnh lớn chiếm nửa khung, làm điểm nhìn chính của màn đầu).
 */
export function PageHero({ title, lead, actions, image, art }: {
  title: string;
  lead: string;
  actions?: ReactNode;
  image?: { src: string; width: number; height: number; className: string };
  art?: { src: string; width: number; height: number; alt: string };
}) {
  return (
    <section className="border-b border-site-line bg-site-paper-2">
      <div className={`site-reveal ${WRAP} grid gap-8 py-10 md:py-14 lg:items-center lg:pt-16 lg:pb-14 ${art ? 'lg:grid-cols-[5fr_7fr] lg:gap-12' : 'lg:grid-cols-[1fr_auto] lg:items-end'}`}>
        <div>
          <h1 className="max-w-[760px] font-display text-[34px] leading-[1.1] font-extrabold tracking-[-0.01em] md:text-5xl lg:text-[50px] lg:leading-[1.08]">{title}</h1>
          <p className="mt-3 max-w-[620px] text-base leading-[1.55] text-site-text-2 md:mt-4 md:text-lg md:leading-[1.6]">{lead}</p>
          {actions ? <div className="mt-6 flex flex-col gap-3 sm:flex-row sm:gap-3.5">{actions}</div> : null}
        </div>
        {art ? <img src={art.src} alt={art.alt} width={art.width} height={art.height} fetchPriority="high" className="aspect-video w-full rounded-3xl object-cover lg:aspect-square" /> : null}
        {image && !art ? <img src={image.src} alt="" width={image.width} height={image.height} className={`site-float hidden lg:block ${image.className}`} /> : null}
      </div>
    </section>
  );
}

/**
 * Màn đầu tràn màn hình, cùng cấu trúc với hero trang chủ (V0-07/V0-08): ảnh phủ cả khung, thanh trên trong suốt đè lên
 * (trang dùng `SiteHeader overlay`), lớp tối bên trái để chữ trắng đọc được. Điện thoại: ảnh ở trên, chữ nằm trên phần
 * chuyển dần sang navy. Từ xl khung theo tỉ lệ 16:9 của ảnh nên ảnh hiện đủ; nội dung ngắn hơn trang chủ nên căn giữa dọc.
 */
export function FullHero({ title, lead, actions, image }: { title: string; lead: string; actions: ReactNode; image: { src: string; width: number; height: number; alt: string } }) {
  return (
    <section className="relative isolate overflow-hidden bg-site-navy-deep pt-16 text-white lg:flex lg:min-h-[720px] lg:items-center xl:aspect-video xl:min-h-0 xl:pt-[76px]">
      <img
        src={image.src}
        alt={image.alt}
        width={image.width}
        height={image.height}
        fetchPriority="high"
        className="absolute top-0 left-1/2 -z-20 h-[394px] w-auto max-w-none -translate-x-1/2 sm:left-0 sm:h-[484px] sm:w-full sm:translate-x-0 sm:object-cover lg:inset-0 lg:h-full"
      />
      <div aria-hidden="true" className="absolute inset-x-0 top-0 -z-10 h-[394px] bg-[linear-gradient(180deg,rgba(8,16,48,0.2)_0%,rgba(8,16,48,0.35)_60%,#052c5f_100%)] sm:h-[484px] lg:hidden" />
      <div aria-hidden="true" className="absolute inset-0 -z-10 hidden bg-[linear-gradient(90deg,rgba(8,16,48,0.94)_0%,rgba(8,16,48,0.78)_34%,rgba(8,16,48,0.15)_58%,rgba(8,16,48,0)_70%)] lg:block" />
      <div className={`${WRAP} pt-7 pb-10 lg:py-16`}>
        <div className="max-w-[640px]">
          <h1 className="mt-[226px] font-display text-[30px] leading-[1.1] font-extrabold sm:mt-[314px] sm:text-[34px] md:text-5xl lg:mt-0 lg:text-[54px] lg:leading-[1.06] lg:tracking-[-0.01em]">{title}</h1>
          <p className="mt-3 max-w-[540px] text-base leading-[1.55] text-[#dce9f6] md:mt-4 md:text-lg md:leading-[1.6]">{lead}</p>
          <div className="mt-7 flex flex-col gap-3 sm:flex-row sm:gap-3.5">{actions}</div>
        </div>
      </div>
    </section>
  );
}

/** Dải kêu gọi cuối trang riêng: nền navy như khối nhà giáo dục ở trang chủ. */
export function CtaBand({ title, lead, primary, secondary }: { title: string; lead: string; primary: { href: string; label: string }; secondary?: { href: string; label: string } }) {
  return (
    <section className="bg-site-night bg-[radial-gradient(90%_120%_at_85%_0%,#1b3a8a_0%,#0b1f44_60%)] text-white">
      <div className={`site-reveal ${WRAP} flex flex-col gap-6 py-12 md:py-16 lg:flex-row lg:items-center lg:justify-between`}>
        <div>
          <h2 className={`${H2} max-w-[640px]`}>{title}</h2>
          <p className={`${LEAD} text-site-sky-text`}>{lead}</p>
        </div>
        <div className="flex flex-col gap-3 sm:flex-row sm:gap-3.5">
          <Link href={primary.href} className={`${BTN_ORANGE} h-[52px] px-[22px] text-[15px] ${FOCUS_LIGHT}`}>
            {primary.label}
          </Link>
          {secondary ? (
            <Link href={secondary.href} className={`${BTN_OUTLINE_LIGHT} h-[52px] px-[22px] text-[15px] ${FOCUS_LIGHT}`}>
              {secondary.label}
            </Link>
          ) : null}
        </div>
      </div>
    </section>
  );
}

/** Lưới 8 thế giới (trang /worlds), mỗi thẻ dẫn sang trang riêng của thế giới. Trang chủ dùng dải cuộn `WorldsCarousel`. */
export async function WorldsGrid() {
  const t = await getTranslations('site.home');

  return (
    <ul className="site-reveal grid grid-cols-2 gap-3 sm:gap-5 lg:grid-cols-4">
      {WORLDS.map((world) => (
        <li key={world.key}>
          <Link
            href={`/worlds/${world.slug}`}
            className={`group block h-full rounded-[18px] border border-site-line bg-white px-2.5 pt-3 pb-3.5 text-center shadow-[0_6px_0_var(--site-lift)] transition-transform duration-150 hover:-translate-y-1 md:rounded-3xl md:px-4 md:pt-4 md:pb-5 ${FOCUS}`}
          >
            <img src={`/site/${world.planet}.webp`} alt="" width={190} height={190} loading="lazy" className="site-world mx-auto size-[120px] object-contain md:size-[190px]" />
            <h3 className="mt-2.5 font-display text-[15px] leading-[1.2] font-extrabold group-hover:text-site-navy md:text-lg">{t(world.key)}</h3>
            <p className="mt-1 text-[13px] leading-[1.4] font-medium text-site-muted">{t(`${world.key}Sub`)}</p>
          </Link>
        </li>
      ))}
    </ul>
  );
}

/** Bốn thẻ "Học như chơi game" (.game-grid). Điện thoại: vuốt ngang để trang không dài thêm bốn thẻ lớn. */
export async function GameCards() {
  const t = await getTranslations('site.home');
  const card = 'overflow-hidden rounded-3xl border border-site-line bg-white shadow-[0_6px_0_var(--site-lift)]';
  const body = 'px-5 pt-[18px] pb-[22px]';
  const title = 'font-display text-[19px] leading-[1.25] font-extrabold';
  const text = 'mt-2 text-sm leading-[1.55] text-site-muted';

  return (
    <div className="-mr-4 mt-[18px] flex snap-x snap-mandatory gap-3 overflow-x-auto pr-4 pb-3 [scrollbar-width:none] sm:-mr-8 sm:pr-8 md:mt-11 md:mr-0 md:grid md:grid-cols-2 md:gap-5 md:overflow-visible md:pr-0 md:pb-0 lg:grid-cols-4 [&::-webkit-scrollbar]:hidden [&>article]:w-[280px] [&>article]:shrink-0 [&>article]:snap-start md:[&>article]:w-auto">
      <article className={card}>
        <img src="/site/map-jungle.webp" alt={t('game1Alt')} width={720} height={405} loading="lazy" className="h-[200px] w-full object-cover" />
        <div className={body}>
          <h3 className={title}>{t('game1Title')}</h3>
          <p className={text}>{t('game1Body')}</p>
        </div>
      </article>
      <article className={card}>
        <div role="img" aria-label={t('game2Alt')} className="flex h-[200px] items-center justify-center gap-2.5 bg-linear-160 from-[#063a7a] to-[#052c5f] p-[18px]">
          <div aria-hidden="true" className="flex w-[150px] flex-col gap-2 font-display text-sm font-semibold">
            <span className="flex min-h-11 items-center gap-2.5 rounded-2xl border-[3px] border-b-4 border-[#22a55b] bg-[#e8f8ee] px-2.5 py-1.5 text-[#0f5132]">
              <span className="grid size-[26px] place-items-center rounded-[10px] bg-[#22a55b] text-white">
                <CheckIcon size={14} />
              </span>
              dolphin
            </span>
            <span className="flex min-h-11 items-center gap-2.5 rounded-2xl border-[3px] border-b-4 border-[#d8e5f2] bg-white px-2.5 py-1.5 text-site-text">
              <span className="grid size-[26px] place-items-center rounded-[10px] border-2 border-[#d8e5f2] text-[13px] text-site-muted">B</span>
              lion
            </span>
          </div>
          <img src="/site/mascot-celebrate.webp" alt="" width={318} height={360} loading="lazy" className="h-[150px] w-[110px] object-contain" />
        </div>
        <div className={body}>
          <h3 className={title}>{t('game2Title')}</h3>
          <p className={text}>{t('game2Body')}</p>
        </div>
      </article>
      <article className={card}>
        <img src="/site/arena-wide.webp" alt={t('game3Alt')} width={720} height={405} loading="lazy" className="h-[200px] w-full object-cover" />
        <div className={body}>
          <h3 className={`${title} flex items-center justify-between gap-2`}>
            {t('game3Title')}
            <Soon>{t('soon')}</Soon>
          </h3>
          <p className={text}>{t('game3Body')}</p>
        </div>
      </article>
      <article className={card}>
        <div role="img" aria-label={t('game4Alt')} className="flex h-[200px] items-center justify-center gap-1 bg-linear-160 from-[#ffe08a] to-[#ffb84d]">
          <img src="/site/badge-streak.webp" alt="" width={200} height={200} loading="lazy" className="w-[72px]" />
          <img src="/site/chest.webp" alt="" width={223} height={240} loading="lazy" className="w-[140px]" />
          <img src="/site/badge-book.webp" alt="" width={200} height={199} loading="lazy" className="w-[72px]" />
        </div>
        <div className={body}>
          <h3 className={title}>{t('game4Title')}</h3>
          <p className={text}>{t('game4Body')}</p>
        </div>
      </article>
    </div>
  );
}

/** Danh sách câu hỏi (.faq): thẻ details, mở được không cần JavaScript. */
export async function FaqList({ set }: { set: FaqSet }) {
  const { ns, items } = FAQ_SETS[set];
  const t = await getTranslations(ns);

  return (
    <div className="flex max-w-[900px] flex-col gap-3">
      {items.map((item, index) => (
        <details key={item} open={index === 0} className="group rounded-lg border border-site-line bg-white open:border-[#c9d6f2] open:shadow-[0_6px_18px_rgba(11,31,68,0.06)]">
          <summary className={`flex cursor-pointer list-none items-center justify-between gap-5 rounded-lg px-[22px] py-[18px] font-display text-[17px] leading-[1.35] font-bold [&::-webkit-details-marker]:hidden ${FOCUS}`}>
            {t(`${item}Q`)}
            <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" aria-hidden="true" className="shrink-0">
              <path d="M5 12h14" />
              <path d="M12 5v14" className="group-open:hidden" />
            </svg>
          </summary>
          <p className="-mt-2 max-w-[68ch] px-[22px] pb-[18px] text-base leading-[1.6] text-site-text-2">{t(`${item}A`)}</p>
        </details>
      ))}
    </div>
  );
}

/** Câu hỏi và câu trả lời dạng chữ thuần, cho dữ liệu có cấu trúc FAQPage. */
export async function faqEntries(set: FaqSet): Promise<{ question: string; answer: string }[]> {
  const { ns, items } = FAQ_SETS[set];
  const t = await getTranslations(ns);
  return items.map((item) => ({ question: t(`${item}Q`), answer: t(`${item}A`) }));
}

/** Khối câu hỏi thường gặp kèm JSON-LD FAQPage: một trang chỉ có một khối này. */
export async function FaqSection({ set, title, className = '' }: { set: FaqSet; title: string; className?: string }) {
  const faq = await faqEntries(set);
  return (
    <section id="faq" className={`scroll-mt-20 ${className}`}>
      <JsonLdFaq entries={faq} />
      <div className={`site-reveal ${WRAP} grid gap-6 py-10 md:gap-9 md:pt-[72px] md:pb-[88px] lg:grid-cols-[4fr_8fr] lg:gap-16`}>
        <div>
          <h2 className={`${H2} max-w-[420px]`}>{title}</h2>
          <img src="/site/mascot-celebrate.webp" alt="" width={318} height={360} loading="lazy" className="site-float mt-8 hidden w-[160px] lg:block" />
        </div>
        <FaqList set={set} />
      </div>
    </section>
  );
}

function JsonLdFaq({ entries }: { entries: { question: string; answer: string }[] }) {
  return (
    <JsonLd
      data={{
        '@context': 'https://schema.org',
        '@type': 'FAQPage',
        mainEntity: entries.map((entry) => ({ '@type': 'Question', name: entry.question, acceptedAnswer: { '@type': 'Answer', text: entry.answer } })),
      }}
    />
  );
}
