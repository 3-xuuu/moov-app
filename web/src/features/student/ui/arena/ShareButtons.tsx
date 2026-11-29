'use client';

import { useEffect, useRef, useState, useSyncExternalStore } from 'react';
import { BTN_NAVY, FOCUS_LIGHT } from '../hub/styles';

const noSubscribe = () => () => {};
// Web Share API chỉ có ở một số trình duyệt (điện thoại): trên máy tính chỉ còn nút Sao chép. Không đọc `navigator` lúc render (hydration).
const canShare = () => typeof navigator !== 'undefined' && typeof navigator.share === 'function';

const GHOST = `${BTN_NAVY} bg-white/15 text-white shadow-none hover:bg-white/25 ${FOCUS_LIGHT}`;

/**
 * Sao chép và gửi cho bạn (Figma V2-18). "Gửi cho bạn" mở bảng chia sẻ của máy (Zalo, tin nhắn... tuỳ máy cài), không gọi API Zalo nào. Sao chép
 * dùng Clipboard API: trình duyệt chặn (không phải https, chưa cho phép) thì nút không đổi nhãn "Đã sao chép", em không bị báo sai.
 */
export function CopyShare({ copyText, shareText, shareUrl, copyLabel, copiedLabel, shareLabel }: {
  copyText: string;
  shareText: string;
  shareUrl?: string;
  copyLabel: string;
  copiedLabel: string;
  shareLabel: string;
}) {
  const [copied, setCopied] = useState(false);
  const timer = useRef<number | null>(null);
  const share = useSyncExternalStore(noSubscribe, canShare, () => false);

  useEffect(
    () => () => {
      if (timer.current !== null) window.clearTimeout(timer.current);
    },
    [],
  );

  async function copy() {
    try {
      await navigator.clipboard.writeText(copyText);
    } catch {
      return;
    }
    setCopied(true);
    if (timer.current !== null) window.clearTimeout(timer.current);
    timer.current = window.setTimeout(() => setCopied(false), 2000);
  }

  async function send() {
    try {
      await navigator.share({ text: shareText, ...(shareUrl ? { url: shareUrl } : {}) });
    } catch {
      // em đóng bảng chia sẻ: không phải lỗi
    }
  }

  return (
    <div className="flex flex-wrap items-center gap-3">
      <button type="button" onClick={() => void copy()} className={GHOST}>
        {copied ? copiedLabel : copyLabel}
      </button>
      {share ? (
        <button type="button" onClick={() => void send()} className={GHOST}>
          {shareLabel}
        </button>
      ) : null}
      <span role="status" className="sr-only">
        {copied ? copiedLabel : ''}
      </span>
    </div>
  );
}
