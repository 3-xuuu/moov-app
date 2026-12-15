import { MAX_PINS, PIN_MAX, type TrailScene, type WorldArt } from '@/shared/worldScene';
import type { WorldAsset } from './worldsApi';

/** Cùng ngưỡng với `SeamBlender.WARN_ABOVE` của api: điểm khớp mép trên dưới của ảnh gốc, trên mức này chỗ nối sẽ thấy. */
export const SEAM_WARN_ABOVE = 24;

const clamp = (n: number) => Math.max(0, Math.min(PIN_MAX, Math.round(n)));

/** Địa chỉ ảnh tile: mẫu Moov ở `public/site/trail`, ảnh trung tâm ở địa chỉ công khai của asset (rỗng nếu asset đã bị xoá). */
export function tileSrc(art: WorldArt, assets: readonly WorldAsset[]): string {
  if ('moov' in art) return `/site/trail/${art.moov}.webp`;
  return assets.find((a) => a.id === art.asset)?.url ?? '';
}

export function moveTrailPin(scene: TrailScene, index: number, x: number, y: number): TrailScene {
  if (!scene.tile.pins[index]) return scene;
  const pins = scene.tile.pins.map((p, i) => (i === index ? ([clamp(x), clamp(y)] as [number, number]) : p));
  return { ...scene, tile: { ...scene.tile, pins } };
}

/** Chấm mới ở giữa, cách chấm cuối 10% xuống dưới (kẹp trong ảnh): người soạn kéo nó vào đúng chỗ. */
export function addTrailPin(scene: TrailScene): TrailScene {
  const pins = scene.tile.pins;
  if (pins.length >= MAX_PINS) return scene;
  const last = pins[pins.length - 1];
  const next: [number, number] = [last ? last[0] : 500, last ? clamp(last[1] + 100) : 500];
  return { ...scene, tile: { ...scene.tile, pins: [...pins, next] } };
}

export function removeTrailPin(scene: TrailScene): TrailScene {
  if (scene.tile.pins.length <= 1) return scene;
  return { ...scene, tile: { ...scene.tile, pins: scene.tile.pins.slice(0, -1) } };
}

/** Rải đều chiều dọc (giữ x từng chấm): mỗi chấm ở giữa một dải bằng nhau của ảnh. */
export function spreadTrailPins(scene: TrailScene): TrailScene {
  const n = scene.tile.pins.length;
  const pins = scene.tile.pins.map(([x], i) => [x, clamp(((i + 0.5) / n) * PIN_MAX)] as [number, number]);
  return { ...scene, tile: { ...scene.tile, pins } };
}
