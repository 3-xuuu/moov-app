import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { AuthPanel } from '@/features/auth/ui/AuthShell';
import { AcceptInviteForm } from '@/features/auth/ui/AcceptInviteForm';

type Props = { searchParams: Promise<{ token?: string; needsPassword?: string }> };

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('auth.acceptInvite');
  return { title: `${t('title')} · Moov App`, robots: { index: false }, referrer: 'no-referrer' };
}

export default async function AcceptInvitePage({ searchParams }: Props) {
  const { token, needsPassword } = await searchParams;
  const t = await getTranslations('auth.acceptInvite');
  return (
    <AuthPanel title={t('title')}>
      <AcceptInviteForm token={token} needsPassword={needsPassword === '1'} />
    </AuthPanel>
  );
}
