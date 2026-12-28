import type { Metadata } from 'next';
import { notFound, redirect } from 'next/navigation';
import { getFormatter, getTranslations } from 'next-intl/server';
import { getPrivacyPolicy, getPublicCenter } from '@/shared/api/server';
import { CenterPublicShell } from '@/shared/ui/CenterPublicShell';

type Props = { params: Promise<{ slug: string }> };

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('privacyPolicy');
  return { title: t('title') };
}

/**
 * <slug>.app.moovpark.com/privacy-policy: chính sách bảo mật do trung tâm soạn (V183). Khác `/privacy` của Moov App ở trang Moov. Văn bản là chữ thuần, đoạn cách nhau
 * bằng dòng trống; React tự thoát ký tự nên không bao giờ thành HTML.
 */
export default async function CenterPrivacyPolicyPage({ params }: Props) {
  const { slug } = await params;
  const center = await getPublicCenter(slug);
  if (!center) notFound();
  const policy = await getPrivacyPolicy(slug);
  if (policy.url) redirect(policy.url);
  if (!policy.text) notFound();
  const [t, format] = await Promise.all([getTranslations('privacyPolicy'), getFormatter()]);

  return (
    <CenterPublicShell center={center}>
      <article className="mx-auto max-w-[68ch]">
        <h1 className="font-display text-3xl leading-tight font-extrabold break-words">{t('title')}</h1>
        <p className="mt-2 font-display text-lg font-bold break-words">{center.name}</p>
        {policy.updatedAt ? <p className="mt-1 text-sm text-site-muted">{t('updated', { date: format.dateTime(new Date(policy.updatedAt), { day: '2-digit', month: '2-digit', year: 'numeric' }) })}</p> : null}
        <div className="mt-6 flex flex-col gap-4 text-base leading-[1.7] break-words text-site-text-2">
          {policy.text.split(/\n\s*\n/).map((paragraph, index) => (
            <p key={index} className="whitespace-pre-line">
              {paragraph}
            </p>
          ))}
        </div>
      </article>
    </CenterPublicShell>
  );
}
