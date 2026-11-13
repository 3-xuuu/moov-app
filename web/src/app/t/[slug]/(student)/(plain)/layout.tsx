import Link from 'next/link';
import { notFound } from 'next/navigation';
import type { ReactNode } from 'react';
import { getPublicCenter } from '@/shared/api/server';
import { CenterAvatar } from '@/shared/ui/CenterAvatar';

type Props = { children: ReactNode; params: Promise<{ slug: string }> };

/**
 * Thanh gọn cho kích hoạt mã, bản đồ khoá học và màn làm bài: chỉ logo và tên app, bấm về trang chủ. Các màn này theo Figma
 * v3 có thanh riêng (bản đồ tràn màn hình, màn làm bài có thanh tiến độ); làm lại ở các lát sau.
 */
export default async function PlainLayout({ children, params }: Props) {
  const { slug } = await params;
  const center = await getPublicCenter(slug);
  if (!center) notFound();
  const name = center.appName ?? center.name ?? slug;

  return (
    <>
      <header className="border-b-2 border-site-lift bg-white pt-[env(safe-area-inset-top)]">
        <div className="mx-auto flex h-14 w-full max-w-[1440px] items-center px-4 sm:px-7">
          <Link
            href="/"
            className="flex min-h-11 items-center gap-2.5 rounded-xl pr-2 font-display font-bold text-site-ink focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-site-navy"
          >
            <CenterAvatar name={name} logoUrl={center.logoUrl} size={32} />
            <span className="truncate">{name}</span>
          </Link>
        </div>
      </header>
      <main className="mx-auto w-full max-w-xl px-4 pt-5 pb-10">{children}</main>
    </>
  );
}
