import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { AuthCentered, AuthPanel } from '@/features/auth/ui/AuthShell';
import { SetPasswordForm } from '@/features/auth/ui/SetPasswordForm';

type Props = { searchParams: Promise<{ token?: string }> };

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('auth.setPassword');
  // Link có token: không để trang lọt vào chỉ mục tìm kiếm hay gửi Referer kèm token.
  return { title: `${t('title')} · Moov App`, robots: { index: false }, referrer: 'no-referrer' };
}

export default async function SetPasswordPage({ searchParams }: Props) {
  const { token } = await searchParams;
  const t = await getTranslations('auth.setPassword');
  return (
    <AuthCentered>
    <AuthPanel title={t('title')} subtitle={t('subtitle')}>
      <SetPasswordForm token={token} />
    </AuthPanel>
    </AuthCentered>
  );
}
