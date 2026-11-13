import type { Metadata } from 'next';
import { AuthCentered } from '@/features/auth/ui/AuthShell';
import { CenterChooser, HeaderUser } from '@/features/auth/ui/CenterChooser';
import { getTranslations } from 'next-intl/server';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('auth.centers');
  return { title: `${t('title')} · Moov App` };
}

export default function CentersPage() {
  return (
    <AuthCentered right={<HeaderUser />}>
      <CenterChooser />
    </AuthCentered>
  );
}
