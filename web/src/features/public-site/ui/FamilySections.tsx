import { getTranslations } from 'next-intl/server';
import { ContactButtons } from './ContactLinks';
import Link from 'next/link';
import { ArrowRightIcon, CheckIcon, ScanIcon } from './icons';
import { Soon } from './Sections';
import { BTN_ORANGE, FOCUS, H2, LEAD, WRAP } from './styles';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */

/**
 * Khối nội dung của khu gia đình (phụ huynh, học sinh). Chỉ nói việc học sinh làm được; tính năng api chưa có gắn "Sắp
 * ra mắt" (plan mục "Web công khai", tách hai khu).
 */

const FAMILY_STEPS = [
  { key: 'step1', img: 'icon-gift' },
  { key: 'step2', img: 'icon-vocab' },
  { key: 'step3', img: 'planet-sky' },
] as const;

/** Ba bước của gia đình (nhận mã, đăng nhập OTP, nhập mã): cùng kiểu số và đường nối như `.steps3` của Figma. */
export async function FamilySteps() {
  const t = await getTranslations('site.start');

  return (
    <ol className="site-reveal relative grid gap-10 md:grid-cols-3 md:gap-7">
      <li aria-hidden="true" className="absolute top-[46px] right-[16%] left-[16%] hidden border-t-[3px] border-dashed border-[#c9d3e4] md:block" />
      {FAMILY_STEPS.map((step, index) => (
        <li key={step.key} className="relative flex items-start gap-4 md:block md:text-center">
          <span className="relative grid size-[72px] shrink-0 place-items-center rounded-[22px] border-2 border-site-line bg-white shadow-[0_6px_0_var(--site-lift)] md:mx-auto md:size-[92px] md:rounded-[28px]">
            <img src={`/site/${step.img}.webp`} alt="" width={64} height={64} loading="lazy" className="size-12 object-contain md:size-16" />
            <i aria-hidden="true" className="absolute -top-2.5 -right-2.5 size-[30px] rounded-full bg-site-orange text-center font-display text-sm leading-[30px] font-extrabold text-site-night not-italic shadow-[0_3px_0_var(--site-orange-edge)]">
              {index + 1}
            </i>
          </span>
          <div>
            <h3 className="font-display text-lg leading-[1.25] font-extrabold md:mt-[18px] md:text-xl">{t(`${step.key}Title`)}</h3>
            <p className="mt-1.5 text-[15px] leading-[1.55] text-site-text-2 md:mx-auto md:mt-2 md:max-w-[340px] md:px-4">{t(`${step.key}Body`)}</p>
          </div>
        </li>
      ))}
    </ol>
  );
}

/**
 * Thay ô Pass Code khi chưa có backend (apiMode.ts): tra mã cần api, nên hướng dẫn quét QR trên thẻ (QR là link thẳng tới app
 * trung tâm, không cần trang này). Giữ id `pass-code` để nút "Nhập mã thẻ" ở thanh trên vẫn cuộn tới đây.
 */
export async function OfflineCodeCard() {
  const t = await getTranslations('site.offline');

  return (
    <div id="pass-code" className="mt-5 w-full max-w-[600px] scroll-mt-28 rounded-[22px] bg-white p-5 text-site-text shadow-[0_8px_0_rgba(0,0,0,0.25)] md:mt-[26px] md:rounded-[26px] md:p-6">
      <div className="flex items-start gap-4">
        <span aria-hidden="true" className="grid size-14 shrink-0 place-items-center rounded-2xl bg-site-night text-white">
          <ScanIcon size={28} />
        </span>
        <div>
          <p className="font-display text-xl leading-[1.25] font-extrabold">{t('codeTitle')}</p>
          <p className="mt-1.5 text-[15px] leading-[1.55] text-site-text-2">{t('codeBody')}</p>
        </div>
      </div>
      <Link href="/start" className={`${BTN_ORANGE} mt-5 h-[56px] w-full text-[17px] ${FOCUS}`}>
        {t('codeCta')}
        <ArrowRightIcon size={20} stroke={2.5} />
      </Link>
    </div>
  );
}

const SAFETY = ['safety1', 'safety2', 'safety3', 'safety4'] as const;

/**
 * "Con học an toàn": nền navy, robot bên trái, bốn điều cụ thể bên phải. Mỗi điều là việc code đang làm thật (mã hoá liên
 * hệ, bảng xếp hạng chỉ biệt danh, đăng nhập OTP, service worker không cache dữ liệu học sinh), không phải lời hứa chung.
 */
export async function SafetyBlock() {
  const [t, tc] = await Promise.all([getTranslations('site.home'), getTranslations('site.contact')]);

  return (
    <section className="bg-site-night bg-[radial-gradient(90%_120%_at_85%_0%,#1b3a8a_0%,#0b1f44_60%)] text-white">
      <div className={`site-reveal ${WRAP} grid gap-10 py-12 md:py-[88px] lg:grid-cols-[5fr_7fr] lg:items-center lg:gap-16`}>
        <div className="flex items-start gap-6 lg:flex-col">
          <div>
            <h2 className={`${H2} max-w-[440px]`}>{t('safetyTitle')}</h2>
            <p className={`${LEAD} max-w-[440px] text-site-sky-text`}>{t('safetyLead')}</p>
          </div>
          <img src="/site/mascot-wave.webp" alt={t('safetyMascotAlt')} width={436} height={640} loading="lazy" className="site-float hidden w-[150px] shrink-0 sm:block lg:mt-4" />
        </div>
        <ul className="site-reveal grid gap-x-10 gap-y-8 sm:grid-cols-2">
          {SAFETY.map((item) => (
            <li key={item} className="flex gap-3.5">
              <span aria-hidden="true" className="grid size-9 shrink-0 place-items-center rounded-full bg-[#5fe08f] text-site-night">
                <CheckIcon size={18} />
              </span>
              <div>
                <h3 className="font-display text-lg leading-[1.3] font-bold">{t(`${item}Title`)}</h3>
                <p className="mt-1.5 text-[15px] leading-[1.6] text-site-sky-text">{t(`${item}Body`)}</p>
              </div>
            </li>
          ))}
        </ul>
        <div className="flex flex-col gap-5 rounded-3xl bg-white/[0.07] p-6 md:p-8 lg:col-span-2 lg:flex-row lg:items-center lg:justify-between lg:gap-10">
          <div>
            <h3 className="font-display text-xl leading-[1.3] font-bold md:text-2xl">{tc('supportTitle')}</h3>
            <p className="mt-2 max-w-[620px] text-base leading-[1.6] text-site-sky-text">{tc('supportBody')}</p>
          </div>
          <ContactButtons />
        </div>
      </div>
    </section>
  );
}

const JOURNEY = [
  { key: 'j1', img: '/site/world-map-sky-sm.webp', width: 960, height: 540, wide: true },
  { key: 'j2', img: '/site/mascot-celebrate.webp', width: 318, height: 360, wide: false },
  { key: 'j3', img: '/site/badge-streak.webp', width: 200, height: 200, wide: false },
  { key: 'j4', img: '/site/badge-trophy.webp', width: 141, height: 160, wide: false },
] as const;

/**
 * "Một chặng học diễn ra thế nào" (/worlds): bốn chặng nhỏ xếp so le hai bên một đường nét đứt, như lộ trình trên bản đồ
 * của app học sinh (Figma V1-03, V1-14). Bước đầu là ảnh bản đồ lớn; các bước sau là hình nhỏ trên nền nhạt.
 */
export async function JourneySteps() {
  const [t, th] = await Promise.all([getTranslations('site.worlds'), getTranslations('site.home')]);

  return (
    <ol className="site-reveal relative mt-10 flex flex-col gap-12 md:mt-14 md:gap-16">
      <li aria-hidden="true" className="absolute top-10 bottom-10 left-1/2 hidden border-l-[3px] border-dashed border-[#c9d3e4] lg:block" />
      {JOURNEY.map((step, index) => (
        <li key={step.key} className="relative grid items-center gap-6 lg:grid-cols-2 lg:gap-24">
          <div className={index % 2 === 1 ? 'lg:order-2' : ''}>
            {step.wide ? (
              <img src={step.img} alt={t(`${step.key}Alt`)} width={step.width} height={step.height} loading="lazy" className="aspect-video w-full rounded-3xl object-cover" />
            ) : (
              <div className="grid aspect-video place-items-center rounded-3xl bg-site-paper-2">
                <img src={step.img} alt={t(`${step.key}Alt`)} width={step.width} height={step.height} loading="lazy" className="site-float h-[60%] w-auto object-contain" />
              </div>
            )}
          </div>
          <div className={index % 2 === 1 ? 'lg:order-1 lg:text-right' : ''}>
            <span aria-hidden="true" className="grid size-11 place-items-center rounded-full bg-site-orange font-display text-lg font-extrabold text-site-night shadow-[0_3px_0_var(--site-orange-edge)] lg:inline-grid">
              {index + 1}
            </span>
            <h3 className="mt-4 font-display text-2xl leading-[1.2] font-extrabold md:text-[30px]">{t(`${step.key}Title`)}</h3>
            <p className={`mt-3 max-w-[480px] text-base leading-[1.6] text-site-text-2 md:text-lg ${index % 2 === 1 ? 'lg:ml-auto' : ''}`}>{t(`${step.key}Body`)}</p>
            {step.key === 'j3' ? (
              <p className={`mt-3 flex items-center gap-2 text-[15px] font-semibold text-site-text-2 ${index % 2 === 1 ? 'lg:justify-end' : ''}`}>
                {t('j3Soon')}
                <Soon>{th('soon')}</Soon>
              </p>
            ) : null}
          </div>
        </li>
      ))}
    </ol>
  );
}
