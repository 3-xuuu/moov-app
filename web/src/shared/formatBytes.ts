import type { useFormatter } from 'next-intl';

/** Dung lượng file dễ đọc (KB, MB, GB), không bao giờ ra "0 MB" cho file nhỏ. */
export function formatBytes(format: ReturnType<typeof useFormatter>, bytes: number | undefined): string {
  const value = bytes ?? 0;
  if (value >= 1024 ** 3) return format.number(value / 1024 ** 3, { style: 'unit', unit: 'gigabyte', maximumFractionDigits: 1 });
  if (value >= 1024 ** 2) return format.number(value / 1024 ** 2, { style: 'unit', unit: 'megabyte', maximumFractionDigits: 1 });
  return format.number(value / 1024, { style: 'unit', unit: 'kilobyte', maximumFractionDigits: 0 });
}
