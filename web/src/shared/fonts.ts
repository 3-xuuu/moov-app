import { Inter, Lexend } from 'next/font/google';

// Font của bộ Figma v3 cho trang công khai (V0-07/V0-08) và app học sinh (V1, V3): Lexend cho tiêu đề và nút, Inter cho
// chữ thường. Cả hai có bộ chữ tiếng Việt. Trang quản trị giữ Be Vietnam Pro (app/layout.tsx).
// Bản biến thiên (không khai `weight`): một file mỗi bộ chữ thay vì một file mỗi độ đậm. Trước đây 12 file font preload
// cùng lúc giành băng thông của ảnh hero và đẩy LCP trang chủ lên hơn 5 giây trên mạng chậm.
const lexend = Lexend({ subsets: ['vietnamese', 'latin'], variable: '--font-lexend', display: 'swap' });
const inter = Inter({ subsets: ['vietnamese', 'latin'], variable: '--font-inter', display: 'swap' });

/** Gắn lên phần tử gốc của khu dùng font này để có `font-display` và `font-body` (globals.css). */
export const BRAND_FONTS = `${lexend.variable} ${inter.variable}`;
