import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { AuthPanel } from '@/features/auth/ui/AuthShell';
import { CenterChooser } from '@/features/auth/ui/CenterChooser';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('auth.centers');
  return { title: `${t('title')} · Moov App` };
}

export default async function CentersPage() {
  const t = await getTranslations('auth.centers');
  return (
    <AuthPanel title={t('title')} subtitle={t('subtitle')}>
      <CenterChooser />
    </AuthPanel>
  );
}
