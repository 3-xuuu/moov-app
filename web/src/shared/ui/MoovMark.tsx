/** Dấu của Moov App: chữ M vẽ bằng một nét liền như một lộ trình đi qua bốn điểm, màu --brand của trang Moov. */
export function MoovMark({ size = 24 }: { size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" aria-hidden="true" focusable="false">
      <path d="M3.5 19V6.5l8.5 9 8.5-9V19" fill="none" stroke="var(--brand)" strokeWidth="2.6" strokeLinecap="round" strokeLinejoin="round" />
      <circle cx="3.5" cy="19" r="1.9" fill="var(--brand)" />
      <circle cx="20.5" cy="19" r="1.9" fill="var(--brand)" />
    </svg>
  );
}
