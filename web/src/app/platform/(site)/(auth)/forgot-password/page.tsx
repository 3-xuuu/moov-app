import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { AuthCentered, AuthPanel } from '@/features/auth/ui/AuthShell';
import { ForgotPasswordForm } from '@/features/auth/ui/ForgotPasswordForm';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('auth.forgot');
  return { title: `${t('title')} · Moov App` };
}

export default async function ForgotPasswordPage() {
  const t = await getTranslations('auth.forgot');
  return (
    <AuthCentered>
    <AuthPanel title={t('title')} subtitle={t('subtitle')}>
      <ForgotPasswordForm />
    </AuthPanel>
    </AuthCentered>
  );
}
