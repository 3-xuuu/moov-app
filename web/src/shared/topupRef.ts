/**
 * Mã ngắn của một đơn nạp (8 ký tự đầu của id, chữ hoa), cùng một dạng ở màn Ví của trung tâm và màn Đơn nạp của Moov
 * admin: trung tâm đọc mã này khi báo Moov.
 */
export function topupRef(orderId: string | null | undefined): string {
  return (orderId ?? '').replaceAll('-', '').slice(0, 8).toUpperCase();
}
