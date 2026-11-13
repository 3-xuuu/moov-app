import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { pageMetadata } from '@/features/public-site/seo';
import { LegalDocument } from '@/features/public-site/ui/LegalDocument';
import { PageHero } from '@/features/public-site/ui/Sections';
import { SiteFooter } from '@/features/public-site/ui/SiteFooter';
import { SiteHeader } from '@/features/public-site/ui/SiteHeader';
import { siteArea, type AreaSearch } from '@/features/public-site/area';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('site.legal.privacy');
  return pageMetadata({ title: t('metaTitle'), description: t('metaDescription'), path: '/privacy' });
}

/**
 * app.moovpark.com/privacy: chính sách bảo mật, dùng chung cho cả hai khu. Link từ chân trang của khu trung tâm có `?from=educators`
 * để trang giữ thanh trên và chân trang của khu đó (xem `features/public-site/area.ts`). Nội dung là bản nháp chờ pháp lý duyệt.
 */
export default async function PrivacyPage({ searchParams }: { searchParams: Promise<AreaSearch> }) {
  const [area, t] = await Promise.all([searchParams.then(siteArea), getTranslations('site.legal.privacy')]);

  return (
    <>
      <SiteHeader area={area} />
      <main>
        <PageHero title={t('title')} lead={t('lead')} />
        <LegalDocument doc="privacy" />
      </main>
      <SiteFooter area={area} />
    </>
  );
}
