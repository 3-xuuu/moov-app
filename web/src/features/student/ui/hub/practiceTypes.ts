/** Loại bài luyện (C6) và đổi đoạn đường dẫn thành loại. Không 'use client': trang (server) và màn hình (client) đều dùng. */
export const PRACTICE_TYPES = ['LISTENING', 'SPEAKING', 'READING', 'WRITING'] as const;
export type PracticeType = (typeof PRACTICE_TYPES)[number];

/** Đoạn đường dẫn (`speaking`, `writing`) thành loại bài; null nếu lạ. */
export function practiceTypeOf(segment: string): PracticeType | null {
  return PRACTICE_TYPES.find((type) => type.toLowerCase() === segment.toLowerCase()) ?? null;
}
