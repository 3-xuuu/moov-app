import type { MapLesson } from '../model';

/** Một phòng (hay một đoạn nối thêm của phòng) trên đường cuộn: các bài của một đoạn chặng. */
export type Placement = {
  key: string;
  roomIndex: number;
  moduleIndex: number;
  /** Số thứ tự của đoạn trong chặng (0 là đoạn đầu) và tổng số đoạn. */
  segment: number;
  segments: number;
  lessons: MapLesson[];
  /** Đoạn cuối của chặng: rương chặng nằm ở đây. */
  endOfModule: boolean;
  /** Phòng cuối của cả khoá: đích đến. */
  finale: boolean;
};

/**
 * Chặng thứ `ordinal` (trong `moduleCount` chặng) nằm ở phòng nào của gói `roomCount` phòng. Chặng đầu luôn ở phòng đầu (cổng), chặng cuối ở phòng cuối (đích). Ít chặng hơn số phòng thì dàn đều
 * (bỏ bớt phòng); nhiều chặng hơn thì lặp các phòng giữa theo vòng. Thuần: kiểm ở `e2e/rooms.spec.ts`.
 */
export function roomIndexFor(ordinal: number, moduleCount: number, roomCount: number): number {
  if (roomCount <= 1 || moduleCount <= 1) return ordinal === 0 || roomCount <= 1 ? 0 : roomCount - 1;
  if (ordinal <= 0) return 0;
  if (ordinal >= moduleCount - 1) return roomCount - 1;
  if (moduleCount <= roomCount) return Math.round((ordinal * (roomCount - 1)) / (moduleCount - 1));
  const middle = Math.max(roomCount - 2, 1);
  return 1 + ((ordinal - 1) % middle);
}

/** Cắt `items` thành các đoạn tối đa `size` phần tử (đoạn cuối có thể ngắn). */
export function chunk<T>(items: readonly T[], size: number): T[][] {
  const out: T[][] = [];
  for (let i = 0; i < items.length; i += size) out.push(items.slice(i, i + size));
  return out;
}

/**
 * Xếp các chặng vào phòng: mỗi chặng một phòng, chặng quá số chỗ của phòng đó thì nối thêm đoạn. `slotsPerRoom[i]` là số chỗ đặt bài của phòng `i` (thế giới riêng mỗi phòng 1 đến 6 chỗ; mẫu Moov
 * luôn 6). Thứ tự là thứ tự đi: phần tử đầu là cổng.
 */
export function placeLessons(modules: readonly MapLesson[][], slotsPerRoom: readonly number[]): Placement[] {
  const out: Placement[] = [];
  modules.forEach((group, ordinal) => {
    const roomIndex = roomIndexFor(ordinal, modules.length, slotsPerRoom.length);
    const parts = chunk(group, Math.max(1, slotsPerRoom[roomIndex]));
    parts.forEach((lessons, segment) => {
      out.push({
        key: `${group[0].module.id ?? ordinal}-${segment}`,
        roomIndex,
        moduleIndex: group[0].moduleIndex,
        segment,
        segments: parts.length,
        lessons,
        endOfModule: segment === parts.length - 1,
        finale: ordinal === modules.length - 1 && segment === parts.length - 1,
      });
    });
  });
  return out;
}
