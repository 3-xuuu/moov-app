'use client';

import { useSyncExternalStore } from 'react';

/**
 * Trạng thái PWA dùng chung cho các màn học sinh: mạng, gợi ý cài app (Android `beforeinstallprompt`), app đã cài, bản mới
 * của service worker. Giữ ở module (không phải React state) vì sự kiện có thể tới trước khi màn cần nó mount: Chrome bắn
 * `beforeinstallprompt` một lần lúc tải trang, còn gợi ý cài chỉ hiện sau khi kích hoạt mã (AGENTS.md, mục PWA).
 */
type InstallEvent = Event & { prompt: () => Promise<void>; userChoice: Promise<{ outcome: string }> };

let installEvent: InstallEvent | null = null;
let waitingWorker: ServiceWorker | null = null;
/** Chính tab này đã bấm "Tải lại": chỉ khi đó `controllerchange` mới tải lại trang (`PwaRuntime`). */
let updateRequested = false;
export const isUpdateRequested = () => updateRequested;
const listeners = new Set<() => void>();
const notify = () => listeners.forEach((listener) => listener());
const subscribe = (listener: () => void) => {
  listeners.add(listener);
  return () => listeners.delete(listener);
};

const isInstallEvent = (event: Event): event is InstallEvent => 'prompt' in event && 'userChoice' in event;

/** Gắn một lần ở `PwaRuntime`. */
export function capturePwaEvents(): () => void {
  const onPrompt = (event: Event) => {
    if (!isInstallEvent(event)) return;
    event.preventDefault();
    installEvent = event;
    notify();
  };
  const onInstalled = () => {
    installEvent = null;
    notify();
  };
  window.addEventListener('beforeinstallprompt', onPrompt);
  window.addEventListener('appinstalled', onInstalled);
  return () => {
    window.removeEventListener('beforeinstallprompt', onPrompt);
    window.removeEventListener('appinstalled', onInstalled);
  };
}

export function setWaitingWorker(worker: ServiceWorker | null) {
  waitingWorker = worker;
  notify();
}

/** Có bản mới đang chờ: bấm "Tải lại" thì bản mới nhận quyền rồi trang tải lại (`controllerchange` ở `PwaRuntime`). */
export function useUpdateReady(): (() => void) | null {
  const worker = useSyncExternalStore(subscribe, () => waitingWorker, () => null);
  return worker
    ? () => {
        updateRequested = true;
        worker.postMessage('SKIP_WAITING');
      }
    : null;
}

/** Android, Chrome: có thể mở hộp cài app. null nếu trình duyệt không hỗ trợ hoặc app đã cài. */
export function useInstallPrompt(): (() => Promise<void>) | null {
  const event = useSyncExternalStore(subscribe, () => installEvent, () => null);
  if (!event) return null;
  return async () => {
    await event.prompt();
    await event.userChoice;
    installEvent = null;
    notify();
  };
}

const noop = () => () => {};
const isStandalone = () =>
  // Safari iOS báo app đã cài qua `navigator.standalone` (không có trong type chuẩn).
  window.matchMedia('(display-mode: standalone)').matches || Reflect.get(navigator, 'standalone') === true;
const isIos = () => /iPad|iPhone|iPod/.test(navigator.userAgent) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);

// Điện thoại hoặc máy tính bảng (con trỏ là ngón tay): chỉ nơi này mới có "Thêm vào màn hình chính".
const isTouch = () => window.matchMedia('(pointer: coarse)').matches;

/** Thiết bị và cách mở app, null lúc render ở server (không đọc `navigator` khi render, AGENTS.md mục Hydration). */
export function useDevice(): { ios: boolean; standalone: boolean; touch: boolean } | null {
  const ios = useSyncExternalStore(noop, isIos, () => null);
  const standalone = useSyncExternalStore(noop, isStandalone, () => null);
  const touch = useSyncExternalStore(noop, isTouch, () => null);
  return ios === null || standalone === null || touch === null ? null : { ios, standalone, touch };
}

const onlineSubscribe = (listener: () => void) => {
  window.addEventListener('online', listener);
  window.addEventListener('offline', listener);
  return () => {
    window.removeEventListener('online', listener);
    window.removeEventListener('offline', listener);
  };
};

/** Có mạng không (theo trình duyệt). Lúc render ở server coi là có. */
export function useOnline(): boolean {
  return useSyncExternalStore(onlineSubscribe, () => navigator.onLine, () => true);
}
