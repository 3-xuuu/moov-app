import { getTranslations } from 'next-intl/server';

/** Màn chờ chung của các nhóm route học sinh: có lề safe-area, chữ đọc được cho trình đọc màn hình. */
export async function RouteLoading() {
  const t = await getTranslations('common');
  return (
    <p role="status" className="px-4 pt-[max(env(safe-area-inset-top),1.5rem)] text-base text-site-muted">
      {t('loading')}
    </p>
  );
}
