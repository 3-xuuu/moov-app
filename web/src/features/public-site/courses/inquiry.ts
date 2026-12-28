/** Phần thuần của form tư vấn và kênh liên hệ ở trang khoá (B29 L6). Không import gì để `node --test` chạy được. */

/** Khách ở Việt Nam: nước là VN, hay chưa biết nước mà trang đang là tiếng Việt. Quyết định Zalo, số trong nước và việc hỏi tên của con. */
export const isInVietnam = (country: string, locale: string): boolean => country === 'VN' || (country === '' && locale === 'vi');

/**
 * Số điện thoại gửi api: E.164 (`+33612345678`), hay số di động Việt Nam viết trong nước khi khách ở Việt Nam. Khách nước khác phải có mã nước: số trong nước của họ
 * có thể trùng dạng số Việt Nam (di động Pháp 07...), api sẽ hiểu nhầm.
 *
 * @return số đã bỏ dấu cách, chấm, gạch, ngoặc; null nếu không đạt
 */
export function normalizePhone(raw: string, inVietnam: boolean): string | null {
  const digits = raw.trim().replace(/[\s.\-()]/g, '').replace(/^00/, '+');
  if (digits.startsWith('+')) return /^\+[1-9]\d{7,14}$/.test(digits) ? digits : null;
  return inVietnam && /^(0|84)[35789]\d{8}$/.test(digits) ? digits : null;
}

export type InquiryValues = { parentName: string; email: string; phone: string; childAge: string };
export type InquiryField = 'parentName' | 'email' | 'phone' | 'childName' | 'childAge';
export type InquiryProblem = 'name' | 'contact' | 'email' | 'phone' | 'age';

/** Lỗi theo từng ô, kiểm trước khi gửi (api kiểm lại). Cần ít nhất email hoặc số điện thoại: thiếu cả hai thì báo ở cả hai ô. */
export function inquiryProblems(values: InquiryValues, inVietnam: boolean): Partial<Record<InquiryField, InquiryProblem>> {
  const problems: Partial<Record<InquiryField, InquiryProblem>> = {};
  const email = values.email.trim();
  const phone = values.phone.trim();
  const age = Number(values.childAge);
  if (values.parentName.trim().length < 2) problems.parentName = 'name';
  if (!email && !phone) {
    problems.email = 'contact';
    problems.phone = 'contact';
  } else {
    if (email && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) problems.email = 'email';
    if (phone && !normalizePhone(phone, inVietnam)) problems.phone = 'phone';
  }
  if (!Number.isInteger(age) || age < 3 || age > 18) problems.childAge = 'age';
  return problems;
}
