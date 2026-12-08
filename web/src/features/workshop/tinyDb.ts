/**
 * TinyDB của Xưởng App (Nhóm 10, A3): kho khoá-giá trị nhỏ nằm ở MÁY của em (`localStorage`), không gửi lên api và không vào dự án. Mỗi "ngăn" (`scope`) là một khoá `localStorage`:
 * `project:<học sinh>:<khoá>:<bài>` cho dự án đang làm (cùng `showcase:`, `free:` cho tác phẩm trưng bày và dự án tự do em chạy thử) (chạy thử trong app và trên máy thứ hai) và `app:<token>` cho app đã cài, nên app đã xuất bản không đọc hay ghi đè dữ liệu lúc em thử.
 * Chỉ lưu số, chữ, đúng/sai (không lưu danh sách) và có trần để dữ liệu của em không phình mãi trong máy. Hàm thuần theo `Backend` nên test không cần trình duyệt.
 */
export type Scalar = string | number | boolean;

/** Nơi giữ chuỗi JSON của một ngăn: `localStorage` thật, hay bộ nhớ khi chạy ở Studio hoặc khi trình duyệt cấm lưu. */
export type Backend = { read: () => string | null; write: (text: string) => void };

export const MAX_TAG = 50;
export const MAX_TEXT = 500;
export const MAX_ENTRIES = 100;
/** Cỡ chuỗi JSON của cả ngăn (ký tự). localStorage thường cho 5 MB mỗi nguồn, mà nhiều app và dự án dùng chung nguồn. */
export const MAX_BYTES = 40_000;

export function memoryBackend(): Backend {
  let text: string | null = null;
  return { read: () => text, write: (next) => void (text = next) };
}

/** Ngăn trong `localStorage`; trình duyệt cấm hay đầy thì đọc ra rỗng và ghi báo lỗi (người gọi hiện cho em). */
export function localBackend(scope: string): Backend {
  const key = `moov-app:tinydb:${scope}`;
  return {
    read: () => {
      try {
        return window.localStorage.getItem(key);
      } catch {
        return null;
      }
    },
    write: (text) => window.localStorage.setItem(key, text),
  };
}

/**
 * Đăng xuất: xoá dữ liệu TinyDB của MỌI ngăn trừ app đã cài (máy dùng chung: em sau không đọc được chữ của em trước). Gồm dự án em đang làm (`project:`), tác phẩm trưng bày em chạy thử (`showcase:`),
 * dự án tự do (`free:`) và xem trước của giáo viên (`showcase-admin:`): xoá theo danh sách "giữ lại" chứ không theo danh sách "xoá", nên ngăn mới thêm sau này cũng được xoá. Chỉ `app:` ở lại:
 * app đã cài chạy riêng, không cần đăng nhập.
 */
export function clearProjectData(): void {
  try {
    const root = 'moov-app:tinydb:';
    const keep = `${root}app:`;
    for (const key of Object.keys(window.localStorage).filter((name) => name.startsWith(root) && !name.startsWith(keep))) window.localStorage.removeItem(key);
  } catch {
    // Trình duyệt cấm localStorage thì cũng không có gì để xoá.
  }
}

type Entries = Record<string, Scalar>;

const entryKey = (db: string, tag: string) => `${db}/${tag}`;

export class TinyDb {
  constructor(private readonly backend: Backend) {}

  /** Giá trị đã lưu, hay `undefined` nếu chưa có (hoặc dữ liệu trong máy hỏng, coi như chưa có). */
  get(db: string, tag: string): Scalar | undefined {
    const entries = this.load();
    const key = entryKey(db, tag);
    return Object.hasOwn(entries, key) ? entries[key] : undefined;
  }

  /** Lưu một giá trị. Trả câu báo lỗi (tiếng Việt, cho em đọc) nếu không lưu được, `null` nếu xong. */
  set(db: string, tag: string, value: unknown): string | null {
    if (typeof value !== 'string' && typeof value !== 'number' && typeof value !== 'boolean') return 'TinyDB chỉ lưu được số, chữ hoặc đúng/sai (không lưu danh sách).';
    if (typeof value === 'number' && !Number.isFinite(value)) return 'TinyDB không lưu được số vô cực hay không phải số.';
    if (tag === '') return 'Tên khoá để lưu không được để trống.';
    if (tag.length > MAX_TAG) return `Tên khoá dài quá (tối đa ${MAX_TAG} ký tự).`;
    if (typeof value === 'string' && value.length > MAX_TEXT) return `Chữ lưu dài quá (tối đa ${MAX_TEXT} ký tự).`;
    const entries = this.load();
    const key = entryKey(db, tag);
    if (!Object.hasOwn(entries, key) && Object.keys(entries).length >= MAX_ENTRIES) return `TinyDB đầy (tối đa ${MAX_ENTRIES} mục). Xoá bớt bằng ClearTag hay ClearAll.`;
    return this.save({ ...entries, [key]: value });
  }

  remove(db: string, tag: string): string | null {
    const entries = this.load();
    const key = entryKey(db, tag);
    if (!Object.hasOwn(entries, key)) return null;
    return this.save(Object.fromEntries(Object.entries(entries).filter(([name]) => name !== key)));
  }

  /** Xoá mọi mục của MỘT thành phần TinyDB (các TinyDB khác trong cùng dự án giữ nguyên). */
  clear(db: string): string | null {
    const prefix = `${db}/`;
    const rest = Object.fromEntries(Object.entries(this.load()).filter(([key]) => !key.startsWith(prefix)));
    return this.save(rest);
  }

  /** Bản đã phân tích của chữ đọc lần trước: vòng lặp gọi `db_get` hàng nghìn lần không phân tích lại cả ngăn (tới 40.000 ký tự) mỗi lần. Chữ đổi (kể cả do tab khác ghi) thì phân tích lại. */
  private cache: { raw: string; entries: Entries } | null = null;

  private load(): Entries {
    const raw = this.backend.read();
    if (!raw) return {};
    if (this.cache?.raw === raw) return this.cache.entries;
    const entries = this.parse(raw);
    this.cache = { raw, entries };
    return entries;
  }

  private parse(raw: string): Entries {
    try {
      const parsed: unknown = JSON.parse(raw);
      if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return {};
      // Chỉ giữ mục đúng kiểu: dữ liệu bị sửa tay trong máy không làm hỏng app.
      return Object.fromEntries(Object.entries(parsed).filter((entry): entry is [string, Scalar] => ['string', 'number', 'boolean'].includes(typeof entry[1])));
    } catch {
      return {};
    }
  }

  private save(entries: Entries): string | null {
    const text = JSON.stringify(entries);
    if (text.length > MAX_BYTES) return 'TinyDB đầy (dữ liệu đã lưu quá lớn). Xoá bớt bằng ClearTag hay ClearAll.';
    try {
      this.backend.write(text);
      return null;
    } catch {
      return 'Không lưu được dữ liệu trên máy này (trình duyệt đang chặn lưu hoặc đã đầy).';
    }
  }
}
