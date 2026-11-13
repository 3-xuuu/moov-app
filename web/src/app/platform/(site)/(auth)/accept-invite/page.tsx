import type { Metadata } from 'next';
import { getTranslations } from 'next-intl/server';
import { AcceptInviteForm } from '@/features/auth/ui/AcceptInviteForm';
import { AuthCentered, AuthPanel } from '@/features/auth/ui/AuthShell';

/* eslint-disable @next/next/no-img-element -- ảnh tĩnh, không qua image optimizer (AGENTS.md, mục Giao diện) */

type Props = { searchParams: Promise<{ token?: string; needsPassword?: string }> };

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations('auth.acceptInvite');
  return { title: `${t('title')} · Moov App`, robots: { index: false }, referrer: 'no-referrer' };
}

/**
 * Nhận lời mời giáo viên (Figma v3): robot bên trái thẻ, thẻ có tiêu đề và form. Figma còn khối tên trung tâm, người mời
 * và email đã điền sẵn: link mời chỉ mang mã, api chưa có endpoint đọc thông tin lời mời nên màn này chưa có phần đó.
 */
export default async function AcceptInvitePage({ searchParams }: Props) {
  const { token, needsPassword } = await searchParams;
  const t = await getTranslations('auth.acceptInvite');
  return (
    <AuthCentered>
      <div className="flex w-full max-w-[860px] items-center justify-center gap-10 lg:gap-16">
        <img src="/site/mascot-hint.webp" alt="" width={268} height={480} className="site-float hidden h-[360px] w-auto shrink-0 md:block" />
        <AuthPanel title={t('title')}>
          <AcceptInviteForm token={token} needsPassword={needsPassword === '1'} />
        </AuthPanel>
      </div>
    </AuthCentered>
  );
}
