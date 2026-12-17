'use client';

import { useEffect, useRef } from 'react';

/**
 * Chặn rời trang khi một việc không nên bỏ dở đang chạy (AI đang sinh bài hay dịch): hỏi lại, và nếu người dùng vẫn rời thì gọi `onLeave` (dừng việc đó). Ba đường rời:
 * - đóng tab, tải lại, đi sang trang ngoài: hộp thoại gốc của trình duyệt (`beforeunload`; trình duyệt không cho đổi chữ), rồi `pagehide` gọi `onLeave` khi đã rời thật;
 * - bấm link nội bộ (Next không có sẵn chặn chuyển trang): chặn ở pha capture, `confirm` với `message`; đồng ý thì gọi `onLeave` rồi để link chạy;
 * - nút Back: thêm một mục lịch sử cùng URL lúc bật, nên Back lần đầu chỉ rơi vào mục đó; `confirm` rồi mới lùi thật (lùi tiếp một mục) hoặc đặt lại mục. Hết việc thì mục thừa còn đó:
 *   Back lần đầu không đi đâu (chấp nhận, đổi lại việc chặn được Back).
 * `needsConfirm` (không bắt buộc, mặc định luôn hỏi) được hỏi LÚC rời: trả false thì cho rời không hỏi. Dành cho chỗ bật suốt phiên soạn (một mục lịch sử cho cả phiên) mà chỉ hỏi khi
 * còn việc chưa lưu; bật tắt `active` theo từng lần sửa sẽ thêm một mục lịch sử mỗi lần.
 * `onLeave` chỉ gọi tối đa một lần cho mỗi lần bật. Dùng giá trị mới nhất của `message` và `onLeave`, nên đổi chúng không gỡ rồi gắn lại các bộ lắng nghe.
 */
export function useLeaveGuard(active: boolean, message: string, onLeave: () => void, needsConfirm?: () => boolean): void {
  const latest = useRef({ message, onLeave, needsConfirm });
  const hasHistoryEntry = useRef(false);
  useEffect(() => {
    latest.current = { message, onLeave, needsConfirm };
  });

  useEffect(() => {
    if (!active) {
      hasHistoryEntry.current = false;
      return;
    }
    let stopped = false;
    const stop = () => {
      if (stopped) return;
      stopped = true;
      latest.current.onLeave();
    };

    const confirmNeeded = () => latest.current.needsConfirm?.() ?? true;
    const beforeUnload = (event: BeforeUnloadEvent) => {
      if (!confirmNeeded()) return;
      event.preventDefault();
      event.returnValue = '';
    };
    // Chỉ chạy khi trang thật sự rời đi (người dùng đã đồng ý ở hộp thoại của trình duyệt).
    const pageHide = () => stop();

    const click = (event: MouseEvent) => {
      if (event.defaultPrevented || event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
      const anchor = (event.target as Element | null)?.closest?.('a[href]') as HTMLAnchorElement | null;
      if (!anchor || (anchor.target && anchor.target !== '_self') || anchor.hasAttribute('download')) return;
      const url = new URL(anchor.href, window.location.href);
      // Link ra ngoài trang đã có `beforeunload`; link về chính trang này (chỉ đổi `#`) không rời đi đâu.
      if (url.origin !== window.location.origin) return;
      if (url.pathname === window.location.pathname && url.search === window.location.search) return;
      if (!confirmNeeded() || window.confirm(latest.current.message)) {
        stop();
      } else {
        event.preventDefault();
        event.stopPropagation();
      }
    };

    if (!hasHistoryEntry.current) {
      window.history.pushState(null, '', window.location.href);
      hasHistoryEntry.current = true;
    }
    const popState = () => {
      if (!confirmNeeded() || window.confirm(latest.current.message)) {
        stop();
        window.history.back();
      } else {
        window.history.pushState(null, '', window.location.href);
      }
    };

    window.addEventListener('beforeunload', beforeUnload);
    window.addEventListener('pagehide', pageHide);
    document.addEventListener('click', click, true);
    window.addEventListener('popstate', popState);
    return () => {
      window.removeEventListener('beforeunload', beforeUnload);
      window.removeEventListener('pagehide', pageHide);
      document.removeEventListener('click', click, true);
      window.removeEventListener('popstate', popState);
    };
  }, [active]);
}
