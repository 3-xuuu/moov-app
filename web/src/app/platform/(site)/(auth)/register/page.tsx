import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { RegisterCenterForm } from '@/features/auth/ui/RegisterCenterForm';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('auth.register');
  return { title: `${t('title')} · Moov App` };
}

export default function RegisterPage() {
  return <RegisterCenterForm appDomain={process.env.APP_DOMAIN ?? 'app.moovpark.com'} />;
}
