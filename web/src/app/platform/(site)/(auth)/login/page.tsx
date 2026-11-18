import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import Link from 'next/link';
import { AuthPanel, AuthSplit } from '@/features/auth/ui/AuthShell';
import { LoginForm } from '@/features/auth/ui/LoginForm';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh, không qua image optimizer (AGENTS.md, mục Giao diện) */

type Props = { searchParams: Promise<{ next?: string }> };

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('auth.login');
  return { title: `${t('title')} · Moov App` };
}

export default async function LoginPage({ searchParams }: Props) {
  const { next } = await searchParams;
  const t = await getTranslations('auth');

  return (
    <AuthSplit image="/site/auth-login-hd.webp" title={t('shell.loginTitle')} points={[t('shell.loginP1'), t('shell.loginP2')]}>
      <AuthPanel title={t('login.title')} subtitle={t('login.subtitle')}>
        <LoginForm next={next} />
        <p className="mt-5 text-center text-sm text-site-muted">
          {t('shell.noAccount')}{' '}
          <Link href="/register" className="font-semibold text-site-navy hover:underline">
            {t('login.registerFree')}
          </Link>
        </p>
        <div className="mt-5 flex items-start gap-3 rounded-xl border border-[#f4d9bd] bg-[#fff7ee] p-4 text-sm leading-[1.5] text-site-text-2">
          <img src="/site/icon-school.webp" alt="" width={200} height={195} className="size-9 shrink-0 object-contain" />
          <p>
            <strong className="text-site-text">{t('login.studentNoteBold')}</strong> {t('login.studentNote')}
          </p>
        </div>
      </AuthPanel>
    </AuthSplit>
  );
}
