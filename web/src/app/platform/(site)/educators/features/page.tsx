import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import Link from 'next/link';
import { ACTIVITY_TYPES } from '@/features/public-site/activityTypes';
import { CONTACT } from '@/features/public-site/contact';
import { registerCta, siteWithoutApi } from '@/features/public-site/apiMode';
import { pageMetadata } from '@/features/public-site/seo';
import { BrandPhone, CodeBatch, HomeScreenIcons, ReportTable, StudioWindow, TickList } from '@/features/public-site/ui/EduFeatures';
import { CheckIcon, ShieldIcon } from '@/features/public-site/ui/icons';
import { CtaBand, Soon } from '@/features/public-site/ui/Sections';
import { SiteFooter } from '@/features/public-site/ui/SiteFooter';
import { SiteHeader } from '@/features/public-site/ui/SiteHeader';
import { BTN_ORANGE, BTN_OUTLINE, FOCUS, H2, LEAD, WRAP } from '@/features/public-site/ui/styles';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('site.pages.features');
  return pageMetadata({ title: t('metaTitle'), description: t('metaDescription'), path: '/educators/features' });
}

const SAFETY = ['safe1', 'safe2', 'safe3', 'safe4', 'safe5', 'safe6'] as const;
/** `soon`: có api nhưng chưa có màn quản trị trên web (bảng xếp hạng bật/tắt B5, nạp VNPAY B8, Kho Moov B1). Có màn rồi thì bỏ cờ. */
const OPS = [
  { key: 'ops1', img: 'icon-school', soon: false },
  { key: 'ops2', img: 'icon-vocab', soon: false },
  { key: 'ops3', img: 'planet-sky', soon: false },
  { key: 'ops4', img: 'badge-streak', soon: true },
  { key: 'ops5', img: 'icon-coin', soon: true },
  { key: 'ops6', img: 'badge-book', soon: true },
] as const;
const TYPE_TONES = ['bg-[#e6f8fb]', 'bg-[#fff1e6]', 'bg-[#e8f8ee]', 'bg-[#f1ecff]', 'bg-[#fff6d6]', 'bg-[#fde8f1]', 'bg-[#e6f0ff]', 'bg-[#eef4fb]'] as const;

/**
 * app.moovpark.com/educators/features (khu trung tâm). Mỗi nhóm tính năng một bố cục: màn đầu có điện thoại mang thương hiệu
 * trung tâm, Studio, 7 dạng bài, phát mã và thẻ QR, thương hiệu riêng (nền navy), báo cáo, bảo vệ dữ liệu, vận hành. Mảnh
 * giao diện ở `ui/EduFeatures.tsx` là hình minh hoạ với dữ liệu mẫu. Tính năng có api nhưng chưa có màn quản trị ghi
 * "Sắp ra mắt" (gửi mã qua email B7, báo cáo B6, bảng xếp hạng, nạp VNPAY, Kho Moov).
 */
export default async function FeaturesPage() {
  const [t, tp, te, tc, tw] = await Promise.all([
    getTranslations('site.features'),
    getTranslations('site.pages.features'),
    getTranslations('site.edu'),
    getTranslations('site.contact'),
    getTranslations('site.worlds'),
  ]);
  const soon = <Soon>{te('soon')}</Soon>;
  // Chưa có backend (apiMode.ts): đăng ký thành nhắn Zalo, nên bỏ nút Zalo thứ hai cho khỏi trùng.
  const offline = siteWithoutApi();
  const register = await registerCta(te('b2bRegister'));

  return (
    <>
      <SiteHeader area="educators" current="features" />
      <main>
        {/* Màn đầu: chữ bên trái, điện thoại app của trung tâm bên phải, hành tinh trôi quanh. */}
        <section className="relative overflow-hidden bg-site-paper-2">
          <div className={`site-reveal ${WRAP} grid items-center gap-10 py-12 md:py-16 lg:grid-cols-[6fr_5fr] lg:py-20`}>
            <div>
              <h1 className="max-w-[640px] font-display text-[34px] leading-[1.08] font-extrabold tracking-[-0.01em] text-balance md:text-5xl lg:text-[56px]">{tp('title')}</h1>
              <p className="mt-4 max-w-[560px] text-base leading-[1.6] text-site-text-2 md:text-lg">{tp('lead')}</p>
              <div className="mt-7 flex flex-col gap-3 sm:flex-row sm:gap-3.5">
                <Link href={register.href} className={`${BTN_ORANGE} h-[52px] px-[22px] text-[15px] ${FOCUS}`}>
                  {register.label}
                </Link>
                {offline ? null : (
                  <a href={CONTACT.zalo} target="_blank" rel="noopener noreferrer" className={`${BTN_OUTLINE} h-[52px] px-[22px] text-[15px] ${FOCUS}`}>
                    {tc('consult')}
                  </a>
                )}
              </div>
            </div>
            <div className="relative mx-auto flex justify-center lg:mx-0">
              <img src="/site/planet-ocean.webp" alt="" width={400} height={420} className="site-float absolute -top-6 -left-10 w-32 max-sm:hidden" />
              <img src="/site/planet-robot.webp" alt="" width={389} height={420} className="site-float absolute -right-6 bottom-6 w-28 max-sm:hidden" />
              <BrandPhone />
            </div>
          </div>
        </section>

        {/* Studio: chữ trái, cửa sổ Studio phải. */}
        <section className={`site-reveal ${WRAP} grid items-center gap-10 py-14 md:py-[88px] lg:grid-cols-[5fr_7fr] lg:gap-14`}>
          <div>
            <h2 className={H2}>{t('studioTitle')}</h2>
            <p className={LEAD}>{t('studioLead')}</p>
            <TickList items={(['studio1', 'studio2', 'studio3', 'studio4'] as const).map((key) => ({ key, content: t(key) }))} />
          </div>
          <StudioWindow />
        </section>

        {/* 7 dạng bài: lưới ô màu, mỗi ô một dạng. */}
        <section className="bg-site-paper-2">
          <div className={`site-reveal ${WRAP} py-14 md:py-[88px]`}>
            <h2 className={H2}>{t('typesTitle')}</h2>
            <p className={LEAD}>{t('typesLead')}</p>
            <ul className="mt-10 grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
              {ACTIVITY_TYPES.map((key, index) => (
                <li key={key} className={`rounded-3xl p-5 ${TYPE_TONES[index]}`}>
                  <span aria-hidden="true" className="grid size-10 place-items-center rounded-xl bg-white font-display text-base font-extrabold text-site-navy shadow-[0_3px_0_var(--site-lift)]">
                    {index + 1}
                  </span>
                  <h3 className="mt-4 font-display text-lg leading-[1.25] font-extrabold">{tw(`${key}Title`)}</h3>
                  <p className="mt-1.5 text-[15px] leading-[1.55] text-site-text-2">{tw(`${key}Body`)}</p>
                </li>
              ))}
            </ul>
          </div>
        </section>

        {/* Phát mã: lô mã và thẻ QR bên trái, chữ bên phải (đảo chiều so với Studio). */}
        <section className={`site-reveal ${WRAP} grid items-center gap-10 py-14 md:py-[88px] lg:grid-cols-[6fr_5fr] lg:gap-14`}>
          <div className="lg:order-2">
            <h2 className={H2}>{t('codesTitle')}</h2>
            <p className={LEAD}>{t('codesLead')}</p>
            <TickList
              items={[
                { key: 'codes1', content: t('codes1') },
                { key: 'codes2', content: t('codes2') },
                { key: 'codes3', content: t('codes3') },
                {
                  key: 'codes4',
                  content: (
                    <span className="inline-flex flex-wrap items-center gap-2">
                      {t('codes4')} {soon}
                    </span>
                  ),
                },
              ]}
            />
          </div>
          <div className="lg:order-1">
            <CodeBatch />
          </div>
        </section>

        {/* Thương hiệu riêng: nền navy, ba điện thoại khác màu và màn hình chính của học sinh. */}
        <section className="overflow-hidden bg-site-night bg-[radial-gradient(90%_120%_at_85%_0%,#1b3a8a_0%,#0b1f44_60%)] text-white">
          <div className={`site-reveal ${WRAP} grid items-center gap-12 py-14 md:py-[88px] lg:grid-cols-[5fr_7fr]`}>
            <div>
              <h2 className={H2}>{t('brandTitle')}</h2>
              <p className={`${LEAD} text-site-sky-text`}>{t('brandLead')}</p>
              <div className="mt-8 max-w-[420px]">
                <HomeScreenIcons />
              </div>
            </div>
            <div className="flex items-end justify-center gap-4 overflow-hidden pb-2 sm:gap-6">
              <div className="max-sm:hidden">
                <BrandPhone small color="#f59e0b" name="Toán Ánh Dương" planet="planet-desert" />
              </div>
              <BrandPhone color="#7c3aed" name="Robo Kids" planet="planet-robot" />
              <div className="max-md:hidden">
                <BrandPhone small color="#16a34a" name="Hoa Mai" planet="planet-jungle" />
              </div>
            </div>
          </div>
        </section>

        {/* Báo cáo: chữ trên, bảng rộng bên dưới. */}
        <section className={`site-reveal ${WRAP} py-14 md:py-[88px]`}>
          <h2 className={`${H2} flex flex-wrap items-center gap-3`}>
            {t('reportsTitle')} {soon}
          </h2>
          <p className={LEAD}>{t('reportsLead')}</p>
          <div className="mt-10">
            <ReportTable />
          </div>
        </section>

        {/* Bảo vệ: lưới 3x2 trên nền nhạt, mỗi ô có khiên. */}
        <section className="bg-site-paper-2">
          <div className={`site-reveal ${WRAP} py-14 md:py-[88px]`}>
            <h2 className={H2}>{t('safetyTitle')}</h2>
            <p className={LEAD}>{t('safetyLead')}</p>
            <ul className="mt-10 grid gap-x-10 gap-y-8 sm:grid-cols-2 lg:grid-cols-3">
              {SAFETY.map((key) => (
                <li key={key} className="flex gap-4">
                  <span aria-hidden="true" className="grid size-11 shrink-0 place-items-center rounded-2xl bg-site-night text-site-cyan">
                    <ShieldIcon size={22} />
                  </span>
                  <div>
                    <h3 className="font-display text-lg leading-[1.3] font-bold">{t(`${key}Title`)}</h3>
                    <p className="mt-1.5 text-[15px] leading-[1.6] text-site-text-2">{t(`${key}Body`)}</p>
                  </div>
                </li>
              ))}
            </ul>
          </div>
        </section>

        {/* Vận hành: thẻ có hình nhỏ. */}
        <section className={`site-reveal ${WRAP} py-14 md:py-[88px]`}>
          <h2 className={H2}>{t('opsTitle')}</h2>
          <p className={LEAD}>{t('opsLead')}</p>
          <ul className="mt-10 grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
            {OPS.map((item) => (
              <li key={item.key} className="flex gap-4 rounded-3xl border border-site-line bg-white p-5">
                <img src={`/site/${item.img}.webp`} alt="" width={200} height={200} loading="lazy" className="size-14 shrink-0 object-contain" />
                <div>
                  <h3 className="flex flex-wrap items-center gap-2 font-display text-lg leading-[1.3] font-bold">
                    {t(`${item.key}Title`)}
                    {item.soon ? soon : null}
                  </h3>
                  <p className="mt-1.5 text-[15px] leading-[1.55] text-site-text-2">{t(`${item.key}Body`)}</p>
                </div>
              </li>
            ))}
          </ul>
          <p className="mt-8 flex items-start gap-2 text-[15px] font-semibold text-site-text-2">
            <CheckIcon size={18} className="mt-0.5 shrink-0 text-[#22a55b]" />
            {te('faq2A')}
          </p>
        </section>

        <CtaBand title={tp('ctaTitle')} lead={tp('ctaLead')} primary={{ href: register.href, label: register.label }} secondary={offline ? undefined : { href: CONTACT.zalo, label: tc('consult') }} />
      </main>
      <SiteFooter area="educators" />
    </>
  );
}
