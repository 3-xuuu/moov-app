import { Baloo_2, Be_Vietnam_Pro, Lexend, Nunito, Quicksand } from 'next/font/google';
import type { FontChoice } from './brand';

// `next/font` đọc tham số ngay lúc build nên phải là giá trị literal (không spread, không biến). Font app học sinh trung tâm chọn được (C4, api `BrandingService.FONTS`). Cả năm đều có bộ chữ tiếng Việt. `preload: false`: không có thẻ preload ở trang nào, nên app của
// trung tâm không chọn font nào thì không tải font nào thêm; CSS @font-face khai báo sẵn nhưng trình duyệt chỉ tải file font khi có chữ dùng đến nó. Chỉ font ĐANG DÙNG được gắn
// class biến (`tenantFont`), nên mỗi app chỉ tải đúng một font. Lexend của Moov là font mặc định đã preload ở `BRAND_FONTS`: chọn Lexend thì dùng lại luôn.
const lexend = Lexend({ subsets: ['vietnamese', 'latin'], variable: '--font-tenant-lexend', display: 'swap', preload: false });
const beVietnam = Be_Vietnam_Pro({ subsets: ['vietnamese', 'latin'], weight: ['400', '500', '600', '700'], variable: '--font-tenant-be-vietnam', display: 'swap', preload: false });
const nunito = Nunito({ subsets: ['vietnamese', 'latin'], variable: '--font-tenant-nunito', display: 'swap', preload: false });
const quicksand = Quicksand({ subsets: ['vietnamese', 'latin'], variable: '--font-tenant-quicksand', display: 'swap', preload: false });
const baloo = Baloo_2({ subsets: ['vietnamese', 'latin'], variable: '--font-tenant-baloo', display: 'swap', preload: false });

const FONTS: Record<FontChoice, { variable: string; cssVar: string }> = {
  Lexend: { variable: lexend.variable, cssVar: '--font-tenant-lexend' },
  'Be Vietnam Pro': { variable: beVietnam.variable, cssVar: '--font-tenant-be-vietnam' },
  Nunito: { variable: nunito.variable, cssVar: '--font-tenant-nunito' },
  Quicksand: { variable: quicksand.variable, cssVar: '--font-tenant-quicksand' },
  'Baloo 2': { variable: baloo.variable, cssVar: '--font-tenant-baloo' },
};

/** Class biến của font trung tâm chọn (rỗng nếu không chọn hay giá trị lạ) và biến CSS để `--font-tenant` trỏ vào. */
export function tenantFont(font: string | null | undefined): { className: string; cssVar: string } | null {
  const entry = font && Object.hasOwn(FONTS, font) ? FONTS[font as FontChoice] : undefined;
  return entry ? { className: entry.variable, cssVar: entry.cssVar } : null;
}
