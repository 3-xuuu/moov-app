/** Đồng hồ `phút:giây` trong hộp hỏi lại của phòng viết, cùng dạng với đồng hồ của phòng thi. */
export function clockText(seconds: number): string {
  return `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`;
}
