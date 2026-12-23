/** Bỏ dấu, chữ thường, để tìm không cần gõ dấu: "nhat" khớp "Nhật Bản", "dai han" khớp "Đại Hàn". */
export function fold(text: string): string {
  return text
    .normalize('NFD')
    .replace(/\p{M}/gu, '')
    .replace(/[đĐ]/g, 'd')
    .toLowerCase()
    .trim();
}
