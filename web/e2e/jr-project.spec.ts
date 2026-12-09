import { expect, test } from '@playwright/test';
import { currentRow, exportProject, importProject, projectSignature, referencedFiles, type JrState } from '../src/features/activities/jr/jrProject';
import { jrProject } from './jr';

// Hàm thuần của Sân khấu Bé (J2): đổi giữa kho dữ liệu của trình soạn và file "moov-jr v1". Không cần trình duyệt.

const HEX = '0123456789abcdef0123456789abcdef';

function state(rows: JrState['tables']['projects'], files: Record<string, string> = {}): JrState {
  return { tables: { projects: rows, usershapes: [], userbkgs: [] }, seq: { projects: rows.length, usershapes: 0, userbkgs: 0 }, files };
}

test('currentRow lấy dự án chưa xoá có mtime mới nhất, bằng nhau thì id lớn hơn', () => {
  const rows = [
    { id: 1, mtime: '200', json: '{}', deleted: 'NO' },
    { id: 2, mtime: '300', json: '{}', deleted: 'YES' },
    { id: 3, mtime: '200', json: '{}', deleted: 'NO' },
  ];
  expect(currentRow(state(rows))?.id).toBe(3);
  expect(currentRow(state([{ id: 1, deleted: 'YES' }]))).toBeNull();
});

test('referencedFiles chỉ bắt tên 32 chữ số hex cộng đuôi, không bắt phần md5 trong tên hình thu nhỏ', () => {
  const json = JSON.stringify({ a: `${HEX}.svg`, b: `${HEX}.svg`, thumb: `7_${HEX}.png`, lib: 'moov-cat.svg', snd: `${HEX.replace('0', 'f')}.wav` });
  expect(referencedFiles(json)).toEqual([`${HEX}.svg`, `${HEX.replace('0', 'f')}.wav`].sort());
});

test('exportProject chỉ giữ tệp dự án tham chiếu (bỏ hình thu nhỏ và tệp lạ), hình thư viện không vào files', () => {
  const project = { pages: ['page 1'], currentPage: 'page 1', 'page 1': { sprites: ['A'], A: { md5: `${HEX}.svg`, name: 'A' }, md5: 'moov-farm.svg' } };
  const exported = exportProject(
    state([{ id: 1, mtime: '1', json: JSON.stringify(project), deleted: 'NO' }], { [`${HEX}.svg`]: 'PHN2Zy8+', [`1_${HEX}.png`]: 'iVBO', 'other.txt': 'eA==' }),
  );
  expect(exported).toEqual({ v: 1, project, files: { [`${HEX}.svg`]: 'PHN2Zy8+' } });
  // Chưa có dự án hay JSON hỏng: không có gì để lưu.
  expect(exportProject(state([]))).toBeNull();
  expect(exportProject(state([{ id: 1, mtime: '1', json: '{oops', deleted: 'NO' }]))).toBeNull();
  expect(exportProject(state([{ id: 1, mtime: '1', json: '[1]', deleted: 'NO' }]))).toBeNull();
});

test('importProject rồi exportProject trả lại đúng file; chữ ký đổi khi dự án đổi', () => {
  const bytes = jrProject();
  const buffer = bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength) as ArrayBuffer;
  const imported = importProject(buffer);
  expect(imported).not.toBeNull();
  expect(imported!.tables.projects).toHaveLength(1);
  expect(exportProject(imported!)).toEqual(JSON.parse(bytes.toString('utf8')));
  const before = projectSignature(imported);
  imported!.tables.projects[0].json = imported!.tables.projects[0].json!.replace('"xcoor":240', '"xcoor":288');
  expect(projectSignature(imported)).not.toBe(before);
  expect(projectSignature(null)).toBeNull();
  // File không phải "moov-jr v1": không đọc.
  const bad = (text: string) => importProject(new TextEncoder().encode(text).buffer as ArrayBuffer);
  expect(bad('not json')).toBeNull();
  expect(bad('{"v":2,"project":{}}')).toBeNull();
  expect(bad('{"v":1,"project":[]}')).toBeNull();
});
