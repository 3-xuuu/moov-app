import { getTranslations } from 'next-intl/server';

type Props = { params: Promise<{ slug: string }> };

/** <slug>.app.moovpark.com — app học sinh (PWA). Nội dung làm từ tuần 2. */
export default async function StudentHomePage({ params }: Props) {
  const { slug } = await params;
  const t = await getTranslations('student');

  return (
    <main className="mx-auto max-w-md px-4 py-16">
      <h1 className="text-2xl font-semibold">{slug}</h1>
      <p className="mt-3 text-slate-600">{t('comingSoon')}</p>
    </main>
  );
}
