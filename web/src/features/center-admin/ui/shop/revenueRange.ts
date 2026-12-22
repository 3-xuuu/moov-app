/** Khoảng ngày của màn Doanh thu. Ngày là chuỗi yyyy-mm-dd theo giờ Việt Nam, tính bằng UTC để không lệch theo múi giờ của máy. */
export const PRESETS = ['7d', '30d', 'month', 'year', 'all', 'custom'] as const;
export type Preset = (typeof PRESETS)[number];
export const GROUPS = ['DAY', 'MONTH', 'YEAR'] as const;
export type Group = (typeof GROUPS)[number];

const DAY_MS = 86_400_000;
/** Cùng trần với api (`ShopRevenue.MAX_DAYS`). */
const MAX_DAYS = 366;
export const EARLIEST = '2000-01-01';

/** Ngày lấy từ địa chỉ: chỉ nhận ngày có thật trong khoảng api chịu được, không thì bỏ. */
function validDay(value: string | null, today: string): string | undefined {
  if (!value || !/^\d{4}-\d{2}-\d{2}$/.test(value) || value < EARLIEST || value > today) return undefined;
  const date = utcDate(value);
  return !Number.isNaN(date.getTime()) && date.toISOString().startsWith(value) ? value : undefined;
}

export function vietnamToday(now = new Date()): string {
  return new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Ho_Chi_Minh', year: 'numeric', month: '2-digit', day: '2-digit' }).format(now);
}

export function utcDate(day: string): Date {
  return new Date(`${day}T00:00:00Z`);
}

function minusDays(day: string, days: number): string {
  return new Date(utcDate(day).getTime() - days * DAY_MS).toISOString().slice(0, 10);
}

/** from, to gửi lên api; bỏ from là tất cả. `compare`: kiểu kỳ để api chọn kỳ so sánh (DAYS: đúng từng ấy ngày ngay trước; YEAR: cùng kỳ năm trước). */
export function rangeOf(preset: Preset, today: string, from: string | null, to: string | null): { from?: string; to?: string; compare?: 'DAYS' | 'YEAR' } {
  switch (preset) {
    case '7d':
      return { from: minusDays(today, 6), compare: 'DAYS' };
    case '30d':
      return { from: minusDays(today, 29), compare: 'DAYS' };
    case 'month':
      return { from: `${today.slice(0, 7)}-01` };
    case 'year':
      return { from: `${today.slice(0, 4)}-01-01`, compare: 'YEAR' };
    case 'all':
      return {};
    case 'custom': {
      const first = validDay(from, today);
      const last = validDay(to, today);
      // Đảo ngược thì bỏ ngày cuối, xem tới hôm nay.
      return { from: first, to: first && last && last < first ? undefined : last };
    }
  }
}

/** Nhóm theo ngày chỉ khi khoảng đủ ngắn; "tất cả" chưa biết dài bao nhiêu nên không cho. */
export function dayAllowed(range: { from?: string; to?: string }, today: string): boolean {
  if (!range.from) return false;
  return (utcDate(range.to ?? today).getTime() - utcDate(range.from).getTime()) / DAY_MS < MAX_DAYS;
}
