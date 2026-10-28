'use client';

import { useTranslations } from 'next-intl';
import { Button } from '@/shared/ui/Button';
import { Notice } from '@/shared/ui/Notice';

export default function StudentError({ reset }: { error: Error; reset: () => void }) {
  const t = useTranslations();
  return (
    <div className="mx-auto flex max-w-md flex-col gap-3 px-4">
      <Notice tone="error">{t('errors.generic')}</Notice>
      <Button className="h-11 self-start" onClick={reset}>
        {t('common.retry')}
      </Button>
    </div>
  );
}
