'use client';

import { useTranslations } from 'next-intl';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';

export default function SiteError({ reset }: { error: Error; reset: () => void }) {
  const t = useTranslations();
  return (
    <main className="mx-auto flex w-full max-w-[640px] flex-col items-start gap-4 px-4 py-16">
      <h1 className="text-2xl leading-8 font-bold text-site-ink">{t('site.directory.errorTitle')}</h1>
      <Notice tone="error">{t('errors.generic')}</Notice>
      <Button onClick={reset}>{t('common.retry')}</Button>
    </main>
  );
}
