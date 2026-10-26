import { getTranslations } from 'next-intl/server';

type Props = { params: Promise<{ slug: string }> };

/** <slug>.app.moovpark.com/admin — quản trị trung tâm và Studio. Làm từ tuần 1. */
export default async function CenterAdminHomePage({ params }: Props) {
  const { slug } = await params;
  const t = await getTranslations('centerAdmin');

  return (
    <main className="mx-auto max-w-2xl px-4 py-16">
      <h1 className="text-2xl font-semibold">{t('title', { slug })}</h1>
      <p className="mt-3 text-slate-600">{t('comingSoon')}</p>
    </main>
  );
}
