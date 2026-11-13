/** Pass Code in trên thẻ: 16 ký tự chữ hoa và số, hiện thành 4 nhóm XXXX-XXXX-XXXX-XXXX. Hàm thuần, dùng được ở cả server và client. */
export const CODE_LENGTH = 16;

/** Chữ hoa, bỏ gạch, khoảng trắng và mọi ký tự khác, tối đa 16 ký tự. */
export function cleanCode(raw: string): string {
  return raw.toUpperCase().replace(/[^A-Z0-9]/g, '').slice(0, CODE_LENGTH);
}

/** Chèn gạch giữa các nhóm 4 (không có gạch thừa ở cuối). Nhận mã đã qua `cleanCode`. */
export function groupCode(code: string): string {
  return code.replace(/(.{4})(?=.)/g, '$1-');
}
