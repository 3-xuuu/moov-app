/** `digest` của lỗi "api không trả lời" (đang khởi động lại, deploy). Next giữ nguyên `digest` tự đặt khi đưa lỗi của Server Component xuống trình duyệt, còn message thì bị che ở bản production. */
export const API_UNAVAILABLE = 'API_UNAVAILABLE';

function unavailable(url: string, cause: unknown): Error {
  return Object.assign(new Error(`${new URL(url).pathname}: api chưa trả lời`, { cause }), { digest: API_UNAVAILABLE });
}

/** `fetch` tới api từ server của web. Không nối được, quá giờ hay 502, 503, 504 thì ném lỗi có `digest` riêng, để màn lỗi nói "đang cập nhật" thay vì "đang gặp lỗi" (`failureKind`). */
export async function apiFetch(url: string, init: RequestInit): Promise<Response> {
  let res: Response;
  try {
    res = await fetch(url, init);
  } catch (error) {
    throw unavailable(url, error);
  }
  if ([502, 503, 504].includes(res.status)) throw unavailable(url, res.status);
  return res;
}
