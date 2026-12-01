import type { WorldSlug } from '@/shared/worlds';
import { itemImage } from '../../hub/shop';
import { mascotImage } from '../journey';

/**
 * Nhân vật đứng trên bản đồ (C7): robot Moov AI mặc trang phục em đã mua (`progress.outfit`; ảnh vật phẩm là robot cả người), chưa mua thì robot theo bộ đồ của thế giới (`journey.ts`). Dùng
 * chung cho bản đồ phòng, bản đồ máy tính và đường học.
 */
export function characterSrc(outfit: string | undefined, world: WorldSlug): string {
  return itemImage(outfit) ?? mascotImage(world);
}
