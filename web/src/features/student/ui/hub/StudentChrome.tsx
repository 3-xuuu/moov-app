'use client';

import { usePathname } from 'next/navigation';
import type { ReactNode } from 'react';
import { GameFrame } from './GameFrame';
import { GameHud } from './GameHud';
import { gameRouteOf } from './gameRoutes';
import { HubTabBar } from './HubTabBar';
import { HubTopBar } from './HubTopBar';
import { useStudentMe } from '../useStudentMe';
import { LevelUpDialog } from './LevelUpDialog';

/**
 * Khung các màn chính của học sinh (C6). Màn học (trang chủ, bản đồ, đề thi, Em): nền sáng, thanh trên V1-01 (logo và tên trung tâm không menu, nav, chip chuỗi ngày, năng lượng, avatar có Lv).
 * Màn game (Nhiệm vụ, Xếp hạng, Hồ sơ, Cửa hàng, Sổ tay, Thông báo, Luyện nói, Luyện viết; `gameRoutes.ts`): nền navy, HUD ô icon ở máy tính (V2-01), khung trắng nổi có ribbon. Điện thoại có thanh tab
 * dưới (V3-17) ở cả hai loại.
 */
export function StudentChrome({ slug, name, logoUrl, children }: { slug: string; name: string; logoUrl: string | null; children: ReactNode }) {
  const pathname = usePathname();
  const me = useStudentMe();
  // Chưa đăng nhập (đã biết chắc, không phải đang tải) thì khung sáng có tên trung tâm: HUD ô icon và ribbon không có nghĩa khi chưa có tài khoản. Đang tải vẫn dựng khung game để khỏi nháy khung sáng rồi đổi.
  const signedOut = !me.isPending && !me.data;
  const game = signedOut ? null : gameRouteOf(pathname);
  return (
    <div className="flex min-h-dvh flex-col">
      {game ? (
        <>
          <GameHud />
          {/* Điện thoại: ribbon và nút quay lại nằm trong khung game; thanh trên sáng chỉ cho màn học. */}
          <main className="flex-1">
            <GameFrame title={game.title}>{children}</GameFrame>
          </main>
        </>
      ) : (
        <>
          <HubTopBar slug={slug} name={name} logoUrl={logoUrl} />
          <main className="mx-auto w-full max-w-[1440px] flex-1 px-4 pt-4 pb-[calc(6rem+env(safe-area-inset-bottom))] sm:px-7 lg:pt-6 lg:pb-12">{children}</main>
        </>
      )}
      <HubTabBar />
      <LevelUpDialog slug={slug} />
    </div>
  );
}
