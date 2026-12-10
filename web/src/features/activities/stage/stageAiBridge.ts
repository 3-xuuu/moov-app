/**
 * Phía cửa sổ cha của cầu nối AI cho bộ chạy Sân khấu Khối (K9): extension `text2speech` và `translate` của Scratch gọi máy chủ của Scratch, mà iframe sandbox (origin mờ, CSP
 * `default-src 'none'`) không ra được mạng. Thiết kế: bộ chạy gửi `postMessage` lên cửa sổ cha, cửa sổ cha hỏi api của Moov (`/api/student/stage/speech|translate`, có cookie của em, hạn mức,
 * lọc chữ, công tắc phụ huynh ở api) rồi trả kết quả. Bộ chạy KHÔNG BAO GIỜ có cookie, URL api hay đường ra mạng.
 *
 * Giao thức (khung -> cha, kiểm `event.source` ở `stageHost`):  {type: 'moov:ai', id, kind: 'speech'|'translate', text, language}
 * Cha -> khung: {type: 'moov:ai-result', id, ok: true, kind: 'translate', text} | {type: 'moov:ai-result', id, ok: true, kind: 'speech', buffer: ArrayBuffer, contentType}
 *               | {type: 'moov:ai-result', id, ok: false, code}  (`code` là mã lỗi của api, hay `STAGE_AI_BUSY`, `STAGE_AI_UNAVAILABLE`, `NETWORK`, `UNKNOWN`)
 *
 * Tình trạng: phía cha đã sẵn sàng, nhưng bản build TurboWarp đang ghim (`web/stage.lock.json`) CHƯA gửi `moov:ai` (xem plan Nhóm 11, mục K9): cho tới khi dựng lại bản build với cầu nối
 * phía khung, đây là mã chờ. Hàm thuần (không DOM) để test không cần trình duyệt.
 */

export type AiKind = 'speech' | 'translate';
export type AiRequest = { id: string; kind: AiKind; text: string; language: string };

export type AiReply =
  | { type: 'moov:ai-result'; id: string; ok: true; kind: 'translate'; text: string }
  | { type: 'moov:ai-result'; id: string; ok: true; kind: 'speech'; buffer: ArrayBuffer; contentType: string }
  | { type: 'moov:ai-result'; id: string; ok: false; code: string };

/** Hai lời gọi api (`features/workshop/aiProxy.ts`); lỗi ném ra được đổi thành mã bằng `errorCode`. */
export type AiCalls = {
  speech: (text: string, language: string) => Promise<{ data: ArrayBuffer; contentType: string }>;
  translate: (text: string, language: string) => Promise<string>;
};

/** Trần cứng phía cha (trần thật, theo setting, nằm ở api): chữ lớn hơn không đáng một lượt gọi. */
export const MAX_REQUEST_CHARS = 1_000;
/** Số lượt đang chờ api cùng lúc cho MỘT khung: hoạt hình đọc từng câu, không cần song song; vượt thì báo bận, không xếp hàng. */
export const MAX_IN_FLIGHT = 2;
const LANGUAGE = /^[A-Za-z]{2,3}(-[A-Za-z0-9]{2,8})?$/;
const ID = /^[A-Za-z0-9_:.-]{1,40}$/;

/** @returns null nếu không phải một yêu cầu AI đúng hình dạng (khung bị lỗi hay có ý xấu: không trả lời, khỏi lộ gì). */
export function parseAiRequest(data: unknown): AiRequest | null {
  if (typeof data !== 'object' || data === null) return null;
  const message = data as Record<string, unknown>;
  if (message.type !== 'moov:ai') return null;
  const { id, kind, text, language } = message;
  if (typeof id !== 'string' || !ID.test(id)) return null;
  if (kind !== 'speech' && kind !== 'translate') return null;
  if (typeof text !== 'string' || typeof language !== 'string') return null;
  return { id, kind, text, language };
}

export type AiBridge = {
  /** @returns true nếu tin này là tin `moov:ai` (đã xử lý, kể cả khi bị từ chối), để nơi gọi bỏ qua nó. */
  handle: (data: unknown) => boolean;
  destroy: () => void;
};

export function createAiBridge(options: {
  /** Không có = nơi này không có phiên của em (trưng bày, link chạy thử): mọi yêu cầu bị trả `STAGE_AI_UNAVAILABLE`. */
  calls?: AiCalls;
  reply: (message: AiReply, transfer: Transferable[]) => void;
  errorCode: (error: unknown) => string;
}): AiBridge {
  let inFlight = 0;
  let destroyed = false;

  const fail = (id: string, code: string) => options.reply({ type: 'moov:ai-result', id, ok: false, code }, []);

  return {
    handle: (data) => {
      const request = parseAiRequest(data);
      if (!request) {
        // Tin `moov:ai` hỏng: vẫn là của cầu nối, không để nơi khác hiểu nhầm.
        return typeof data === 'object' && data !== null && (data as Record<string, unknown>).type === 'moov:ai';
      }
      if (destroyed) return true;
      const { calls } = options;
      if (!calls) {
        fail(request.id, 'STAGE_AI_UNAVAILABLE');
        return true;
      }
      if (request.text.length > MAX_REQUEST_CHARS) {
        fail(request.id, 'STAGE_TEXT_TOO_LONG');
        return true;
      }
      if (!LANGUAGE.test(request.language)) {
        fail(request.id, 'STAGE_LANGUAGE_INVALID');
        return true;
      }
      if (inFlight >= MAX_IN_FLIGHT) {
        fail(request.id, 'STAGE_AI_BUSY');
        return true;
      }
      inFlight += 1;
      const done = request.kind === 'translate'
        ? calls.translate(request.text, request.language).then((text): [AiReply, Transferable[]] => [{ type: 'moov:ai-result', id: request.id, ok: true, kind: 'translate', text }, []])
        : calls.speech(request.text, request.language).then((audio): [AiReply, Transferable[]] => [
            { type: 'moov:ai-result', id: request.id, ok: true, kind: 'speech', buffer: audio.data, contentType: audio.contentType },
            [audio.data],
          ]);
      done.then(
        ([message, transfer]) => {
          if (!destroyed) options.reply(message, transfer);
        },
        (error: unknown) => {
          if (!destroyed) fail(request.id, options.errorCode(error));
        },
      ).finally(() => {
        inFlight -= 1;
      });
      return true;
    },
    destroy: () => {
      destroyed = true;
    },
  };
}
