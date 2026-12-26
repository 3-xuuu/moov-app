import type { components } from '@/shared/api/schema';

/** Kiểu của các endpoint bài nghe, lấy từ `schema.d.ts`; trường api luôn trả thì bỏ dấu `?`. */

/** `POST /api/student/exams/{attemptId}/plays/{activityId}`. */
export type PlaysState = Required<components['schemas']['ListeningPlayCount']>;

/** `GET /api/admin/ai/listening-audio/quote`. `centerCredits` null khi người hỏi không phải chủ trung tâm. */
export type ListeningQuote = Omit<Required<components['schemas']['ListeningAudioQuote']>, 'centerCredits'> & { centerCredits: number | null };

/** `POST /api/admin/ai/listening-audio`. */
export type ListeningAudioRequest = components['schemas']['ListeningAudioRequest'];
export type ListeningAudio = Required<components['schemas']['ListeningAudioResult']>;
