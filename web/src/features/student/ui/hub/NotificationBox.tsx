/* eslint-disable @next/next/no-img-element -- ảnh tĩnh trong public/site, không qua image optimizer (AGENTS.md, mục Giao diện) */
import type { ReactNode } from 'react';

/**
 * Hình dạng một dòng thông báo của app học sinh, dùng chung cho hộp thư và khung xem trước ở màn "Gửi thông báo" của trung tâm: đổi ở đây là
 * cả hai cùng đổi, nên người gửi thấy đúng thứ em sẽ thấy.
 */
export const ANNOUNCEMENT_ICON = '/site/icon-school.webp';

export const notificationBox = (read: boolean) => `flex items-start gap-3 rounded-2xl p-3 ${read ? 'bg-white' : 'bg-site-cyan-soft'}`;

/**
 * @param from người gửi (thông báo tự soạn: "Từ <trung tâm>"); chữ do người viết được giữ xuống dòng, luôn là chữ thuần
 * @param unreadLabel chữ cho trình đọc màn hình khi chưa đọc; bỏ trống là đã đọc (không có chấm)
 */
export function NotificationContent({ icon, from, title, body, unreadLabel, children }: { icon: string; from?: string; title: string; body: string | null; unreadLabel?: string; children?: ReactNode }) {
  return (
    <>
      <img src={icon} alt="" width={44} height={44} className="size-11 shrink-0" />
      <span className="min-w-0 flex-1 [overflow-wrap:anywhere]">
        {from ? <span className="block text-xs font-bold text-site-muted">{from}</span> : null}
        <span className="block font-display font-bold text-site-ink">{title}</span>
        {body ? <span className={`block text-sm text-site-text-2 ${from ? 'mt-0.5 whitespace-pre-line' : ''}`}>{body}</span> : null}
        {children}
      </span>
      {unreadLabel ? (
        <span className="mt-1 size-2.5 shrink-0 rounded-full bg-site-orange">
          <span className="sr-only">{unreadLabel}</span>
        </span>
      ) : null}
    </>
  );
}
