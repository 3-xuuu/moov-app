/**
 * Thương hiệu của trung tâm ở app học sinh (C4): màu chính, màu phụ, màu nền, kiểu bo góc. Hàm thuần (không DOM, không React) để layout server, màn Thương hiệu (khung xem
 * trước) và e2e dùng chung đúng một cách tính.
 *
 * Màu trung tâm chọn đi vào CSS variable `--tenant-*` ở phần tử gốc của app học sinh; token của `.kid-scope` (`globals.css`) đọc chúng và lấy màu Moov khi thiếu. Chữ trên nút
 * chính tự chọn trắng hay navy theo độ tương phản; thang màu phụ (nhạt, vạch, chữ) tính từ màu phụ sao cho chữ trên nền nhạt vẫn đọc được.
 */

export const CORNER_STYLES = ['ROUNDED', 'SOFT', 'SQUARE'] as const;
export type CornerStyle = (typeof CORNER_STYLES)[number];

/** Năm font có tiếng Việt (api `BrandingService.FONTS`, CHECK `ck_centers_font`). Không chọn thì Lexend + Inter của Moov. */
export const FONT_CHOICES = ['Lexend', 'Be Vietnam Pro', 'Nunito', 'Quicksand', 'Baloo 2'] as const;
export type FontChoice = (typeof FONT_CHOICES)[number];

/** Màu chữ ngoài nút chính khi nền sáng, trùng `--site-ink` (thân chữ của app học sinh). */
export const INK = '#0b2551';
/** Navy đậm của nút chính khi chữ phải tối (trùng `--site-night`). */
export const NIGHT = '#0b1f44';
export const WHITE = '#ffffff';
/** Nền mặc định của app học sinh (`--site-paper`). */
export const DEFAULT_BACKGROUND = '#f2f6fb';

/** Bán kính góc theo kiểu: [thẻ, ô điều khiển] tính bằng px. ROUNDED là mặc định của app học sinh (không đặt biến). */
/** Hệ số nhân của mọi bo góc trong app học sinh theo kiểu bo góc (ROUNDED là mặc định, 1). */
export const CORNER_SCALES: Record<CornerStyle, number> = { ROUNDED: 1, SOFT: 1.5, SQUARE: 0.2 };
export const CORNER_RADII: Record<CornerStyle, [number, number]> = { ROUNDED: [16, 14], SOFT: [26, 22], SQUARE: [6, 4] };

const HEX = /^#[0-9a-fA-F]{6}$/;

export function isHex(value: string | null | undefined): value is string {
  return typeof value === 'string' && HEX.test(value);
}

export function parseHex(hex: string): [number, number, number] | null {
  if (!isHex(hex)) return null;
  return [parseInt(hex.slice(1, 3), 16), parseInt(hex.slice(3, 5), 16), parseInt(hex.slice(5, 7), 16)];
}

function toHex(rgb: [number, number, number]): string {
  return `#${rgb.map((c) => Math.round(Math.max(0, Math.min(255, c))).toString(16).padStart(2, '0')).join('')}`;
}

/** Độ sáng tương đối theo WCAG 2.x (0 đen, 1 trắng). */
export function luminance(hex: string): number {
  const rgb = parseHex(hex) ?? [0, 0, 0];
  const [r, g, b] = rgb.map((channel) => {
    const c = channel / 255;
    return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

/** Tỉ lệ tương phản WCAG giữa hai màu (từ 1 tới 21). */
export function contrast(a: string, b: string): number {
  const la = luminance(a);
  const lb = luminance(b);
  return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
}

/** Trộn `weight` phần màu `other` vào `hex` (0 là giữ nguyên, 1 là hoàn toàn `other`). */
export function mix(hex: string, other: string, weight: number): string {
  const a = parseHex(hex);
  const b = parseHex(other);
  if (!a || !b) return hex;
  return toHex([a[0] + (b[0] - a[0]) * weight, a[1] + (b[1] - a[1]) * weight, a[2] + (b[2] - a[2]) * weight]);
}

/** Màu chữ đặt trên nền `background`: trắng hay navy đậm, chọn cái tương phản hơn. */
export function onColor(background: string): string {
  return contrast(background, WHITE) >= contrast(background, NIGHT) ? WHITE : NIGHT;
}

/** Ngưỡng chữ thường (WCAG AA). */
export const AA = 4.5;
/** Ngưỡng chữ lớn và thành phần giao diện (WCAG AA). */
export const AA_LARGE = 3;

/** Thang màu phụ tính từ một màu: nền nhạt, vạch, và chữ đủ đậm để đọc được trên nền nhạt. */
export function accentLadder(accent: string): { accent: string; soft: string; track: string; ink: string } {
  const soft = mix(accent, WHITE, 0.9);
  const track = mix(accent, WHITE, 0.78);
  // Chữ màu phụ nằm trên nền nhạt: đậm dần (trộn đen) tới khi đạt AA; màu phụ vốn đã đậm thì ít phải trộn.
  let ink = accent;
  for (let weight = 0; weight <= 0.9 && contrast(ink, soft) < AA; weight += 0.05) {
    ink = mix(accent, '#000000', weight);
  }
  return { accent, soft, track, ink };
}

/** Hình nút bài trên bản đồ (api `BrandingService.MAP_NODE_SHAPES`, CHECK `ck_centers_map_node_shape`). Không chọn thì nút là nhân vật của từng thế giới. */
export const NODE_SHAPES = ['ROUND', 'HEX', 'KEY'] as const;
export type NodeShape = (typeof NODE_SHAPES)[number];

export function parseNodeShape(value: string | null | undefined): NodeShape | null {
  return NODE_SHAPES.find((shape) => shape === value) ?? null;
}

/** Màu một nút bản đồ: mặt [sáng, đậm], viền, nét quanh số, bảng tên [trên, dưới]. */
export type NodeTone = { face: [string, string]; edge: string; ink: string; plate: [string, string] };

/** Trộn đen dần tới khi chữ trắng trên màu đạt AA. */
function underWhite(color: string): string {
  let out = color;
  for (let weight = 0.05; weight <= 0.95 && contrast(out, WHITE) < AA; weight += 0.05) out = mix(color, '#000000', weight);
  return out;
}

/** Màu nút "đã xong" (đậm) và "chưa học" (sáng hơn) từ MỘT màu trung tâm chọn. Số và tên bài luôn là chữ trắng: viền và bảng tên tự đậm tới khi đọc được, màu nhạt cỡ nào cũng vậy. */
export function nodeTones(color: string): { done: NodeTone; open: NodeTone } {
  const plate = underWhite(color);
  const deep = mix(plate, '#000000', 0.35);
  const mid = mix(plate, '#000000', 0.15);
  return {
    done: { face: [mix(color, WHITE, 0.35), color], edge: deep, ink: deep, plate: [plate, mix(plate, '#000000', 0.22)] },
    open: { face: [mix(color, WHITE, 0.6), mix(color, WHITE, 0.22)], edge: mid, ink: mid, plate: [plate, mid] },
  };
}

/** Màu nút dễ lẫn với hai trạng thái có màu cố định: cam (đang học) và xám (khoá). */
export function nodeColorClash(color: string): boolean {
  const rgb = parseHex(color);
  if (!rgb) return false;
  const max = Math.max(...rgb);
  const min = Math.min(...rgb);
  const spread = max - min;
  // Xám của bài khoá là xám ngả xanh (độ bão hoà tới 0,31), nên ngưỡng phải cao hơn xám thuần.
  if (max === 0 || spread / max < 0.35) return true;
  if (max !== rgb[0]) return false;
  const hue = (60 * (rgb[1] - rgb[2])) / spread;
  return hue >= 10 && hue <= 45 && spread / max > 0.45;
}

export type BrandInput = {
  primaryColor?: string | null;
  accentColor?: string | null;
  backgroundColor?: string | null;
  cornerStyle?: string | null;
  mapNodeColor?: string | null;
};

/**
 * Nền tuỳ chọn chỉ dùng được khi chữ app (INK) vẫn đọc được trên nó (AA): nền tối làm chữ biến mất, nên bị bỏ (app dùng nền Moov) thay vì hiện app không đọc được. Màn Thương hiệu báo
 * trước khi lưu; đây là lớp chặn cuối cho dữ liệu đã lưu.
 */
export function usableBackground(background: string | null | undefined): string | undefined {
  return isHex(background) && contrast(INK, background) >= AA ? background.toLowerCase() : undefined;
}

/** CSS variable `--tenant-*` cho phần tử gốc của app học sinh; chỉ có biến nào trung tâm đã đặt (còn lại là màu Moov, xem `.kid-scope` ở globals.css). */
export function brandVars(brand: BrandInput): Record<string, string> {
  const vars: Record<string, string> = {};
  if (isHex(brand.primaryColor)) {
    const primary = brand.primaryColor.toLowerCase();
    vars['--tenant-primary'] = primary;
    vars['--tenant-on-primary'] = onColor(primary);
    // Các bậc phụ của màu chính (nền đậm của thẻ hồ sơ, gờ dưới nút, chữ nhạt trên nền màu chính): `.kid-scope` (globals.css) đổi `--site-navy*` sang chúng, nên cả UI học sinh
    // đang dùng `bg-site-navy`... đổi theo thương hiệu mà không phải sửa từng component.
    vars['--tenant-primary-deep'] = mix(primary, '#000000', 0.38);
    vars['--tenant-night'] = mix(primary, '#000000', 0.72);
    vars['--tenant-night-raised'] = mix(primary, '#000000', 0.55);
    vars['--tenant-sky-text'] = mix(primary, WHITE, 0.82);
  }
  if (isHex(brand.accentColor)) {
    const ladder = accentLadder(brand.accentColor.toLowerCase());
    vars['--tenant-accent'] = ladder.accent;
    vars['--tenant-accent-soft'] = ladder.soft;
    vars['--tenant-accent-track'] = ladder.track;
    vars['--tenant-accent-ink'] = ladder.ink;
    vars['--tenant-accent-light'] = mix(ladder.accent, WHITE, 0.4);
  }
  const background = usableBackground(brand.backgroundColor);
  if (background) vars['--tenant-bg'] = background;
  const corner = CORNER_STYLES.find((style) => style === brand.cornerStyle);
  if (corner && corner !== 'ROUNDED') {
    vars['--tenant-radius-card'] = `${CORNER_RADII[corner][0]}px`;
    vars['--tenant-radius-control'] = `${CORNER_RADII[corner][1]}px`;
    // Hệ số cho mọi bo góc Tailwind (`rounded-xl`, `rounded-[20px]`...) trong app học sinh: kiểu "Vuông" và "Bo tròn" phải thấy ở cả thẻ, nút, ô, không chỉ ở `--radius-card`.
    vars['--tenant-radius-scale'] = String(CORNER_SCALES[corner]);
  }
  return vars;
}

export type BrandWarning = 'primaryLowContrast' | 'accentLowContrast' | 'backgroundDark' | 'nodeColorClash';

/**
 * Cảnh báo màu khó đọc (màn Thương hiệu): màu chính làm nền nút nên chữ tự đổi và không cần cảnh báo, nhưng màu chính quá nhạt thì nút chìm vào nền trắng; màu phụ quá nhạt thì vạch,
 * biểu tượng chìm; nền tối thì chữ app không đọc được (và bị bỏ); màu nút bản đồ gần cam hay xám thì em khó nhận ra bài đang học, bài khoá.
 */
export function brandWarnings(brand: BrandInput): BrandWarning[] {
  const warnings: BrandWarning[] = [];
  const background = usableBackground(brand.backgroundColor) ?? DEFAULT_BACKGROUND;
  if (isHex(brand.primaryColor) && contrast(brand.primaryColor, background) < AA_LARGE) warnings.push('primaryLowContrast');
  if (isHex(brand.accentColor) && contrast(brand.accentColor, background) < AA_LARGE) warnings.push('accentLowContrast');
  if (isHex(brand.backgroundColor) && !usableBackground(brand.backgroundColor)) warnings.push('backgroundDark');
  if (isHex(brand.mapNodeColor) && nodeColorClash(brand.mapNodeColor)) warnings.push('nodeColorClash');
  return warnings;
}
