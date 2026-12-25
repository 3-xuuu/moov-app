import type { CornerStyle, FontChoice, NodeShape } from './brand';

/** Phần thương hiệu mà một bộ giao diện sẵn điền vào form (chuỗi rỗng là mặc định của Moov). Tên app, logo, ảnh bìa, lời chào, linh vật là của riêng trung tâm nên bộ sẵn không đụng tới. */
export type BrandTheme = {
  primaryColor: string;
  accentColor: string;
  backgroundColor: string;
  cornerStyle: CornerStyle;
  font: FontChoice | '';
  mapNodeShape: NodeShape | '';
  mapNodeColor: string;
};

/**
 * Bộ giao diện sẵn (Nhóm 14, U5). Mọi bộ phải không có cảnh báo màu nào (`brandWarnings`, có e2e giữ): màu phụ đủ đậm trên nền, màu nút map không lẫn với cam (đang học) hay xám (khoá).
 * Tên ở i18n `centerAdmin.branding.presets.<id>`. Bộ sẵn chỉ là giá trị điền giúp, không lưu lại: đổi ở đây không đổi app của trung tâm đã chọn trước đó.
 */
export const BRAND_PRESETS = [
  { id: 'moov', theme: { primaryColor: '', accentColor: '', backgroundColor: '', cornerStyle: 'ROUNDED', font: '', mapNodeShape: '', mapNodeColor: '' } },
  { id: 'forest', theme: { primaryColor: '#1f7a4d', accentColor: '#b8690a', backgroundColor: '#f3faf2', cornerStyle: 'SOFT', font: 'Nunito', mapNodeShape: '', mapNodeColor: '#2a9d5c' } },
  { id: 'candy', theme: { primaryColor: '#b0317a', accentColor: '#d6336c', backgroundColor: '#fff5fa', cornerStyle: 'SOFT', font: 'Baloo 2', mapNodeShape: 'ROUND', mapNodeColor: '#d6438f' } },
  { id: 'ocean', theme: { primaryColor: '#0b6b8f', accentColor: '#0e8074', backgroundColor: '#effaf9', cornerStyle: 'ROUNDED', font: 'Quicksand', mapNodeShape: 'HEX', mapNodeColor: '#0f8a96' } },
  { id: 'sunset', theme: { primaryColor: '#8a3b12', accentColor: '#c94f0c', backgroundColor: '#fff7ee', cornerStyle: 'ROUNDED', font: 'Be Vietnam Pro', mapNodeShape: 'KEY', mapNodeColor: '#8a4fbf' } },
  { id: 'neat', theme: { primaryColor: '#24324a', accentColor: '#2f6f9f', backgroundColor: '#f4f6f9', cornerStyle: 'SQUARE', font: 'Lexend', mapNodeShape: 'KEY', mapNodeColor: '#2f62b0' } },
] as const satisfies readonly { id: string; theme: BrandTheme }[];

export type PresetId = (typeof BRAND_PRESETS)[number]['id'];

/** Bộ đang khớp đúng với form, null nếu trung tâm đã sửa tay. */
export function matchPreset(theme: BrandTheme): PresetId | null {
  const keys = Object.keys(theme) as (keyof BrandTheme)[];
  return BRAND_PRESETS.find((preset) => keys.every((key) => preset.theme[key].toLowerCase() === theme[key].toLowerCase()))?.id ?? null;
}
