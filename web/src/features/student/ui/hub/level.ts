/**
 * Danh hiệu theo dải cấp (C6): cấp 1-2 Tân binh, 3-5 Nhà thám hiểm, 6-9 Hiệp sĩ, 10-19 Chiến binh, từ 20 Huyền thoại. Tên ở i18n `student.levelTitle.<dải>`; dải là hàm thuần của cấp nên
 * không cần api. Đổi dải ở đây thì đổi cả `messages`.
 */
export const LEVEL_BANDS = [
  { id: 'rookie', from: 1 },
  { id: 'explorer', from: 3 },
  { id: 'knight', from: 6 },
  { id: 'champion', from: 10 },
  { id: 'legend', from: 20 },
] as const;

export type LevelBand = (typeof LEVEL_BANDS)[number]['id'];

export function levelBand(level: number): LevelBand {
  let band: LevelBand = LEVEL_BANDS[0].id;
  for (const candidate of LEVEL_BANDS) {
    if (level >= candidate.from) band = candidate.id;
  }
  return band;
}

/** Khoá localStorage nhớ cấp em đã thấy ở một trung tâm (để biết lúc nào vừa lên cấp). Mỗi học sinh một khoá: máy dùng chung không lẫn. */
export function levelSeenKey(slug: string, studentId: string): string {
  return `moov:level-seen:${slug}:${studentId}`;
}

/**
 * Món vừa mở khi cấp tăng từ `from` lên `to`: cấp yêu cầu nằm trong (from, to], em chưa có, và không còn bị huy hiệu giữ (món cần huy hiệu mà em chưa có thì chưa "mở"). Thuần để test không cần trình duyệt.
 */
export function newlyUnlocked<T extends { requiredLevel?: number; owned?: boolean; locked?: boolean }>(items: readonly T[], from: number, to: number): T[] {
  return items.filter((item) => !item.owned && !item.locked && (item.requiredLevel ?? 1) > from && (item.requiredLevel ?? 1) <= to);
}
