/**
 * Dự án Sân khấu Bé ở hai dạng (Nhóm 10, J2):
 *  - `JrState`: kho dữ liệu của trình soạn (`tools/jr-build`, `moov-jr-shim.js`): các bảng `projects`, `usershapes`, `userbkgs`, bộ đếm và `files` (base64). Trang này giữ nó và nói với iframe qua `jr-init` / `jr-save`.
 *  - "moov-jr v1": file gửi lên máy chủ (`JrInspector` ở api): `{"v":1,"project":{...},"files":{"<md5>.<đuôi>":"<base64>"}}`.
 * `exportProject` chỉ giữ tệp mà dự án THAM CHIẾU bằng tên 32 chữ số hex (hình, âm thanh em tự vẽ hay thu); hình thu nhỏ `<id>_<md5>.png` của danh sách dự án
 * và mọi tệp lạ bị bỏ (api từ chối tên đó). Hình thư viện của trình soạn chỉ được nhắc bằng tên (`moov-cat.svg`), không nằm trong `files`.
 * Mọi hàm ở đây thuần (không DOM), nên test được không cần trình duyệt (e2e/jr-project.spec.ts).
 */

export type JrRow = {
  id: number;
  ctime?: string | null;
  mtime?: string | null;
  name?: string | null;
  json?: string | null;
  thumbnail?: string | null;
  deleted?: string | null;
  version?: string | null;
  gallery?: string | null;
  isgift?: string | null;
};

export type JrState = {
  tables: { projects: JrRow[]; usershapes: unknown[]; userbkgs: unknown[] };
  seq: { projects: number; usershapes: number; userbkgs: number };
  files: Record<string, string>;
  cookies?: unknown;
};

/** Cùng mẫu với `JrInspector` (api): tên tệp do em tạo là md5 (32 chữ số hex) cộng đuôi. Chặn ký tự đứng trước để không bắt nhầm phần md5 trong `<id>_<md5>.png`. */
const FILE_REF = /(?<![0-9A-Za-z_])[0-9a-f]{32}\.(?:png|svg|jpg|wav|mp3|m4a|webm)/g;

export type JrExport = { v: 1; project: unknown; files: Record<string, string> };

const isRecord = (value: unknown): value is Record<string, unknown> => typeof value === 'object' && value !== null && !Array.isArray(value);

/** Dự án đang mở của trình soạn: dòng chưa xoá có `mtime` mới nhất (cùng luật với `MoovJr.ensureProject`). */
export function currentRow(state: JrState): JrRow | null {
  const live = (state.tables?.projects ?? []).filter((row) => row && row.deleted !== 'YES');
  if (live.length === 0) return null;
  live.sort((a, b) => (Number(b.mtime) || 0) - (Number(a.mtime) || 0) || Number(b.id) - Number(a.id));
  return live[0];
}

/** Tên các tệp em tạo mà `json` của dự án nhắc tới, đã sắp xếp (kết quả ổn định). */
export function referencedFiles(json: string): string[] {
  return Array.from(new Set(json.match(FILE_REF) ?? [])).sort();
}

/** `null` khi chưa có dự án nào hay dự án chưa có JSON hợp lệ (trình soạn chưa kịp ghi). */
export function exportProject(state: JrState): JrExport | null {
  const row = currentRow(state);
  if (!row || typeof row.json !== 'string' || row.json === '') return null;
  let project: unknown;
  try {
    project = JSON.parse(row.json);
  } catch {
    return null;
  }
  if (!isRecord(project)) return null;
  const files: Record<string, string> = {};
  for (const name of referencedFiles(row.json)) {
    const data = state.files?.[name];
    if (typeof data === 'string' && data !== '') files[name] = data;
  }
  return { v: 1, project, files };
}

/** Byte của file "moov-jr v1" để PUT lên api; `null` khi chưa có dự án. */
export function exportBytes(state: JrState): ArrayBuffer | null {
  const exported = exportProject(state);
  if (!exported) return null;
  const bytes = new TextEncoder().encode(JSON.stringify(exported));
  return bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength) as ArrayBuffer;
}

/** Chữ ký của dự án đang mở (JSON dự án cộng tên tệp nó dùng): so hai trạng thái xem em có sửa gì không mà không phải đóng gói file. */
export function projectSignature(state: JrState | null): string | null {
  if (!state) return null;
  const row = currentRow(state);
  if (!row || typeof row.json !== 'string' || row.json === '') return null;
  return row.json;
}

/** Đọc file "moov-jr v1" (từ api) thành kho dữ liệu cho `jr-init`; `null` khi không đọc được. Mặc định một dự án duy nhất tên "Dự án 1". */
export function importProject(bytes: ArrayBuffer): JrState | null {
  let parsed: unknown;
  try {
    parsed = JSON.parse(new TextDecoder().decode(bytes));
  } catch {
    return null;
  }
  if (!isRecord(parsed) || parsed.v !== 1 || !isRecord(parsed.project)) return null;
  const files: Record<string, string> = {};
  if (isRecord(parsed.files)) {
    for (const [name, data] of Object.entries(parsed.files)) if (typeof data === 'string') files[name] = data;
  }
  const now = new Date();
  return {
    tables: {
      projects: [
        {
          id: 1,
          ctime: now.toISOString().slice(0, 19).replace('T', ' '),
          mtime: String(now.getTime()),
          name: 'Dự án 1',
          json: JSON.stringify(parsed.project),
          thumbnail: null,
          deleted: 'NO',
          version: 'iOSv01',
          gallery: null,
          isgift: '0',
        },
      ],
      usershapes: [],
      userbkgs: [],
    },
    seq: { projects: 1, usershapes: 0, userbkgs: 0 },
    files,
  };
}
