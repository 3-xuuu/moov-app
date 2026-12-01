import type { ReactNode } from 'react';
import { HubTabBar } from './HubTabBar';
import { LevelUpDialog } from './LevelUpDialog';
import { HubTopBar } from './HubTopBar';

/**
 * Khung các màn chính: thanh trên (V1-01: trung tâm, điều hướng, chuỗi ngày, XP, Em) và trên điện thoại thanh dưới
 * (V3-07: Trang chủ, Bản đồ, Em). Xếp hạng, Sổ tay, Thông báo, Nhiệm vụ của Figma chưa có: Sổ tay, Thông báo, Nhiệm vụ là
 * GĐ2; Xếp hạng thêm khi làm màn bảng xếp hạng.
 */
export function StudentChrome({ slug, name, logoUrl, children }: { slug: string; name: string; logoUrl: string | null; children: ReactNode }) {
  return (
    <div className="flex min-h-dvh flex-col">
      <HubTopBar slug={slug} name={name} logoUrl={logoUrl} />
      <main className="mx-auto w-full max-w-[1440px] flex-1 px-4 pt-4 pb-[calc(6rem+env(safe-area-inset-bottom))] sm:px-7 lg:pt-6 lg:pb-12">{children}</main>
      <HubTabBar />
      <LevelUpDialog slug={slug} />
    </div>
  );
}
