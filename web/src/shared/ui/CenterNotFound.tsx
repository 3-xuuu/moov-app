import { getTranslations } from 'next-intl/server';
import { moovOrigin } from '@/shared/api/server';
import { ErrorScreen } from './ErrorScreen';

/** Địa chỉ không của trung tâm nào: lối ra duy nhất là trang tìm khoá ở trang Moov. */
export async function CenterNotFound() {
  const t = await getTranslations('errorScreen');
  return (
    <ErrorScreen
      skin="site"
      kind="noCenter"
      title={t('noCenter.title')}
      body={t('noCenter.body')}
      code={t('code', { code: '404' })}
      action={{ label: t('findCenter'), href: `${await moovOrigin()}/parents` }}
    />
  );
}
