/**
 * Bố cục app học sinh do chủ trung tâm chọn (Nhóm 14, U6; `centers.app_layout`). Hàm thuần, bản sao luật của api (`AppLayouts.java`); hai bên chạy CÙNG bộ ca
 * `api/src/test/resources/app-layout-cases/cases.json`. Ẩn một mục chỉ ẩn lối vào: đường dẫn vẫn mở được.
 *
 * Thêm mục mới vào app: thêm mã vào danh sách ở CẢ HAI bên; trung tâm đã chỉnh từ trước tự thấy mục mới ở cuối.
 */

/** Khối phụ của trang chủ. Thẻ Học tiếp và danh sách khoá luôn ở đầu. */
export const HOME_BLOCKS = ['streak', 'quests', 'code', 'practice'] as const;
export type HomeBlock = (typeof HOME_BLOCKS)[number];
/** Em phải luôn nhập được mã. */
export const HOME_REQUIRED: readonly HomeBlock[] = ['code'];

/** Mục của menu trên (máy tính) và mục Em. Trang chủ, Bản đồ, Nhiệm vụ, Phụ huynh luôn có nên không nằm ở đây; Xếp hạng có công tắc riêng. */
export const MENU_ITEMS = ['exams', 'arena', 'shop', 'refer', 'vocab', 'showcase', 'practice'] as const;
export type MenuItem = (typeof MENU_ITEMS)[number];

/** Ô chọn được cho ba ô giữa của thanh dưới trên điện thoại (hai đầu là Thế giới và Em). */
export const TAB_ITEMS = ['quests', 'arena', 'shop', 'exams', 'map', 'practice'] as const;
export type TabItem = (typeof TAB_ITEMS)[number];
export const MAX_TABS = 3;

export type Section<T> = { order: T[]; hidden: T[] };
export type AppLayout = {
  home: Section<HomeBlock>;
  tabs: TabItem[];
  menu: Section<MenuItem>;
  /** NAMED: nút bản đồ có tên bài. NUMBERS: chỉ có số. */
  map: 'NAMED' | 'NUMBERS';
  /** NARROW: thẻ làm bài gọn giữa màn. WIDE: thẻ rộng, đáp án trắc nghiệm hai cột trên máy tính. */
  lesson: 'NARROW' | 'WIDE';
};

export const DEFAULT_LAYOUT: AppLayout = {
  home: { order: [...HOME_BLOCKS], hidden: [] },
  tabs: ['quests', 'arena', 'shop'],
  menu: { order: [...MENU_ITEMS], hidden: [] },
  map: 'NAMED',
  lesson: 'NARROW',
};

type Json = Record<string, unknown>;

function isObject(value: unknown): value is Json {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

const onlyKeys = (value: Json, allowed: readonly string[]) => Object.keys(value).every((key) => allowed.includes(key));

function codes<T extends string>(value: unknown, allowed: readonly T[]): T[] | null {
  if (!Array.isArray(value) || new Set(value).size !== value.length) return null;
  return value.every((item): item is T => (allowed as readonly unknown[]).includes(item)) ? [...value] : null;
}

function section<T extends string>(value: unknown, allowed: readonly T[]): Section<T> | null {
  if (value === undefined) return { order: [...allowed], hidden: [] };
  if (!isObject(value) || !onlyKeys(value, ['order', 'hidden'])) return null;
  const order = value.order === undefined ? [...allowed] : codes(value.order, allowed);
  const hidden = value.hidden === undefined ? [] : codes(value.hidden, allowed);
  if (!order || !hidden) return null;
  return { order: [...order, ...allowed.filter((code) => !order.includes(code))], hidden: allowed.filter((code) => hidden.includes(code)) };
}

function choice<T extends string>(value: unknown, fallback: T, other: T): T | null {
  if (value === undefined) return fallback;
  return value === fallback || value === other ? (value as T) : null;
}

/** Bố cục đủ trường dựng lại từ danh sách cho phép; null nếu không hợp lệ. */
export function normalizeLayout(raw: unknown): AppLayout | null {
  if (!isObject(raw) || !onlyKeys(raw, ['home', 'tabs', 'menu', 'map', 'lesson'])) return null;
  const home = section(raw.home, HOME_BLOCKS);
  const menu = section(raw.menu, MENU_ITEMS);
  const map = choice(raw.map, 'NAMED', 'NUMBERS');
  const lesson = choice(raw.lesson, 'NARROW', 'WIDE');
  if (!home || !menu || !map || !lesson || home.hidden.some((code) => HOME_REQUIRED.includes(code))) return null;
  const tabs = raw.tabs === undefined ? DEFAULT_LAYOUT.tabs.filter((tab) => !isHidden(menu, tab)) : codes(raw.tabs, TAB_ITEMS);
  if (!tabs || tabs.length === 0 || tabs.length > MAX_TABS || tabs.some((tab) => isHidden(menu, tab))) return null;
  return { home, tabs, menu, map, lesson };
}

/** Bố cục để vẽ app: dữ liệu lạ thì dùng mặc định, không làm hỏng app học sinh. */
export function layoutOf(raw: unknown): AppLayout {
  return normalizeLayout(raw) ?? DEFAULT_LAYOUT;
}

function isHidden(menu: Section<MenuItem>, tab: TabItem): boolean {
  return (menu.hidden as readonly string[]).includes(tab);
}

export function shown<T>(part: Section<T>): T[] {
  return part.order.filter((code) => !part.hidden.includes(code));
}

/** Đổi chỗ một mục lên (-1) hay xuống (1) một bậc; ra ngoài danh sách thì giữ nguyên. */
export function move<T>(list: readonly T[], item: T, step: -1 | 1): T[] {
  const from = list.indexOf(item);
  const to = from + step;
  const out = [...list];
  if (from < 0 || to < 0 || to >= list.length) return out;
  [out[from], out[to]] = [out[to] as T, out[from] as T];
  return out;
}

/** Ẩn hay hiện một mục menu. Ẩn thì mục rời luôn thanh dưới (ẩn là ẩn ở mọi nơi); thanh dưới trống thì đưa Nhiệm vụ vào. */
export function setMenuHidden(layout: AppLayout, item: MenuItem, hide: boolean): AppLayout {
  const hidden = MENU_ITEMS.filter((code) => (code === item ? hide : layout.menu.hidden.includes(code)));
  const tabs = hide ? layout.tabs.filter((tab) => tab !== item) : layout.tabs;
  return { ...layout, menu: { ...layout.menu, hidden }, tabs: tabs.length > 0 ? tabs : ['quests'] };
}
