import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import Link from 'next/link';
import { RegisterCenterForm } from '@/features/auth/ui/RegisterCenterForm';

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('auth.register');
  return { title: `${t('title')} · Moov App` };
}

export default async function RegisterPage() {
  const t = await getTranslations('auth');
  const tCommon = await getTranslations('common');

  return (
    <RegisterCenterForm
      appDomain={process.env.APP_DOMAIN ?? 'app.moovpark.com'}
      footer={
        <>
          {t('shell.haveAccount')}{' '}
          <Link href="/login" className="font-medium text-accent-ink hover:underline">
            {tCommon('signIn')}
          </Link>
        </>
      }
    />
  );
}
