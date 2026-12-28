import type { Metadata } from 'next';
import { getLocale, getTranslations } from 'next-intl/server';
import { notFound } from 'next/navigation';
import { localeTag } from '@/i18n/config';
import { siteWithoutApi } from '@/features/public-site/apiMode';
import { CertificateLookup } from '@/features/public-site/ui/CertificateLookup';
import { SiteFooter } from '@/features/public-site/ui/SiteFooter';
import { SiteHeader } from '@/features/public-site/ui/SiteHeader';
import { H2, LEAD, WRAP } from '@/features/public-site/ui/styles';
import { getCertificate } from '@/shared/api/server';

/** Chứng chỉ không bao giờ vào kết quả tìm kiếm (tên em là dữ liệu của trẻ em): noindex ở mọi trạng thái. */
export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('site.verify');
  return { title: t('metaTitle'), robots: { index: false, follow: false }, referrer: 'no-referrer' };
}

const GRADE_KEYS = { PASS: 'pass', GOOD: 'good', EXCELLENT: 'excellent' } as const;

/**
 * app.moovpark.com/verify và /verify/<mã> (Nhóm 11, K6): tra chứng chỉ bằng mã, song ngữ. Hiện tên, khoá, xếp loại, ngày cấp, đơn vị cấp, trạng thái; KHÔNG hiện tuổi, trường, email, ảnh hay điểm.
 * Luôn ở trang Moov (kể cả khi trung tâm có tên miền riêng) để một địa chỉ xác thực duy nhất. Chưa có backend (apiMode.ts) thì trang này không tồn tại.
 */
export default async function VerifyPage({ params }: { params: Promise<{ code?: string[] }> }) {
  if (siteWithoutApi()) notFound();
  const code = (await params).code?.[0];
  const [t, locale] = await Promise.all([getTranslations('site.verify'), getLocale()]);
  const result = code ? await getCertificate(code) : null;
  const limited = result === 'limited';
  const cert = result === 'limited' ? null : result;

  return (
    <>
      <SiteHeader area="family" />
      <main id="main" className={`${WRAP} py-12 sm:py-16`}>
        <h1 className={H2}>{t('title')}</h1>
        <p className={`${LEAD} mt-3 max-w-xl`}>{t('lead')}</p>
        <div className="mt-8 max-w-xl">
          <CertificateLookup key={code ?? ''} initial={code ?? ''} />
        </div>
        {code && !cert ? (
          <p role="status" className="mt-8 max-w-xl rounded-2xl bg-site-paper-2 p-5 text-lg text-site-ink">{t(limited ? 'limited' : 'notFound')}</p>
        ) : null}
        {cert ? (
          <section aria-labelledby="cert-result" className="mt-8 max-w-xl rounded-3xl border-2 border-site-lift bg-white p-6 shadow-[0_4px_0_var(--site-lift)]">
            <p className={`inline-flex rounded-full px-3 py-1 font-display text-sm font-bold ${cert.status === 'VALID' ? 'bg-site-cyan-soft text-site-ink' : 'bg-site-paper-2 text-site-ink'}`}>
              {cert.status === 'VALID' ? t('valid') : t('revoked')}
            </p>
            <h2 id="cert-result" className="mt-3 font-display text-3xl leading-tight font-bold text-site-ink">{cert.holderName}</h2>
            <dl className="mt-4 grid gap-3 text-lg text-site-text-2">
              <div><dt className="text-sm font-semibold text-site-muted">{t('course')}</dt><dd className="text-site-ink">{cert.courseTitle}</dd></div>
              <div><dt className="text-sm font-semibold text-site-muted">{t('grade')}</dt><dd className="text-site-ink">{t(`grades.${GRADE_KEYS[cert.grade as keyof typeof GRADE_KEYS] ?? 'pass'}`)}</dd></div>
              <div><dt className="text-sm font-semibold text-site-muted">{t('issuedBy')}</dt><dd className="text-site-ink">{cert.centerName}</dd></div>
              <div>
                <dt className="text-sm font-semibold text-site-muted">{t('issuedAt')}</dt>
                <dd className="num text-site-ink">{new Intl.DateTimeFormat(localeTag(locale), { dateStyle: 'long', timeZone: 'Asia/Ho_Chi_Minh' }).format(new Date(cert.issuedAt ?? 0))}</dd>
              </div>
              <div><dt className="text-sm font-semibold text-site-muted">{t('code')}</dt><dd className="num text-site-ink">{cert.publicCode}</dd></div>
            </dl>
            {cert.status === 'REVOKED' ? <p className="mt-4 text-base text-site-text-2">{t('revokedNote')}</p> : null}
          </section>
        ) : null}
      </main>
      <SiteFooter area="family" />
    </>
  );
}
