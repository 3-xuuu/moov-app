/**
 * Thanh tiến độ: màu chỉ ở phần đã làm (màu đặt trên dữ liệu, không phải trên khung). Một chỗ cho vai trò `progressbar`,
 * giá trị aria và cách tính phần trăm; nơi dùng chỉ đổi cỡ và màu qua `trackClass`, `fillClass`.
 */
export function ProgressBar({
  done,
  total,
  label,
  trackClass = 'h-2 bg-accent-track',
  fillClass = 'bg-accent',
}: {
  done: number;
  total: number;
  label: string;
  trackClass?: string;
  fillClass?: string;
}) {
  const percent = total > 0 ? Math.min(100, Math.round((done / total) * 100)) : 0;
  return (
    <div role="progressbar" aria-label={label} aria-valuemin={0} aria-valuemax={total} aria-valuenow={done} className={`w-full overflow-hidden rounded-full ${trackClass}`}>
      <div className={`h-full rounded-full transition-[width] duration-300 motion-reduce:transition-none ${fillClass}`} style={{ width: `${percent}%` }} />
    </div>
  );
}
