import type { PracticeItem, PracticeList } from './practice';

/** Khoá của mục "Bài trong khoá học": bài không thuộc hệ thi nào (`system` null). */
export const COURSE = 'COURSE';

export type SystemKey = string;

export type SystemChip = { key: SystemKey; name: string; level: string | null; count: number };

const SYSTEMS: Record<string, { name: string; level: string | null }> = {
  STARTERS: { name: 'Starters', level: 'Pre A1' },
  MOVERS: { name: 'Movers', level: 'A1' },
  FLYERS: { name: 'Flyers', level: 'A2' },
  KET: { name: 'KET', level: 'A2' },
  PET: { name: 'PET', level: 'B1' },
  IELTS: { name: 'IELTS', level: null },
  TOEIC: { name: 'TOEIC', level: null },
};

/** Các hệ có đề theo thứ tự api trả, thêm mục bài trong khoá học ở cuối khi có. */
export function systemsOf(practice: PracticeList | undefined): SystemChip[] {
  const chips = (practice?.systems ?? []).flatMap((entry) => {
    const key = entry.system ?? '';
    return key ? [{ key, name: SYSTEMS[key]?.name ?? key, level: SYSTEMS[key]?.level ?? null, count: entry.count ?? 0 }] : [];
  });
  const loose = (practice?.items ?? []).filter((item) => !item.system).length;
  return loose > 0 ? [...chips, { key: COURSE, name: COURSE, level: null, count: loose }] : chips;
}

/** Hệ đang xem: theo địa chỉ; không có thì hệ có đề đang làm dở, rồi hệ đầu tiên. */
export function chosenSystem(systems: SystemChip[], items: PracticeItem[], wanted: string | null): SystemKey | null {
  const doing = items.find((item) => item.state === 'DOING');
  return (systems.find((entry) => entry.key === wanted) ?? systems.find((entry) => doing && entry.key === (doing.system ?? COURSE)) ?? systems[0])?.key ?? null;
}
