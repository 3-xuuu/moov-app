import { apiBytes, apiRequest, isApiError } from '@/shared/api/http';

/**
 * Máy khách của proxy đọc to và dịch (K9; api `StageAiController`, `/api/student/stage/*`): dùng cho khối `Translator` của Xưởng App và cho cầu nối extension `text2speech`, `translate` của Sân khấu
 * Khối (`features/activities/stage/stageAiBridge.ts`). Chỉ gửi chữ và mã ngôn ngữ; học sinh và trung tâm do api lấy từ phiên và host. Mọi hạn mức, lọc chữ, công tắc phụ huynh nằm ở api.
 */

export type ProxyAudio = { data: ArrayBuffer; contentType: string };

export async function proxyTranslate(text: string, language: string): Promise<string> {
  const result = await apiRequest<{ text: string }>('/api/student/stage/translate', { method: 'POST', json: { text, language } });
  return result.text;
}

export async function proxySpeech(text: string, language: string): Promise<ProxyAudio> {
  const { data, headers } = await apiBytes('/api/student/stage/speech', { method: 'POST', json: { text, language }, headers: { Accept: 'audio/*, application/json' } });
  return { data, contentType: headers.get('Content-Type') ?? 'application/octet-stream' };
}

/** Mã lỗi để dịch ra câu cho em: mã của api (`STAGE_AI_RATE_LIMITED`, `AI_NOT_ALLOWED`...), `NETWORK` khi mất mạng, `UNKNOWN` còn lại. */
export function proxyErrorCode(error: unknown): string {
  if (isApiError(error)) return /^[A-Z_0-9]{1,40}$/.test(error.code) ? error.code : 'UNKNOWN';
  return 'UNKNOWN';
}

/** Cặp hàm gọi api, đúng hình dạng cầu nối Sân khấu cần. */
export const proxyCalls = { speech: proxySpeech, translate: proxyTranslate };
