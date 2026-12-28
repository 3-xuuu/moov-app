import type { Metadata } from 'next';
import Link from 'next/link';
import { getLocale, getTranslations } from 'next-intl/server';
import { englishOnlyLang } from '@/i18n/config';
import { pageMetadata } from '@/features/public-site/seo';
import { LegalDocument } from '@/features/public-site/ui/LegalDocument';
import { PartnerTerms } from '@/features/public-site/ui/PartnerTerms';
import { PageHero } from '@/features/public-site/ui/Sections';
import { SiteFooter } from '@/features/public-site/ui/SiteFooter';
import { SiteHeader } from '@/features/public-site/ui/SiteHeader';
import { FOCUS } from '@/features/public-site/ui/styles';
import { siteArea, type AreaSearch } from '@/features/public-site/area';

type Props = { searchParams: Promise<AreaSearch> };

export async function generateMetadata({ searchParams }: Props): Promise<Metadata> {
  const [area, t] = await Promise.all([searchParams.then(siteArea), getTranslations('site.legal.terms')]);
  const partner = area === 'educators';
  return pageMetadata({ title: t(partner ? 'partner.metaTitle' : 'metaTitle'), description: t(partner ? 'partner.metaDescription' : 'metaDescription'), path: '/terms', languages: ['vi', 'en'] });
}

/**
 * app.moovpark.com/terms: điều khoản sử dụng của học sinh và phụ huynh. Có `?from=educators` (chân trang khu trung tâm và form
 * đăng ký trung tâm) thì là điều khoản dành cho đối tác, với thanh trên và chân trang của khu đó (xem
 * `features/public-site/area.ts`). Hai bản đều còn chờ pháp lý duyệt.
 */
export default async function TermsPage({ searchParams }: Props) {
  const [area, t, locale] = await Promise.all([searchParams.then(siteArea), getTranslations('site.legal.terms'), getLocale()]);
  const partner = area === 'educators';
  const other = (
    <p className="mt-2 text-sm font-semibold">
      <Link href={partner ? '/terms' : '/terms?from=educators'} className={`text-site-navy underline ${FOCUS}`}>
        {t(partner ? 'toFamily' : 'toPartner')}
      </Link>
    </p>
  );

  return (
    <>
      <SiteHeader area={area} />
      {/* Văn bản pháp lý chỉ có tiếng Việt và tiếng Anh. */}
      <main lang={englishOnlyLang(locale)}>
        <PageHero title={t(partner ? 'partner.title' : 'title')} lead={t(partner ? 'partner.lead' : 'lead')} />
        {partner ? <PartnerTerms note={other} /> : <LegalDocument doc="terms" note={other} />}
      </main>
      <SiteFooter area={area} />
    </>
  );
}
