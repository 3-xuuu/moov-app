'use client';

/**
 * "Đánh dấu đọc hết". Dùng `aria-disabled` thay cho `disabled`: nút đang giữ focus không được làm mất focus khi vừa bấm xong (hết dòng
 * chưa đọc hay đang chạy).
 */
export function MarkAllButton({ label, disabled, onClick }: { label: string; disabled: boolean; onClick: () => void }) {
  return (
    <button
      type="button"
      aria-disabled={disabled || undefined}
      onClick={() => {
        if (!disabled) onClick();
      }}
      className="min-h-11 shrink-0 touch-manipulation rounded-[var(--radius-control)] px-3 text-sm font-medium text-accent-ink hover:bg-raised focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent aria-disabled:cursor-default aria-disabled:text-muted aria-disabled:opacity-60 aria-disabled:hover:bg-transparent"
    >
      {label}
    </button>
  );
}
