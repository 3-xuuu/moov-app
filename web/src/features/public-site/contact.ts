/**
 * Kênh liên hệ chính thức của Moov (chủ dự án cung cấp 13/11). Dùng ở chân trang, khối hỗ trợ của khu gia đình, lời mời
 * tư vấn của khu trung tâm và JSON-LD `Organization` (`sameAs`, `contactPoint`). Đổi kênh thì sửa ở đây.
 */
export const CONTACT = {
  email: 'contact@moovpark.com',
  /** Số điện thoại Moov Park trên brochure in (brochure/03_copy.md). */
  phone: '+84 915 014 120',
  phoneHref: 'tel:+84915014120',
  zalo: 'https://zalo.me/2379765010781665224',
  facebook: 'https://www.facebook.com/moovpark',
  instagram: 'https://www.instagram.com/future.education.group/',
  youtube: 'https://www.youtube.com/@moovpark',
} as const;

/** Trang mạng xã hội, theo thứ tự hiện ở chân trang; cũng là `sameAs` của JSON-LD. */
export const SOCIAL = [
  { key: 'zalo', href: CONTACT.zalo, label: 'Zalo' },
  { key: 'facebook', href: CONTACT.facebook, label: 'Facebook' },
  { key: 'instagram', href: CONTACT.instagram, label: 'Instagram' },
  { key: 'youtube', href: CONTACT.youtube, label: 'YouTube' },
] as const;
