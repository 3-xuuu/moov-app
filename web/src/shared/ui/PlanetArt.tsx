/* eslint-disable @next/next/no-img-element -- hành tinh tĩnh trong public, không qua image optimizer (AGENTS.md, mục Giao diện) */

import { planetImage, WORLD_BACKDROP, type WorldInfo } from '@/shared/worlds';

/**
 * Hành tinh của một thế giới trên nền gradient của thế giới đó (Figma v3 `.lib-*`): thẻ khoá ở màn Khoá học và thẻ chọn thế giới
 * ở Studio. `className` đặt chiều cao của khung; `size` là cạnh của ảnh hành tinh.
 */
export function PlanetArt({ world, size, className = '', children }: { world: WorldInfo; size: number; className?: string; children?: React.ReactNode }) {
  return (
    <div className={`relative grid place-items-center bg-gradient-to-b ${WORLD_BACKDROP[world.slug]} ${className}`}>
      <img src={planetImage(world)} alt="" width={size} height={size} loading="lazy" className="object-contain" style={{ width: size, height: size }} />
      {children}
    </div>
  );
}
