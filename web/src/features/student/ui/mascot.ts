import { findWorld, planetImage } from '@/shared/worlds';

/** Robot Moov vẫy tay (`mascot: "robot"` hay chưa chọn linh vật): hình mặc định của màn cửa vào. */
export const ROBOT_ART = { src: '/site/mascot-wave.webp', width: 327, height: 480, className: 'h-[170px] w-auto' };

export type MascotArt = { src: string; width: number; height: number; className?: string };

/**
 * Hình linh vật trung tâm chọn (C4): "robot" là robot Moov, còn lại là slug của một thế giới và dùng hành tinh của thế giới đó. Trung tâm chưa chọn (null) hay slug không còn thì null: người
 * gọi dùng hình mặc định của màn.
 */
export function mascotArt(mascot: string | null | undefined): MascotArt | null {
  if (!mascot) return null;
  if (mascot === 'robot') return ROBOT_ART;
  const world = findWorld(mascot);
  return world ? { src: planetImage(world), width: 320, height: 320, className: 'h-[170px] w-auto' } : null;
}
