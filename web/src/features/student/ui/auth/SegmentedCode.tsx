'use client';

import { useId, useState, type InputHTMLAttributes } from 'react';

/**
 * Ô nhập mã chia ô (OTP 6 số V3-03, mã kích hoạt 4 nhóm V3-04): các ô chỉ để nhìn, bên dưới là MỘT `<input>` thật phủ kín,
 * trong suốt. Một input nên dán cả mã, tự điền OTP từ tin nhắn (`autocomplete="one-time-code"`), trình đọc màn hình và
 * Playwright `fill` đều chạy như ô thường; ô đang gõ được tô viền.
 *
 * @param groups số ký tự mỗi ô (OTP: sáu ô 1 ký tự; mã kích hoạt: bốn ô 4 ký tự)
 * @param display chuỗi hiện trong các ô, đã bỏ dấu gạch (giá trị của input có thể có gạch để đối chiếu với thẻ)
 */
export function SegmentedCode({
  label,
  hint,
  groups,
  display,
  tone = 'normal',
  ...input
}: {
  label: string;
  hint?: string;
  groups: number[];
  display: string;
  tone?: 'normal' | 'error';
} & Omit<InputHTMLAttributes<HTMLInputElement>, 'className'>) {
  const id = useId();
  const [focused, setFocused] = useState(false);
  // Vị trí bắt đầu của từng ô trong chuỗi (cộng dồn cỡ các ô trước).
  const starts = groups.map((_, index) => groups.slice(0, index).reduce((sum, size) => sum + size, 0));
  const total = groups.reduce((sum, size) => sum + size, 0);
  const cells = groups.map((size, index) => {
    const start = starts[index];
    // Ô đang gõ; đã điền đủ mà vẫn focus thì tô ô cuối.
    const active = focused && (display.length >= total ? index === groups.length - 1 : display.length >= start && display.length < start + size);
    return { start, text: display.slice(start, start + size), size, active };
  });
  const border = tone === 'error' ? 'border-negative bg-pill-negative-bg text-pill-negative-ink' : 'border-site-lift bg-site-paper-2 text-site-ink';

  return (
    <div className="w-full">
      <label htmlFor={id} className="mb-2 block font-display text-[15px] font-semibold text-site-text-2">
        {label}
      </label>
      <div className="relative">
        <div aria-hidden="true" className="flex justify-center gap-2.5">
          {cells.map((cell) => (
            <span
              key={cell.start}
              // Ô 4 ký tự (mã kích hoạt) ở điện thoại 360px không đủ chỗ cho cỡ chữ của ô 1 số: thu nhỏ để chữ không tràn ra ngoài ô.
              className={`grid h-14 min-w-0 flex-1 place-items-center rounded-xl border-2 border-b-4 font-display font-bold uppercase ${cell.size === 1 ? 'max-w-16 text-2xl tracking-[0.08em]' : 'text-lg min-[400px]:text-2xl min-[400px]:tracking-[0.08em]'} ${
                cell.active ? 'border-site-cyan bg-white' : border
              }`}
            >
              {cell.text || <span className="text-site-line-2">{cell.size === 1 ? '' : '····'.slice(0, cell.size)}</span>}
            </span>
          ))}
        </div>
        <input
          id={id}
          {...input}
          aria-describedby={hint ? `${id}-hint` : undefined}
          onFocus={() => setFocused(true)}
          onBlur={() => setFocused(false)}
          className="absolute inset-0 size-full cursor-text rounded-xl text-transparent caret-transparent opacity-0 focus:outline-none"
        />
      </div>
      {hint ? (
        <p id={`${id}-hint`} className="mt-2 text-sm text-site-muted">
          {hint}
        </p>
      ) : null}
    </div>
  );
}
