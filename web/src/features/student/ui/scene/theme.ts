import type { CSSProperties } from 'react';
import { WORLD_MAP_THEME, type WorldSlug } from '@/shared/worlds';

/** Biến CSS cho mọi `SCENE_CARD` bên trong. Nền trơn (null) thì không đặt gì, thẻ về viền xám như cũ. */
export function sceneVars(slug: WorldSlug | null): CSSProperties {
  if (!slug) return {};
  const { main, edge, bg } = WORLD_MAP_THEME[slug];
  return { '--scene-line': main, '--scene-edge': edge, '--scene-soft': bg } as CSSProperties;
}

/** Thẻ `CARD` có viền và gờ theo cảnh đang hiện. Nền thẻ luôn trắng đục để chữ dễ đọc. */
export const SCENE_CARD =
  'rounded-[calc(20px*var(--tenant-radius-scale,1))] border-[3px] border-[var(--scene-line,var(--site-lift))] bg-white shadow-[0_5px_0_var(--scene-edge,var(--site-lift))]';
