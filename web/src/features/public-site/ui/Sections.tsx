import { getTranslations } from 'next-intl/server';
import Link from 'next/link';
import type { ReactNode } from 'react';
import { ArrowRightIcon, CardIcon, CheckIcon, CoinsIcon, PuzzleIcon, ShieldIcon } from './icons';
import { BTN_ORANGE, BTN_OUTLINE_LIGHT, FOCUS, FOCUS_LIGHT, H2, LEAD, WRAP } from './styles';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */

/**
 * Các khối nội dung của trang công khai, dùng chung giữa trang chủ (bản Figma V0-07/V0-08) và các trang riêng
 * (/educators, /worlds, /pricing). Trang chủ dùng bản gọn cho điện thoại; trang riêng truyền `full` để hiện bản đầy
 * đủ ở mọi cỡ màn hình.
 */

export const WORLD_KEYS = ['world1', 'world2', 'world3', 'world4', 'world5', 'world6', 'world7', 'world8'] as const;
const WORLD_IMAGES = ['planet-sky', 'planet-jungle', 'planet-ocean', 'planet-desert', 'planet-space', 'planet-robot', 'planet-ice', 'planet-castle'] as const;

export const WORLDS = WORLD_KEYS.map((key, i) => ({ key, img: WORLD_IMAGES[i] }));

const STEPS = [
  { key: 'step1', img: 'icon-coin' },
  { key: 'step2', img: 'icon-gift' },
  { key: 'step3', img: 'icon-school' },
] as const;
const FAQ = ['faq1', 'faq2', 'faq3', 'faq4', 'faq5'] as const;

/** Nhãn "Sắp ra mắt" thay cho nhãn GĐ2/GĐ3 của thiết kế: người xem trang không biết giai đoạn dự án là gì. */
export function Soon({ children }: { children: ReactNode }) {
  return <span className="inline-flex h-[22px] shrink-0 items-center rounded-full bg-site-navy px-2 font-body text-[11px] leading-none font-bold whitespace-nowrap text-white">{children}</span>;
}

function Check({ className = 'text-site-green' }: { className?: string }) {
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

/** Đầu trang của một trang riêng (cùng kiểu với đầu /parents): tiêu đề lớn, mô tả, nút, ảnh robot bên phải. */
export function PageHero({ title, lead, actions, image }: { title: string; lead: string; actions?: ReactNode; image?: { src: string; width: number; height: number; className: string } }) {
  return (
    <section className="border-b border-site-line bg-site-paper-2">
      <div className={`${WRAP} grid gap-8 py-10 md:py-14 lg:grid-cols-[1fr_auto] lg:items-end lg:pt-16 lg:pb-14`}>
        <div>
          <h1 className="max-w-[760px] font-display text-[34px] leading-[1.1] font-extrabold tracking-[-0.01em] md:text-5xl lg:text-[50px] lg:leading-[1.08]">{title}</h1>
          <p className="mt-3 max-w-[620px] text-[15px] leading-[1.55] text-site-muted md:mt-4 md:text-lg md:leading-[1.6]">{lead}</p>
          {actions ? <div className="mt-6 flex flex-col gap-3 sm:flex-row sm:gap-3.5">{actions}</div> : null}
        </div>
        {image ? <img src={image.src} alt="" width={image.width} height={image.height} className={`site-float hidden lg:block ${image.className}`} /> : null}
      </div>
    </section>
  );
}

/** Dải kêu gọi cuối trang riêng: nền navy như khối nhà giáo dục ở trang chủ. */
export function CtaBand({ title, lead, primary, secondary }: { title: string; lead: string; primary: { href: string; label: string }; secondary?: { href: string; label: string } }) {
  return (
    <section className="bg-site-night bg-[radial-gradient(90%_120%_at_85%_0%,#1b3a8a_0%,#0b1f44_60%)] text-white">
      <div className={`${WRAP} flex flex-col gap-6 py-12 md:py-16 lg:flex-row lg:items-center lg:justify-between`}>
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

/** Ba thẻ của khối nhà giáo dục (.b2b-card). Điện thoại ở trang chủ: ba dòng gọn (.mini) rồi `mobileFooter`. */
export async function B2bCards({ full = false, mobileFooter }: { full?: boolean; mobileFooter?: ReactNode }) {
  const t = await getTranslations('site.home');

  return (
    <>
      {full ? null : (
        <>
          <ul className="mt-4 flex flex-col gap-3.5 md:hidden">
            {([
              ['card1Short', 'card1ShortBody', CoinsIcon, 'from-[#ff924e] to-[#e06d2c]'],
              ['card2Title', 'card2ShortBody', ShieldIcon, 'from-[#50cddf] to-[#1b9fb4]'],
              ['card3Title', 'card3ShortBody', PuzzleIcon, 'from-[#2f7fd0] to-[#074694]'],
            ] as const).map(([title, body, Icon, tone]) => (
              <li key={title} className="flex items-start gap-3 rounded-[10px] border border-white/15 bg-white/[0.06] p-3.5">
                <span className={`grid size-10 shrink-0 place-items-center rounded-[10px] bg-linear-135 ${tone}`}>
                  <Icon size={20} />
                </span>
                <span>
                  <strong className="block font-display text-[15px] leading-[1.3] font-bold">{t(title)}</strong>
                  <span className="text-[13px] leading-[1.45] text-site-sky-text">{t(body)}</span>
                </span>
              </li>
            ))}
          </ul>
          {mobileFooter}
        </>
      )}
      <div className={full ? 'grid gap-5 lg:grid-cols-3' : 'mt-12 hidden gap-5 md:grid lg:grid-cols-3'}>
        <article className="rounded-lg border border-white/15 bg-white/[0.06] p-[26px]">
          <span className="grid size-[52px] place-items-center rounded-xl bg-linear-135 from-[#ff924e] to-[#e06d2c]">
            <CoinsIcon size={26} />
          </span>
          <h3 className="mt-[18px] font-display text-[21px] leading-[1.25] font-bold">{t('card1Title')}</h3>
          <p className="mt-2.5 text-[15px] leading-[1.6] text-site-sky-text">{t('card1Body')}</p>
          <p className="mt-[18px] flex flex-wrap items-center gap-2 font-display text-[13px] leading-none font-bold">
            <span className="grid h-8 place-items-center rounded-lg border border-white/20 bg-white/10 px-3">{t('eqCredit')}</span>
            <span aria-hidden="true" className="text-sm text-[#8fa3d9]">=</span>
            <span className="grid h-8 place-items-center rounded-lg border border-white/20 bg-white/10 px-3">{t('eqCode')}</span>
            <span aria-hidden="true" className="text-sm text-[#8fa3d9]">=</span>
            <span className="grid h-8 place-items-center rounded-lg border border-site-orange bg-site-orange px-3 text-site-night">{t('eqPrice')}</span>
          </p>
        </article>
        <article className="rounded-lg border border-white/15 bg-white/[0.06] p-[26px]">
          <span className="grid size-[52px] place-items-center rounded-xl bg-linear-135 from-[#50cddf] to-[#1b9fb4]">
            <ShieldIcon size={26} />
          </span>
          <h3 className="mt-[18px] font-display text-[21px] leading-[1.25] font-bold">{t('card2Title')}</h3>
          <p className="mt-2.5 text-[15px] leading-[1.6] text-site-sky-text">{t('card2Body')}</p>
          <ul className="mt-4 flex flex-col gap-2 text-sm leading-[1.45] text-[#dce9f6]">
            {(['card2a', 'card2b', 'card2c'] as const).map((item) => (
              <li key={item} className="flex gap-2">
                <Check className="text-[#5fe08f]" />
                {t(item)}
              </li>
            ))}
          </ul>
        </article>
        <article className="rounded-lg border border-white/15 bg-white/[0.06] p-[26px]">
          <span className="grid size-[52px] place-items-center rounded-xl bg-linear-135 from-[#2f7fd0] to-[#074694]">
            <PuzzleIcon size={26} />
          </span>
          <h3 className="mt-[18px] font-display text-[21px] leading-[1.25] font-bold">{t('card3Title')}</h3>
          <p className="mt-2.5 text-[15px] leading-[1.6] text-site-sky-text">{t('card3Body')}</p>
          <ul className="mt-4 flex flex-wrap gap-1.5">
            {[...t('card3Tags').split(',').map((tag) => tag.trim()), t('card3Soon')].map((tag) => (
              <li key={tag} className="grid h-[26px] place-items-center rounded-full border border-white/15 bg-white/10 px-2.5 text-xs leading-none font-semibold text-[#e0e8ff]">
                {tag}
              </li>
            ))}
          </ul>
        </article>
      </div>
    </>
  );
}

/** Lưới 8 thế giới (trang /worlds). Trang chủ dùng dải cuộn `WorldsCarousel`. */
export async function WorldsGrid() {
  const t = await getTranslations('site.home');

  return (
    <ul className="grid grid-cols-2 gap-3 sm:gap-5 lg:grid-cols-4">
      {WORLDS.map((world) => (
        <li key={world.key} className="rounded-[18px] border border-site-line bg-white px-2.5 pt-3 pb-3.5 text-center shadow-[0_6px_0_var(--site-lift)] md:rounded-3xl md:px-4 md:pt-4 md:pb-5">
          <img src={`/site/${world.img}.webp`} alt="" width={190} height={190} loading="lazy" className="site-world mx-auto size-[120px] object-contain md:size-[190px]" />
          <h3 className="mt-2.5 font-display text-[15px] leading-[1.2] font-extrabold md:text-lg">{t(world.key)}</h3>
          <p className="mt-1 text-[13px] leading-[1.4] font-medium text-site-muted">{t(`${world.key}Sub`)}</p>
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

/** Ba bước (.steps3 ở máy tính, .m-steps ở điện thoại). `full`: bản máy tính ở mọi cỡ, xếp dọc khi hẹp. */
export async function Steps({ full = false }: { full?: boolean }) {
  const t = await getTranslations('site.home');

  return (
    <>
      {full ? null : (
        <ol className="mt-[18px] flex flex-col gap-3 md:hidden">
          {STEPS.map((step, index) => (
            <li key={step.key} className="flex items-center gap-3.5 rounded-2xl border border-site-line bg-white p-3.5">
              <img src={`/site/${step.img}.webp`} alt="" width={52} height={52} loading="lazy" className="size-[52px] shrink-0 object-contain" />
              <span>
                <strong className="block font-display text-[15px] leading-[1.3] font-bold">
                  {index + 1}. {t(`${step.key}Short`)}
                </strong>
                <span className="text-[13px] leading-[1.45] text-site-muted">{t(`${step.key}ShortBody`)}</span>
              </span>
            </li>
          ))}
        </ol>
      )}
      <ol className={full ? 'relative grid gap-10 md:grid-cols-3 md:gap-7' : 'relative mt-12 hidden grid-cols-3 gap-7 md:grid'}>
        <li aria-hidden="true" className="absolute top-[46px] right-[16%] left-[16%] hidden border-t-[3px] border-dashed border-[#c9d3e4] md:block" />
        {STEPS.map((step, index) => (
          <li key={step.key} className="relative text-center">
            <span className="relative mx-auto grid size-[92px] place-items-center rounded-[28px] border-2 border-site-line bg-white shadow-[0_6px_0_var(--site-lift)]">
              <img src={`/site/${step.img}.webp`} alt="" width={64} height={64} loading="lazy" className="size-16 object-contain" />
              <i aria-hidden="true" className="absolute -top-2.5 -right-2.5 size-[30px] rounded-full bg-site-orange font-display text-sm leading-[30px] font-extrabold text-site-night not-italic shadow-[0_3px_0_var(--site-orange-edge)]">
                {index + 1}
              </i>
            </span>
            <h3 className="mt-[18px] font-display text-xl leading-[1.25] font-extrabold">{t(`${step.key}Title`)}</h3>
            <p className="mx-auto mt-2 max-w-[360px] px-6 text-[15px] leading-[1.55] text-site-muted">{t(`${step.key}Body`)}</p>
          </li>
        ))}
      </ol>
    </>
  );
}

/** Bảng giá: ba thẻ (.price-grid), điện thoại ở trang chủ là bảng gọn (.m-price). Kèm dòng phương thức thanh toán. */
export async function Pricing({ full = false }: { full?: boolean }) {
  const t = await getTranslations('site.home');
  const list = 'mt-[18px] flex flex-col gap-2.5 text-[14.5px] leading-[1.5] text-site-text-2';
  const amount = 'mt-3.5 font-display text-[44px] leading-[1.05] font-extrabold';
  const unit = 'font-body text-base font-semibold text-site-muted';
  const method = 'inline-flex h-9 items-center gap-2 rounded-lg border border-site-line-2 bg-white px-3.5 text-[13px] font-bold text-site-text-2';

  return (
    <>
      {full ? null : (
        <dl className="mt-[18px] rounded-[10px] border-2 border-site-night px-[18px] py-2 md:hidden">
          {([
            ['rowCredit', 'rowCreditValue'],
            ['rowParent', 'rowParentValue'],
            ['rowMin', 'rowMinValue'],
            ['rowAi', 'rowAiValue'],
          ] as const).map(([term, value]) => (
            <div key={term} className="flex items-baseline justify-between gap-2.5 border-b border-site-line py-2.5 text-sm leading-[1.4] font-medium text-site-text-2 last:border-b-0">
              <dt>{t(term)}</dt>
              <dd className="font-display text-[17px] leading-none font-extrabold whitespace-nowrap text-site-text">{t(value)}</dd>
            </div>
          ))}
        </dl>
      )}
      <div className={full ? 'grid gap-6 pt-3 lg:grid-cols-3 lg:gap-5' : 'mt-11 hidden gap-5 md:grid lg:grid-cols-3'}>
        <article className="relative flex flex-col rounded-lg border-2 border-site-night bg-white p-7 shadow-[0_10px_30px_rgba(11,31,68,0.12)]">
          <span className="absolute -top-[13px] left-7 h-[26px] rounded-full bg-site-orange px-3 font-display text-xs leading-[26px] font-bold text-site-night">{t('price1Tag')}</span>
          <h3 className="font-display text-lg leading-[1.3] font-bold text-site-text-2">{t('price1Title')}</h3>
          <p className={amount}>
            {t('price1Amount')} <small className={unit}>{t('price1Unit')}</small>
          </p>
          <ul className={list}>
            {(['price1a', 'price1b', 'price1c'] as const).map((item) => (
              <li key={item} className="flex gap-2.5">
                <Check />
                {t(item)}
              </li>
            ))}
          </ul>
        </article>
        <article className="flex flex-col rounded-lg border border-site-line bg-white p-7">
          <h3 className="font-display text-lg leading-[1.3] font-bold text-site-text-2">{t('price2Title')}</h3>
          <p className={amount}>
            {t('price2Amount')} <small className={unit}>{t('price2Unit')}</small>
          </p>
          <ul className={list}>
            {(['price2a', 'price2b', 'price2c'] as const).map((item) => (
              <li key={item} className="flex gap-2.5">
                <Check />
                {t(item)}
              </li>
            ))}
          </ul>
        </article>
        <article className="flex flex-col rounded-lg border border-site-line bg-white p-7">
          <h3 className="flex flex-wrap items-center gap-2 font-display text-lg leading-[1.3] font-bold text-site-text-2">
            {t('price3Title')}
            <Soon>{t('soon')}</Soon>
          </h3>
          <p className={amount}>{t('price3Amount')}</p>
          <ul className={list}>
            {(['price3a', 'price3b', 'price3c'] as const).map((item) => (
              <li key={item} className="flex gap-2.5">
                <Check />
                {t(item)}
              </li>
            ))}
          </ul>
        </article>
      </div>
      <p className="mt-5 flex flex-wrap items-center gap-2.5 md:mt-7">
        <span className="mr-1.5 text-sm leading-none font-semibold text-site-muted">{t('payLabel')}</span>
        <span className={method}>
          <CardIcon />
          VNPAY
        </span>
        {['VietQR', 'PayPal', 'Stripe'].map((name) => (
          <span key={name} className={method}>
            {name}
            <Soon>{t('paySoon')}</Soon>
          </span>
        ))}
      </p>
    </>
  );
}

/** Danh sách câu hỏi (.faq): thẻ details, mở được không cần JavaScript. */
export async function FaqList() {
  const t = await getTranslations('site.home');

  return (
    <div className="flex max-w-[900px] flex-col gap-3">
      {FAQ.map((item, index) => (
        <details key={item} open={index === 0} className="group rounded-lg border border-site-line bg-white open:border-[#c9d6f2] open:shadow-[0_6px_18px_rgba(11,31,68,0.06)]">
          <summary className={`flex cursor-pointer list-none items-center justify-between gap-5 rounded-lg px-[22px] py-[18px] font-display text-[17px] leading-[1.35] font-bold [&::-webkit-details-marker]:hidden ${FOCUS}`}>
            {t(`${item}Q`)}
            <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" aria-hidden="true" className="shrink-0">
              <path d="M5 12h14" />
              <path d="M12 5v14" className="group-open:hidden" />
            </svg>
          </summary>
          <p className="-mt-2 px-[22px] pb-[18px] text-[15px] leading-[1.6] text-site-muted">{t(`${item}A`)}</p>
        </details>
      ))}
    </div>
  );
}

/** Câu hỏi và câu trả lời dạng chữ thuần, cho dữ liệu có cấu trúc FAQPage. */
export async function faqEntries(): Promise<{ question: string; answer: string }[]> {
  const t = await getTranslations('site.home');
  return FAQ.map((item) => ({ question: t(`${item}Q`), answer: t(`${item}A`) }));
}
