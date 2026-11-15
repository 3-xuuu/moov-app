/**
 * Danh sách phụ huynh dán vào màn gửi mã (A3, Figma V5-08). Giáo viên dán một cột Excel (mỗi ô một dòng), hay một dòng cách nhau
 * bằng dấu phẩy, chấm phẩy, tab; dạng "Tên <email>" lấy phần trong ngoặc nhọn. Mỗi dòng nhận MỘT mã: nhà có hai bé thì ghi địa chỉ
 * hai lần.
 *
 * Kiểm tra cùng luật với api (`CodeDeliveryService.normalize`: chữ thường, ASCII đơn giản, không khoảng trắng, tối đa 254 ký tự) để
 * báo sai ngay trên màn hình; api vẫn kiểm tra lại và trả `INVALID_EMAIL` cho từng dòng.
 */
const EMAIL = /^[a-z0-9._%+'-]{1,64}@[a-z0-9-]+(\.[a-z0-9-]+)+$/;
const EMAIL_MAX = 254;

export type Recipient = {
  /**
   * Khoá React: chữ đã gõ kèm lần xuất hiện thứ mấy của nó (cùng địa chỉ có thể có nhiều dòng). Không dùng vị trí: thêm hay xoá
   * một dòng phía trên sẽ đổi khoá của mọi dòng sau.
   */
  key: string;
  /** Chữ đã gõ, để hiện lại dòng sai. */
  raw: string;
  /** Địa chỉ đã chuẩn hoá; `null` là sai định dạng (không gửi). */
  email: string | null;
};

export function normalizeEmail(raw: string): string | null {
  const email = raw.trim().toLowerCase();
  return email.length <= EMAIL_MAX && EMAIL.test(email) ? email : null;
}

export function parseRecipients(text: string): Recipient[] {
  const seen = new Map<string, number>();
  return text
    .split(/[\n\r,;\t]+/)
    .map((part) => part.trim())
    .filter((part) => part !== '')
    .map((raw) => {
      const nth = (seen.get(raw) ?? 0) + 1;
      seen.set(raw, nth);
      const bracketed = /<([^<>]+)>/.exec(raw);
      return { key: `${raw}#${nth}`, raw, email: normalizeEmail(bracketed?.[1] ?? raw) };
    });
}
