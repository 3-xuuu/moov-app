import { getTranslations } from 'next-intl/server';
import { CardIcon, CoinsIcon, PuzzleIcon, ShieldIcon } from './icons';
import { Check, Soon } from './Sections';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */

/**
 * Khối nội dung của khu trung tâm (`/educators/*`), chữ ở `site.edu`. Không dùng ở khu gia đình: phụ huynh không gặp
 * credit, giá hay Studio (plan mục "Web công khai", tách hai khu).
 */

const STEPS = [
  { key: 'step1', img: 'icon-coin' },
  { key: 'step2', img: 'icon-gift' },
  { key: 'step3', img: 'icon-school' },
] as const;

/** Ba thẻ của khối nhà giáo dục (.b2b-card), đặt trên nền navy. */
export async function B2bCards() {
  const t = await getTranslations('site.edu');

  return (
    <>
      <div className="site-reveal grid gap-5 lg:grid-cols-3">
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
            {t('card3Tags').split(',').map((tag) => tag.trim()).map((tag) => (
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

/** Ba bước của trung tâm (.steps3): xếp dọc khi hẹp. */
export async function Steps() {
  const t = await getTranslations('site.edu');

  return (
    <>
      <ol className="site-reveal relative grid gap-10 md:grid-cols-3 md:gap-7">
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

/** Bảng giá: ba thẻ (.price-grid) và dòng phương thức thanh toán. */
export async function Pricing() {
  const t = await getTranslations('site.edu');
  const list = 'mt-[18px] flex flex-col gap-2.5 text-[14.5px] leading-[1.5] text-site-text-2';
  const amount = 'mt-3.5 font-display text-[44px] leading-[1.05] font-extrabold';
  const unit = 'font-body text-base font-semibold text-site-muted';
  const method = 'inline-flex h-9 items-center gap-2 rounded-lg border border-site-line-2 bg-white px-3.5 text-[13px] font-bold text-site-text-2';

  return (
    <>
      <div className="site-reveal grid gap-6 pt-3 lg:grid-cols-3 lg:gap-5">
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
        <span className={method}>
          <CardIcon />
          PayPal
        </span>
        {['VietQR', 'Stripe'].map((name) => (
          <span key={name} className={method}>
            {name}
            <Soon>{t('paySoon')}</Soon>
          </span>
        ))}
      </p>
    </>
  );
}
