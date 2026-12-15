import type { ReactNode } from 'react';

/** Icon SVG của màn xem lại (đường Lucide, trang trí: chữ bên cạnh đã nói nghĩa). Không dùng emoji. */
function Svg({ size = 20, className, children, fill = 'none' }: { size?: number; className?: string; children: ReactNode; fill?: string }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" fill={fill} stroke="currentColor" strokeWidth={2.4} strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" className={className}>
      {children}
    </svg>
  );
}

type IconProps = { size?: number; className?: string };

/** Đúng: dấu tích trong vòng tròn. */
export const RightIcon = (p: IconProps) => (
  <Svg {...p}>
    <circle cx="12" cy="12" r="10" />
    <path d="m8 12.5 2.8 2.8L16.5 9.5" />
  </Svg>
);

/** Đúng một phần: vòng tròn tô nửa (½). */
export const PartialIcon = (p: IconProps) => (
  <Svg {...p}>
    <circle cx="12" cy="12" r="10" />
    <path d="M12 2a10 10 0 0 1 0 20z" fill="currentColor" />
  </Svg>
);

/** Sai: dấu nhân trong vòng tròn. */
export const WrongIcon = (p: IconProps) => (
  <Svg {...p}>
    <circle cx="12" cy="12" r="10" />
    <path d="m9 9 6 6M15 9l-6 6" />
  </Svg>
);

/** Đã xem (bài đọc, thẻ từ): con mắt. */
export const SeenIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12z" />
    <circle cx="12" cy="12" r="3" />
  </Svg>
);

/** Chưa làm: vòng tròn nét đứt. */
export const TodoIcon = (p: IconProps) => (
  <Svg {...p}>
    <circle cx="12" cy="12" r="10" strokeDasharray="3 3.6" />
  </Svg>
);

/** Đang chờ gửi (mất mạng lúc nộp): đồng hồ. */
export const PendingIcon = (p: IconProps) => (
  <Svg {...p}>
    <circle cx="12" cy="12" r="10" />
    <path d="M12 7v5l3 2" />
  </Svg>
);

/** Sao của bài: đặc khi đạt, rỗng khi chưa. */
export const StarShape = ({ filled, size = 28, className }: IconProps & { filled: boolean }) => (
  <Svg size={size} className={className} fill={filled ? 'currentColor' : 'none'}>
    <path d="M11.5 2.6a.6.6 0 0 1 1 0l2.7 5.5 6 .9a.6.6 0 0 1 .3 1l-4.4 4.3 1 6a.6.6 0 0 1-.9.6L12 18.1l-5.4 2.8a.6.6 0 0 1-.9-.6l1-6L2.3 10a.6.6 0 0 1 .3-1l6-.9z" />
  </Svg>
);

/** Làm lại: mũi tên vòng. */
export const RetryIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M3 12a9 9 0 0 1 15.5-6.3L21 8" />
    <path d="M21 3v5h-5" />
    <path d="M21 12a9 9 0 0 1-15.5 6.3L3 16" />
    <path d="M8 16H3v5" />
  </Svg>
);

/** Đóng. */
export const CloseShape = (p: IconProps) => (
  <Svg {...p}>
    <path d="M18 6 6 18M6 6l12 12" />
  </Svg>
);
