import type { Metadata } from 'next';
import { notFound } from 'next/navigation';
import type { CSSProperties, ReactNode } from 'react';
import { getPublicCenter, safeColor } from '@/shared/api/server';
import { CenterAvatar } from '@/shared/ui/CenterAvatar';

type Props = { children: ReactNode; params: Promise<{ slug: string }> };

export async function generateMetadata({ params }: Props): Promise<Metadata> {
  const { slug } = await params;
  const center = await getPublicCenter(slug);
  return { title: center?.appName ?? center?.name ?? 'Moov App' };
}

/**
 * Vỏ app học sinh. Màu chính của trung tâm đặt bằng CSS variable --brand (AGENTS.md, mục Giao diện). Chừa safe-area của
 * iPhone (viewportFit cover), chiều cao dùng dvh, và không để kéo màn hình reload giữa lúc làm bài.
 */
export default async function StudentLayout({ children, params }: Props) {
  const { slug } = await params;
  const center = await getPublicCenter(slug);
  if (!center) notFound();

  const brand = safeColor(center.primaryColor);
  const style: CSSProperties & { '--brand'?: string } = brand ? { '--brand': brand } : {};
  const name = center.appName ?? center.name ?? slug;

  return (
    <div data-brand="" style={style} className="min-h-dvh overscroll-y-contain bg-ground pb-[env(safe-area-inset-bottom)]">
      <header className="flex items-center gap-2.5 px-4 pt-[max(env(safe-area-inset-top),0.75rem)] pb-3">
        <CenterAvatar name={name} logoUrl={center.logoUrl} size={32} />
        <span className="truncate font-semibold">{name}</span>
      </header>
      <main className="mx-auto w-full max-w-xl px-4 pb-10 pt-2">{children}</main>
    </div>
  );
}
