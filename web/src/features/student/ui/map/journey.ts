import type { WorldSlug } from '@/shared/worlds';

/**
 * Bộ đồ của Moov AI ở từng thế giới, khi em chưa mua trang phục nào (ảnh `public/site/<tên>.webp`, nền trong suốt). Đại dương, sa mạc, băng tuyết chưa có bộ đồ riêng nên tạm dùng tư thế thường.
 */
const MASCOT: Record<WorldSlug, string> = {
  sky: 'mascot-rocket',
  jungle: 'outfit-explorer',
  ocean: 'mascot-speak',
  pyramid: 'outfit-explorer',
  space: 'outfit-astronaut',
  robot: 'mascot-hint',
  ice: 'mascot-wave',
  castle: 'outfit-knight',
};

export const mascotImage = (slug: WorldSlug) => `/site/${MASCOT[slug]}.webp`;
