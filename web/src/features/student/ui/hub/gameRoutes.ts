/**
 * Màn game (C6, Figma v3 mục 2): nền navy, khung trắng nổi có ribbon tiêu đề, HUD ô icon ở máy tính. Màn học (trang chủ, bản đồ, bài học, đề thi, Em, phụ huynh) giữ nền sáng như V1-01.
 * `title` là khoá i18n `student.game.<title>` của ribbon. Đường dẫn khớp theo đoạn đầu (`/shop`, `/shop/...`).
 */
export const GAME_ROUTES = [
  { path: '/quests', title: 'quests' },
  { path: '/leaderboard', title: 'leaderboard' },
  { path: '/profile', title: 'profile' },
  { path: '/shop', title: 'shop' },
  { path: '/vocab', title: 'vocab' },
  { path: '/notifications', title: 'notifications' },
  { path: '/practice/speaking', title: 'speaking' },
  { path: '/practice/writing', title: 'writing' },
  { path: '/practice', title: 'practice' },
] as const;

export type GameTitle = (typeof GAME_ROUTES)[number]['title'];

/** Màn game ứng với đường dẫn, hoặc null nếu là màn học. */
export function gameRouteOf(pathname: string): (typeof GAME_ROUTES)[number] | null {
  return GAME_ROUTES.find((route) => pathname === route.path || pathname.startsWith(`${route.path}/`)) ?? null;
}
