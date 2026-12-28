'use client';

import { useLocale, useTranslations } from 'next-intl';
import { useEffect, useRef, useState, type MutableRefObject } from 'react';
import { connectJr, jrUrl, type JrHandlers, type JrHost, type JrMode } from './jrHost';
import type { JrState } from './jrProject';

export type JrPhase = 'loading' | 'ready' | 'failed';

/**
 * Khung Sân khấu Bé: một `<iframe sandbox="allow-scripts">` (KHÔNG `allow-same-origin`: origin mờ, không cookie, không chạm được trang này; CSP của `/jr/*` cũng đặt `sandbox`) cộng màn nạp.
 * Cha lo việc lấy dự án (`load`) và lưu; khung lo bắt tay: đợi `jr-ready` và dự án cùng lúc rồi gửi `jr-init`. Dựng lại khi `mode`, `reloadKey` hay `load` đổi.
 * Khổ khung theo tỉ lệ 4:3 của trình soạn: soạn rộng tới 1000 px và không cao quá màn hình (nhưng không dưới 560 px), chơi (look) tối đa 640 px.
 */
export function JrFrame({
  mode,
  load,
  handlers,
  hostRef,
  reloadKey = 0,
  onPhase,
  fill = false,
}: {
  mode: JrMode;
  load: (cancelled: () => boolean) => Promise<JrState | null>;
  handlers?: JrHandlers;
  hostRef?: MutableRefObject<JrHost | null>;
  reloadKey?: number;
  onPhase?: (phase: JrPhase) => void;
  /** Khung bài thực hành toàn màn hình: rộng tối đa theo chiều cao còn lại (giữ tỉ lệ 4:3 của trình soạn). */
  fill?: boolean;
}) {
  const t = useTranslations('student.learn.jr');
  // Giữ ngôn ngữ lúc mở khung: đổi ngôn ngữ giữa chừng mà dựng lại khung thì mất phần đang làm chưa lưu.
  const [locale] = useState(useLocale());
  const frame = useRef<HTMLIFrameElement>(null);
  const [phase, setPhase] = useState<JrPhase>('loading');
  // Cha tạo `handlers` và `load` mới mỗi lần render: giữ qua ref để không dựng lại khung (và nạp lại dự án) mỗi lần.
  const handlersRef = useRef(handlers);
  const loadRef = useRef(load);
  const onPhaseRef = useRef(onPhase);
  useEffect(() => {
    handlersRef.current = handlers;
    loadRef.current = load;
    onPhaseRef.current = onPhase;
  });

  useEffect(() => {
    const element = frame.current;
    if (!element) return;
    let cancelled = false;
    const update = (next: JrPhase) => {
      setPhase(next);
      onPhaseRef.current?.(next);
    };
    update('loading');
    const connection = connectJr(element, mode, locale, { onChanged: () => handlersRef.current?.onChanged?.(), onExit: () => handlersRef.current?.onExit?.() });
    (async () => {
      try {
        const [host, state] = await Promise.all([connection.ready, loadRef.current(() => cancelled)]);
        if (cancelled) return;
        if (hostRef) hostRef.current = host;
        host.init(state);
        update('ready');
      } catch {
        if (!cancelled) update('failed');
      }
    })();
    return () => {
      cancelled = true;
      if (hostRef) hostRef.current = null;
      connection.destroy();
    };
  }, [mode, locale, reloadKey, hostRef]);

  const size = fill
    ? { width: 'min(100cqw, calc(100cqh * 4 / 3))' }
    : mode === 'edit'
      ? { width: 'min(100%, 1000px, max(560px, calc((100dvh - 14rem) * 4 / 3)))' }
      : { width: 'min(100%, 640px)' };
  return (
    <div className={`relative mx-auto aspect-[4/3] max-w-full overflow-hidden rounded-[var(--radius-card)] border border-control bg-surface ${fill ? 'max-h-full' : ''}`} style={size}>
      {phase === 'loading' ? <div className="absolute inset-0 z-10 flex items-center justify-center bg-surface text-sm text-muted motion-safe:animate-pulse">{t('loading')}</div> : null}
      {/* Không cấp camera hay micro (`allow=""`); trình soạn cũng tắt thu âm và camera. */}
      <iframe
        key={`${mode}:${reloadKey}`}
        ref={frame}
        title={t('frameTitle')}
        src={jrUrl()}
        sandbox="allow-scripts"
        allow=""
        referrerPolicy="no-referrer"
        className="block size-full"
      />
    </div>
  );
}
