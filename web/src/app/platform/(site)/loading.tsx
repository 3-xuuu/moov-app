import { getTranslations } from 'next-intl/server';

export default async function Loading() {
  const t = await getTranslations('common');
  return <p className="px-4 py-16 text-base text-muted sm:px-8 lg:px-16">{t('loading')}</p>;
}
