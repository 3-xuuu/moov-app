'use client';

import { useCallback, useEffect, useState } from 'react';
import { currentSubscription, disablePush, enablePush, fetchPushConfig, isIos, isStandalone, ownsSubscription, pushSupported, sameKey } from './pushClient';

/**
 * Trạng thái nút "Bật thông báo" (U18). `hidden`: nền tảng chưa bật web push hoặc trình duyệt không hỗ trợ (không hiện gì). `ios-install`: iPhone chưa cài app ra màn
 * hình chính (iOS chỉ nhận thông báo đẩy ở app đã cài). `denied`: em đã chặn thông báo ở trình duyệt (chỉ bật lại được trong cài đặt của trình duyệt).
 */
export type PushState = 'loading' | 'hidden' | 'ios-install' | 'denied' | 'off' | 'on' | 'busy';

export function usePush(): { state: PushState; failed: boolean; enable: () => void; disable: () => void } {
  const [state, setState] = useState<PushState>('loading');
  const [publicKey, setPublicKey] = useState<string | null>(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    let cancelled = false;
    void (async () => {
      const next = await (async (): Promise<PushState> => {
        const ios = isIos() && !isStandalone();
        if (!ios && !pushSupported()) return 'hidden';
        try {
          // Hỏi nền tảng trước: chưa bật web push thì không hiện gì, kể cả lời nhắc cài app trên iPhone.
          const config = await fetchPushConfig();
          if (!config.enabled || !config.publicKey) return 'hidden';
          if (!cancelled) setPublicKey(config.publicKey);
          if (ios) return 'ios-install';
          if (Notification.permission === 'denied') return 'denied';
          const sub = await currentSubscription();
          if (!sub) return 'off';
          // Đăng ký còn trong trình duyệt nhưng khoá VAPID đã đổi, hoặc là của em khác dùng chung máy (phiên của em đó hết hạn mà chưa đăng xuất): huỷ ở trình duyệt, để thông
          // báo của em kia không hiện trong phiên của em này. Em này tự bấm Bật nếu muốn.
          if (!sameKey(sub, config.publicKey) || !(await ownsSubscription(sub.endpoint))) {
            await sub.unsubscribe().catch(() => false);
            return 'off';
          }
          return 'on';
        } catch {
          return 'hidden';
        }
      })();
      if (!cancelled) setState(next);
    })();
    return () => {
      cancelled = true;
    };
  }, []);

  const enable = useCallback(() => {
    if (!publicKey) return;
    setFailed(false);
    setState('busy');
    void enablePush(publicKey).then((result) => {
      setState(result === 'on' ? 'on' : result === 'denied' ? 'denied' : 'off');
      setFailed(result === 'failed');
    });
  }, [publicKey]);

  const disable = useCallback(() => {
    setFailed(false);
    setState('busy');
    void disablePush().then(() => setState('off'));
  }, []);

  return { state, failed, enable, disable };
}
