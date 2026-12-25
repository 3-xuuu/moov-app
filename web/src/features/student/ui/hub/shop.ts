'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { sfx } from '../fx/sfx';
import { api } from '@/shared/api/http';
import type { components } from '@/shared/api/schema';
import { useStudentMe } from '../useStudentMe';
import { QUESTS_KEY, SHOP_KEY } from './keys';

export type ShopCatalog = components['schemas']['ShopCatalog'];
export type ShopEntry = components['schemas']['ShopEntry'];

export { SHOP_KEY } from './keys';

/** Loại vật phẩm theo thứ tự tab: trang phục, khung avatar, theme phòng học (tab "Rương" của Figma không làm, plan GĐ2 mục 8 điểm 12). */
export const SHOP_CATEGORIES = ['OUTFIT', 'FRAME', 'THEME'] as const;
export type ShopCategory = (typeof SHOP_CATEGORIES)[number];

/**
 * Ảnh của mỗi vật phẩm (`public/site/shop/<key>.webp`, chuyển từ `docs/design/assets`). Api chỉ trả `key`; tên và mô tả ở i18n.
 * Món lạ (Moov thêm vật phẩm mới mà web chưa có ảnh) vẫn hiện được, chỉ không có ảnh.
 */
const IMAGES = new Set([
  'outfit-knight', 'outfit-explorer', 'outfit-dj', 'outfit-chef', 'outfit-cowboy', 'outfit-astronaut', 'outfit-pirate', 'outfit-firefighter', 'outfit-scientist', 'outfit-painter', 'outfit-ninja', 'outfit-wizard', 'outfit-hero', 'outfit-doctor', 'outfit-police', 'outfit-soccer', 'outfit-racer', 'outfit-santa', 'outfit-king',
  'frame-neon', 'frame-fire-dragon', 'frame-flower', 'frame-ice', 'frame-rainbow', 'frame-ocean', 'frame-circuit', 'frame-galaxy', 'frame-gold',
  'theme-ocean', 'theme-space', 'theme-desert', 'theme-jungle', 'theme-candy', 'theme-fairy', 'theme-winter', 'theme-dino', 'theme-city', 'theme-sky',
]);
/** Ảnh nền của theme phòng học đang dùng (`progress.theme`), hoặc null. */
export function themeImage(key: string | undefined): string | null {
  return key?.startsWith('theme-') ? itemImage(key) : null;
}

/**
 * Ảnh đầu và vai của một trang phục (vuông, nhân vật nằm giữa: `<key>-bust.webp`, cắt từ ảnh toàn thân) cho avatar tròn. Ảnh toàn thân đặt vào vòng tròn thì nhân vật nhỏ, lệch và mất đầu hay chân.
 * Làm lại ảnh cắt khi thêm trang phục mới (xem `docs/design/tools/bust.py`).
 */
export function outfitBust(key: string | undefined): string | null {
  return key?.startsWith('outfit-') && IMAGES.has(key) ? `/site/shop/${key}-bust.webp` : null;
}

export function itemImage(key: string | undefined): string | null {
  return key && IMAGES.has(key) ? `/site/shop/${key}.webp` : null;
}

/** Danh mục kèm đồ em có và số dư năng lượng (`GET /api/student/shop`). Chỉ cần đăng nhập, không qua cổng "máy đang học". */
export function useShop(options: { enabled?: boolean; fresh?: boolean } = {}) {
  const me = useStudentMe();
  // `fresh`: luôn tải lại khi mount (hộp lên cấp cần cờ `locked` ĐÚNG với cấp mới, không dùng bản cache cũ); `enabled` false: chưa tải (hộp chỉ cần danh mục khi sắp hiện).
  return useQuery({ queryKey: SHOP_KEY, queryFn: () => api.get<ShopCatalog>('/api/student/shop'), enabled: !!me.data && (options.enabled ?? true), staleTime: options.fresh ? 0 : 30_000 });
}

/**
 * Mua, mặc và bỏ mặc. Mua trừ năng lượng (làm mới danh mục, nhiệm vụ nơi có số dư, và tiến độ nơi có trang phục đang dùng).
 * Api khoá dòng thống kê của em nên bấm nhanh hai lệnh vẫn không làm hai món cùng loại cùng "đang dùng".
 */
export function useShopAction() {
  const queryClient = useQueryClient();
  return useMutation({
    // `price`: giá em đang thấy. Moov tăng giá trong lúc màn còn mở thì api trả ITEM_PRICE_CHANGED chứ không trừ nhiều hơn.
    mutationFn: (action: { kind: 'buy' | 'equip' | 'unequip'; key: string; price: number }) => {
      const base = `/api/student/shop/items/${encodeURIComponent(action.key)}`;
      if (action.kind === 'buy') return api.post<unknown>(`${base}/buy?price=${action.price}`);
      if (action.kind === 'equip') return api.put<unknown>(`${base}/equip`);
      return api.del<unknown>(`${base}/equip`);
    },
    onSuccess: (_data, action) => {
      if (action.kind === 'buy') sfx.reward();
      else if (action.kind === 'equip') sfx.equip();
      else sfx.unequip();
      return Promise.all([
        queryClient.invalidateQueries({ queryKey: SHOP_KEY }),
        queryClient.invalidateQueries({ queryKey: QUESTS_KEY }),
        queryClient.invalidateQueries({ queryKey: ['student', 'progress'] }),
      ]);
    },
    // Lỗi như ITEM_OWNED (mua từ tab khác) hay ENERGY_INSUFFICIENT cho thấy danh mục đang cũ: đọc lại để nút và số dư đúng.
    onError: () => queryClient.invalidateQueries({ queryKey: SHOP_KEY }),
  });
}
