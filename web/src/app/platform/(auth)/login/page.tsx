import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import Link from 'next/link';
import { AuthPanel } from '@/features/auth/ui/AuthShell';
import { LoginForm } from '@/features/auth/ui/LoginForm';

type Props = { searchParams: Promise<{ next?: string }> };

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('auth.login');
  return { title: `${t('title')} · Moov App` };
}

export default async function LoginPage({ searchParams }: Props) {
  const { next } = await searchParams;
  const t = await getTranslations('auth');
  const tCommon = await getTranslations('common');

  return (
    <AuthPanel
      title={t('login.title')}
      subtitle={t('login.subtitle')}
      footer={
        <>
          {t('shell.noAccount')}{' '}
          <Link href="/register" className="font-medium text-accent-ink hover:underline">
            {tCommon('registerCenter')}
          </Link>
        </>
      }
    >
      <LoginForm next={next} />
    </AuthPanel>
  );
}
