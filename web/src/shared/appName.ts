/** Số ký tự đầu của tên app hiện dưới icon ở màn hình chính (`short_name` của manifest cũng cắt ở đây). */
export const APP_LABEL_MAX = 12;

/** Tên ngắn dưới icon. Đếm theo code point (`Array.from`): emoji ở chỗ cắt không bị chẻ đôi. */
export function shortAppName(name: string): string {
  return Array.from(name.trim()).slice(0, APP_LABEL_MAX).join('');
}

/** Chữ cái đầu của tên để làm avatar. Cũng theo code point; tên rỗng trả chuỗi rỗng. */
export function appInitial(name: string): string {
  return (Array.from(name.trim())[0] ?? '').toUpperCase();
}
