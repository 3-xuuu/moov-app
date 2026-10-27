'use client';

import { useTranslations } from 'next-intl';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';

export default function MoovAdminError({ reset }: { error: Error; reset: () => void }) {
  const t = useTranslations();
  return (
    <div className="flex max-w-[420px] flex-col gap-3">
      <Notice tone="error">{t('errors.generic')}</Notice>
      <Button className="self-start" onClick={reset}>
        {t('common.retry')}
      </Button>
    </div>
  );
}
