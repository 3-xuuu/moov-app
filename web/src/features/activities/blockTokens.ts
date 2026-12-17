/**
 * Mã tên khối trong chữ của bài (khoá nhiều ngôn ngữ): `{{block:motion_glidesecstoxy}}` hiện đúng tên khối ở ngôn ngữ của người học, lấy từ danh mục `student.learn.stage.opcode`,
 * nên bản dịch AI không đoán sai tên khối và mọi ngôn ngữ mới chỉ cần thêm danh mục, không viết lại bài. Opcode lạ (chưa có trong danh mục) hiện nguyên mã.
 * KHÔNG dùng trong bài điền chỗ trống: chữ của nó có ô `{{1}}` riêng.
 */
export const BLOCK_TOKEN = /\{\{block:([a-z]+_[A-Za-z0-9_]{1,60})\}\}/g;

/** Thay mã bằng tên khối trong dấu nháy ngược (Markdown hiện thành chữ mã, cùng kiểu mọi tên khối trong bài). */
export function resolveBlockTokens(text: string, labelOf: (opcode: string) => string | null): string {
  return text.replace(BLOCK_TOKEN, (_match, opcode: string) => `\`${(labelOf(opcode) ?? opcode).replaceAll('`', "'")}\``);
}
