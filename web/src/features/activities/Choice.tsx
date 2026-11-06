import type { ReactNode } from 'react';
import { CheckIcon, CloseIcon } from '@/shared/ui/icons';

/** Kết quả một lựa chọn sau khi nộp. Báo bằng icon và chữ đọc được, không chỉ bằng màu (người mù màu, trình đọc màn hình). */
export type Verdict = 'right' | 'wrong' | 'missed' | null;

const VERDICT_STYLE: Record<Exclude<Verdict, null>, string> = {
  right: 'border-positive bg-pill-positive-bg text-pill-positive-ink',
  wrong: 'border-negative bg-pill-negative-bg text-pill-negative-ink',
  missed: 'border-positive bg-surface text-ink',
};

type Props = {
  children: ReactNode;
  selected?: boolean;
  verdict?: Verdict;
  /** Chữ cho trình đọc màn hình khi có `verdict` (ví dụ "Đúng"). */
  verdictLabel?: string;
  disabled?: boolean;
  onClick?: () => void;
} & (
  | { kind?: 'button' }
  // Nhóm radio cần chung `name` để trình duyệt cho đổi đáp án bằng phím mũi tên.
  | { kind: 'radio'; name: string }
  | { kind: 'checkbox'; name: string }
);

/**
 * Một lựa chọn cỡ ngón tay (cao tối thiểu 48px): thẻ lớn, chọn rồi thì tô nền nhạt của màu trung tâm. `radio` và `checkbox`
 * là `<input>` thật phủ kín thẻ (trong suốt): đúng ngữ nghĩa, phím mũi tên và Space theo chuẩn trình duyệt, vẫn là một vùng bấm
 * lớn. `button` (có `aria-pressed`) dùng cho MATCH, nơi mỗi lần chạm là một bước nối chứ không phải chọn một đáp án.
 */
export function Choice(props: Props) {
  const { children, selected = false, verdict = null, verdictLabel, disabled, onClick } = props;
  const state = verdict ? VERDICT_STYLE[verdict] : selected ? 'border-accent bg-accent-soft text-accent-ink' : 'border-control bg-surface text-ink hover:bg-raised';
  const box = `relative flex min-h-12 w-full items-center justify-between gap-3 rounded-[var(--radius-card)] border-2 px-4 py-2.5 text-left text-base transition-colors duration-150 has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-accent ${state}`;
  const marks = (
    <>
      {verdict === 'right' || verdict === 'missed' ? <span className="shrink-0 text-positive"><CheckIcon /></span> : null}
      {verdict === 'wrong' ? <span className="shrink-0 text-negative"><CloseIcon /></span> : null}
      {verdict && verdictLabel ? <span className="sr-only">{verdictLabel}</span> : null}
    </>
  );

  if (props.kind === 'radio' || props.kind === 'checkbox') {
    return (
      <label className={`${box} ${disabled ? 'cursor-default' : 'cursor-pointer'}`}>
        <input type={props.kind} name={props.name} checked={selected} disabled={disabled} onChange={onClick} className="absolute inset-0 size-full cursor-[inherit] opacity-0" />
        <span className="min-w-0">{children}</span>
        {marks}
      </label>
    );
  }
  return (
    <button type="button" aria-pressed={selected} disabled={disabled} onClick={onClick} className={`${box} disabled:cursor-default`}>
      <span className="min-w-0">{children}</span>
      {marks}
    </button>
  );
}
