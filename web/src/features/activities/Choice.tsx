import type { ReactNode } from 'react';
import { CheckIcon, CloseIcon } from '@/shared/ui/icons';

/** Kết quả một lựa chọn sau khi nộp. Báo bằng icon và chữ đọc được, không chỉ bằng màu (người mù màu, trình đọc màn hình). */
export type Verdict = 'right' | 'wrong' | 'missed' | null;

const VERDICT_STYLE: Record<Exclude<Verdict, null>, string> = {
  right: 'border-positive bg-pill-positive-bg text-pill-positive-ink',
  wrong: 'border-negative bg-pill-negative-bg text-pill-negative-ink',
  missed: 'border-dashed border-positive bg-surface text-pill-positive-ink',
};

type Props = {
  children: ReactNode;
  selected?: boolean;
  verdict?: Verdict;
  /** Chữ nói kết quả khi có `verdict` (ví dụ "Đáp án đúng", "Em chọn"): hiện ở góc phải, không chỉ để trình đọc màn hình. */
  verdictLabel?: string;
  /** Nhãn chữ cái đầu ô (A, B, C... của MCQ, V1-06). */
  badge?: string;
  /** Ô hẹp (hai cột của MATCH trên điện thoại): icon nhỏ, nhãn kết quả chỉ cho trình đọc màn hình, chữ được xuống dòng. */
  compact?: boolean;
  /** Đáp án chỉ một hai từ, xếp cạnh nhau (True, False, Not Given): chữ ở giữa ô, gọn để không xuống dòng. */
  center?: boolean;
  /** Ảnh của đáp án: nằm trên, chữ cái và chữ nằm dưới, để hình đủ to mà vẫn chọn bằng cả thẻ. */
  image?: string;
  disabled?: boolean;
  onClick?: () => void;
} & (
  | { kind?: 'button' }
  // Nhóm radio cần chung `name` để trình duyệt cho đổi đáp án bằng phím mũi tên.
  | { kind: 'radio'; name: string }
  | { kind: 'checkbox'; name: string }
);

/**
 * Một lựa chọn cỡ ngón tay (cao tối thiểu 56px), dáng "ấn được" của kit Figma v3: viền 2px, gờ dưới 5px lún khi ấn; chọn rồi
 * thì viền cyan nền cyan nhạt. `radio` và `checkbox` là `<input>` thật phủ kín thẻ (trong suốt): đúng ngữ nghĩa, phím mũi tên
 * và Space theo chuẩn trình duyệt, vẫn là một vùng bấm lớn. `button` (có `aria-pressed`) dùng cho MATCH, nơi mỗi lần chạm là
 * một bước nối chứ không phải chọn một đáp án.
 */
export function Choice(props: Props) {
  const { children, selected = false, verdict = null, verdictLabel, badge, compact = false, center = false, image, disabled, onClick } = props;
  const state = verdict
    ? VERDICT_STYLE[verdict]
    : selected
      ? 'border-accent bg-accent-soft text-ink'
      : `border-border bg-surface text-ink ${disabled ? '' : 'hover:border-control'}`;
  const box = `relative flex min-h-14 w-full touch-manipulation items-center ${image ? 'h-full flex-wrap content-start' : ''} rounded-2xl border-2 border-b-[5px] py-3 ${center ? 'justify-center px-1.5 text-center text-base @md:text-lg' : compact ? 'gap-2 px-3 text-left text-base' : 'gap-3 px-4 text-left text-lg'} font-display font-semibold transition-[transform,border-color,background-color] duration-[120ms] has-[:focus-visible]:outline-3 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-site-navy motion-reduce:transition-none ${disabled ? '' : 'active:translate-y-0.5 active:border-b-[3px]'} ${state}`;
  const badgeTone = verdict === 'right' || verdict === 'missed' ? 'bg-positive text-white' : verdict === 'wrong' ? 'bg-negative text-white' : selected ? 'bg-accent text-white' : 'border-2 border-border text-muted';
  const lead = verdict === 'right' || verdict === 'missed' ? <CheckIcon /> : verdict === 'wrong' ? <CloseIcon /> : badge;
  // Ô đầu: chữ cái (chỉ để nhìn, tên truy cập là nội dung đáp án) hoặc dấu đúng/sai sau khi nộp. Kết quả nói bằng chữ ở `tail`.
  const marks = lead ? (
    <span aria-hidden="true" className={`grid shrink-0 place-items-center rounded-lg text-sm font-bold ${compact ? 'size-6' : 'size-8'} ${badgeTone}`}>
      {lead}
    </span>
  ) : null;
  // eslint-disable-next-line @next/next/no-img-element -- URL ký đổi mỗi giờ (AGENTS.md, mục Giao diện)
  const picture = image ? <img src={image} alt="" className="block h-28 w-full rounded-[var(--radius-control)] object-contain sm:h-36" /> : null;
  const tail = verdict && verdictLabel ? <span className={compact ? 'sr-only' : 'ml-auto shrink-0 pl-2 text-sm font-bold'}>{verdictLabel}</span> : null;

  if (props.kind === 'radio' || props.kind === 'checkbox') {
    return (
      <label className={`${box} ${disabled ? 'cursor-default' : 'cursor-pointer'}`}>
        <input type={props.kind} name={props.name} checked={selected} disabled={disabled} onChange={onClick} className="absolute inset-0 size-full cursor-[inherit] opacity-0" />
        {picture}
        {marks}
        <span className={`min-w-0 break-words ${image ? 'flex-1' : ''}`}>{children}</span>
        {tail}
      </label>
    );
  }
  return (
    <button type="button" aria-pressed={selected} disabled={disabled} onClick={onClick} className={`${box} disabled:cursor-default`}>
      {picture}
      {marks}
      <span className={`min-w-0 break-words ${image ? 'flex-1' : ''}`}>{children}</span>
      {tail}
    </button>
  );
}
