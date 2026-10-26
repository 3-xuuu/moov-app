import { getTranslations } from 'next-intl/server';

/** app.moovpark.com — trang giới thiệu. Đăng ký và đăng nhập trung tâm làm ở tuần 1. */
export default async function PlatformHomePage() {
  const t = await getTranslations('platform');

  return (
    <main className="mx-auto max-w-2xl px-4 py-16">
      <h1 className="text-3xl font-semibold">{t('title')}</h1>
      <p className="mt-3 text-slate-600">{t('tagline')}</p>
    </main>
  );
}
