import { getTranslations } from 'next-intl/server';

export default async function Loading() {
  const t = await getTranslations('common');
  return <p className="px-4 text-sm text-muted">{t('loading')}</p>;
}
