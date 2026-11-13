import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { CONTACT, SOCIAL } from '@/features/public-site/contact';
import { siteArea, type AreaSearch } from '@/features/public-site/area';
import { pageMetadata } from '@/features/public-site/seo';
import { ArrowRightIcon, FacebookIcon, InstagramIcon, MailIcon, YoutubeIcon, ZaloIcon } from '@/features/public-site/ui/icons';
import { PageHero } from '@/features/public-site/ui/Sections';
import { SiteFooter } from '@/features/public-site/ui/SiteFooter';
import { SiteHeader } from '@/features/public-site/ui/SiteHeader';
import { H2, WRAP } from '@/features/public-site/ui/styles';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('site.legal.contact');
  return pageMetadata({ title: t('metaTitle'), description: t('metaDescription'), path: '/contact' });
}

const WHO = ['who1', 'who2', 'who3'] as const;
const ICONS = { zalo: ZaloIcon, facebook: FacebookIcon, instagram: InstagramIcon, youtube: YoutubeIcon } as const;
/** Màu nhấn của từng kênh trên ô biểu tượng (chỉ để dễ phân biệt, không phải logo của hãng). */
const TONES = { zalo: 'bg-[#0068ff]', email: 'bg-site-orange', facebook: 'bg-[#1877f2]', instagram: 'bg-[#c13584]', youtube: 'bg-[#e02424]' } as const;

/**
 * app.moovpark.com/contact: ai nên liên hệ ai, rồi các kênh của Moov (`contact.ts`). Chưa có địa chỉ văn phòng và số điện thoại
 * nên không ghi; có thì thêm vào đây và vào JSON-LD ở trang chủ.
 */
export default async function ContactPage({ searchParams }: { searchParams: Promise<AreaSearch> }) {
  const [area, t] = await Promise.all([searchParams.then(siteArea), getTranslations('site.legal.contact')]);
  const channels = [
    { key: 'zalo', label: 'Zalo', href: CONTACT.zalo, external: true },
    { key: 'email', label: CONTACT.email, href: `mailto:${CONTACT.email}`, external: false },
    ...SOCIAL.filter((item) => item.key !== 'zalo').map((item) => ({ key: item.key, label: item.label, href: item.href, external: true })),
  ];

  return (
    <>
      <SiteHeader area={area} />
      <main>
        <PageHero title={t('title')} lead={t('lead')} image={{ src: '/site/mascot-wave.webp', width: 436, height: 640, className: 'w-[150px]' }} />

        <section className={`site-reveal ${WRAP} py-12 md:py-[72px]`}>
          <h2 className={H2}>{t('whoTitle')}</h2>
          <div className="mt-8 grid gap-5 md:mt-10 lg:grid-cols-3">
            {WHO.map((key) => (
              <article key={key} className="rounded-3xl bg-site-paper-2 p-6 md:p-7">
                <h3 className="font-display text-xl leading-[1.25] font-extrabold">{t(`${key}Title`)}</h3>
                <p className="mt-3 text-base leading-[1.65] text-site-text-2">{t(`${key}Body`)}</p>
              </article>
            ))}
          </div>
        </section>

        <section className="bg-site-night bg-[radial-gradient(90%_120%_at_85%_0%,#1b3a8a_0%,#0b1f44_60%)] text-white">
          <div className={`site-reveal ${WRAP} py-12 md:py-[72px]`}>
            <h2 className={H2}>{t('channelsTitle')}</h2>
            <ul className="mt-8 grid gap-4 sm:grid-cols-2 md:mt-10 lg:grid-cols-3">
              {channels.map((channel) => {
                const key = channel.key as keyof typeof TONES;
                const Icon = channel.key === 'email' ? MailIcon : ICONS[channel.key as keyof typeof ICONS];
                return (
                  <li key={channel.key}>
                    <a
                      href={channel.href}
                      {...(channel.external ? { target: '_blank', rel: 'noopener noreferrer' } : {})}
                      className={`group flex min-h-20 items-center gap-4 rounded-2xl bg-white/[0.07] p-4 transition-[background-color,transform] duration-150 hover:-translate-y-0.5 hover:bg-white/[0.13] focus-visible:outline-3 focus-visible:outline-offset-3 focus-visible:outline-white`}
                    >
                      <span aria-hidden="true" className={`grid size-12 shrink-0 place-items-center rounded-xl text-white ${TONES[key]}`}>
                        <Icon size={24} />
                      </span>
                      <span className="min-w-0 flex-1">
                        <span className="block truncate font-display text-lg leading-[1.25] font-bold">{channel.label}</span>
                        <span className="block text-sm text-site-sky-text">{t(`${channel.key}Note`)}</span>
                      </span>
                      <ArrowRightIcon size={20} stroke={2.5} className="shrink-0 transition-transform duration-150 group-hover:translate-x-1" />
                    </a>
                  </li>
                );
              })}
            </ul>
          </div>
        </section>
      </main>
      <SiteFooter area={area} />
    </>
  );
}
