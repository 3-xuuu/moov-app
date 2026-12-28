import { getTranslations } from 'next-intl/server';
import { ErrorScreen, type ErrorSkin } from './ErrorScreen';

/** Màn "không có trang" của mọi `not-found.tsx` (Nhóm 17, E1). `home`: trang chủ của khu đang đứng. */
export async function PageNotFound({ skin, home, frame }: { skin: ErrorSkin; home: string; frame?: 'page' | 'block' }) {
  const t = await getTranslations('errorScreen');
  return (
    <ErrorScreen
      skin={skin}
      frame={frame}
      kind="notFound"
      title={t('notFound.title')}
      body={t(skin === 'kid' ? 'notFound.kidBody' : 'notFound.body')}
      code={t('code', { code: '404' })}
      action={{ label: t('home'), href: home }}
    />
  );
}
