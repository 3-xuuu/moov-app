/** Logo của trung tâm (32px), hoặc chữ cái đầu của tên trên tông nhạt của màu chính khi chưa có logo. */
export function CenterAvatar({ name, logoUrl, size = 32 }: { name: string; logoUrl?: string | null; size?: number }) {
  if (logoUrl) {
    // Ảnh từ bucket công khai, không qua image optimizer của Next (AGENTS.md, mục Giao diện).
    // eslint-disable-next-line @next/next/no-img-element
    return <img src={logoUrl} alt="" width={size} height={size} className="shrink-0 rounded-md object-contain" style={{ width: size, height: size }} />;
  }
  const initial = name.trim().charAt(0).toUpperCase() || '·';
  return (
    <span
      aria-hidden="true"
      className="flex shrink-0 items-center justify-center rounded-md bg-accent-soft text-sm font-semibold text-accent-ink"
      style={{ width: size, height: size }}
    >
      {initial}
    </span>
  );
}
