/**
 * Dạng bài giới thiệu ở /worlds: 7 loại bài tập chấm điểm của plan mục 4.8 (trừ CONTENT là bài đọc) và phòng thi (EXAM).
 * Để ở file thường, không ở `ui/ActivityTypes.tsx`: giá trị export từ file 'use client' tới Server Component chỉ là tham
 * chiếu, không duyệt được.
 */
export const ACTIVITY_TYPES = ['mcq', 'fill', 'match', 'order', 'numeric', 'flashcard', 'dialogue', 'exam'] as const;
export type ActivityTypeKey = (typeof ACTIVITY_TYPES)[number];
