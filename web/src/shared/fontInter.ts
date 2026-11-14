import { Inter } from 'next/font/google';

// Inter của bộ Figma v3, tách riêng khỏi `fonts.ts` để khu quản trị (chỉ dùng Inter) không kéo theo Lexend: next/font
// preload mọi font gọi trong module mà route import. Bản biến thiên: một file cho mọi độ đậm.
const inter = Inter({ subsets: ['vietnamese', 'latin'], variable: '--font-inter', display: 'swap' });

/** Biến `--font-inter`. */
export const INTER_VARIABLE = inter.variable;

/** Gắn lên phần tử gốc của khu quản trị (trung tâm, Moov admin) cùng `admin-scope font-body`. */
export const ADMIN_FONTS = inter.variable;
