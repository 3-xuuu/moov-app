'use client';

import { useTranslations } from 'next-intl';
import { useCallback, useEffect, useReducer, useRef, useState } from 'react';
import type { Asset } from './Designer';
import { AppRuntime } from './interpreter';
import { screenDesign, screenOf, type Project } from './model';
import { ScreenPreview } from './ScreenPreview';

/**
 * Chạy dự án (U20): dựng `AppRuntime` từ dự án, vẽ màn hình với trạng thái sống, nối bấm nút, gõ chữ, hẹn giờ, âm thanh và cảm biến lắc. Dự án hay `restartKey` đổi thì chạy lại
 * từ đầu (Screen1.Initialize). Hẹn giờ do MỘT đồng hồ 100 ms chung điều khiển và đọc `Enabled` và `Interval` hiện tại của từng Timer (khối đổi được chúng lúc chạy). Cảm biến lắc:
 * `devicemotion` (iOS phải xin quyền bằng một lần bấm), và nút "Lắc thử" cho máy không có cảm biến. Mọi thứ chỉ chạy trong trình duyệt của em; dự án không bao giờ lên server để chạy.
 */
export function RunnerView({ project, assets, restartKey = 0 }: { project: Project; assets: Asset[]; restartKey?: number }) {
  const t = useTranslations('student.learn.appBuilder');
  const [, rerender] = useReducer((n: number) => n + 1, 0);
  // Lỗi gắn với lần chạy sinh ra nó: chạy lại hay đổi dự án thì lỗi cũ không còn hiện (không cần setState lúc khởi động).
  const [failure, setFailure] = useState<{ project: Project; run: number; restart: number; message: string } | null>(null);
  const [runtime, setRuntime] = useState<AppRuntime | null>(null);
  const [run, setRun] = useState(0);
  const audio = useRef(new Map<string, HTMLAudioElement>());
  const urls = Object.fromEntries(assets.filter((asset) => asset.url).map((asset) => [asset.id, asset.url as string]));
  const [needsPermission, setNeedsPermission] = useState(false);
  const hasShake = project.design.components.some((component) => component.type === 'ShakeSensor');

  useEffect(() => {
    const sounds = audio.current;
    for (const element of sounds.values()) element.pause();
    sounds.clear();
    const instance = new AppRuntime(
      project,
      {
      onChange: () => rerender(),
      onError: (message) => setFailure({ project, run, restart: restartKey, message }),
      playSound: (id) => {
        const source = String(instance.get(id, 'Source'));
        const url = urls[source];
        if (!url) return;
        let element = sounds.get(id);
        if (!element || element.dataset.source !== source) {
          element = new Audio(url);
          element.dataset.source = source;
          sounds.set(id, element);
        }
        element.currentTime = 0;
        void element.play().catch(() => undefined);
      },
      stopSound: (id) => sounds.get(id)?.pause(),
      },
      new Set(assets.map((asset) => asset.id)),
    );
    setRuntime(instance);
    instance.start();

    // Đồng hồ chung cho các Timer.
    const last = new Map<string, number>();
    const clock = window.setInterval(() => {
      const now = Date.now();
      for (const component of project.design.components) {
        // Hẹn giờ chỉ chạy khi màn hình của nó đang hiện (như App Inventor: mỗi màn có thành phần riêng).
        if (component.type !== 'Timer') continue;
        if (screenOf(component) !== instance.screen) {
          last.delete(component.id); // màn khác đang hiện: quay lại thì đếm lại từ đầu, không tick bù ngay
          continue;
        }
        if (instance.get(component.id, 'Enabled') !== true) {
          last.delete(component.id);
          continue;
        }
        const at = last.get(component.id) ?? now;
        last.set(component.id, at);
        if (now - at >= Number(instance.get(component.id, 'Interval'))) {
          last.set(component.id, now);
          instance.fire(component.id, 'Tick');
        }
      }
    }, 100);

    // Cảm biến lắc.
    let cooldown = 0;
    const onMotion = (event: DeviceMotionEvent) => {
      const a = event.accelerationIncludingGravity;
      if (!a) return;
      const strength = Math.hypot(a.x ?? 0, a.y ?? 0, a.z ?? 0);
      if (strength > 24 && Date.now() - cooldown > 1000) {
        cooldown = Date.now();
        for (const component of project.design.components) if (component.type === 'ShakeSensor' && screenOf(component) === instance.screen && instance.get(component.id, 'Enabled') === true) instance.fire(component.id, 'Shaking');
      }
    };
    window.addEventListener('devicemotion', onMotion);
    const motion = typeof DeviceMotionEvent !== 'undefined' ? (DeviceMotionEvent as unknown as { requestPermission?: () => Promise<string> }) : null;
    setNeedsPermission(typeof motion?.requestPermission === 'function');

    return () => {
      instance.stop();
      window.clearInterval(clock);
      window.removeEventListener('devicemotion', onMotion);
      for (const element of sounds.values()) element.pause();
    };
    // `urls` đổi theo `assets` mỗi lần render nhưng dự án mới là thứ khởi động lại bộ chạy.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [project, restartKey, run]);

  const enableMotion = useCallback(async () => {
    const motion = DeviceMotionEvent as unknown as { requestPermission?: () => Promise<string> };
    try {
      if ((await motion.requestPermission?.()) === 'granted') setNeedsPermission(false);
    } catch {
      // Em từ chối hay trình duyệt không cho: nút "Lắc thử" vẫn dùng được.
    }
  }, []);

  const current = runtime;
  const error = failure && failure.project === project && failure.run === run && failure.restart === restartKey ? failure.message : null;
  return (
    <div className="flex flex-col gap-3">
      {error ? (
        <p role="alert" className="rounded-lg border border-negative bg-white p-3 text-sm text-negative">
          {error}
        </p>
      ) : null}
      <ScreenPreview
        design={screenDesign(project.design, current?.screen ?? 'Screen1')}
        screen={current?.screen}
        propsOf={(component) => current?.props.get(component.id) ?? component.props}
        assets={urls}
        onClick={(id) => current?.fire(id, 'Click')}
        onType={(id, text) => current?.typeInto(id, text)}
      />
      <div className="flex flex-wrap justify-center gap-2">
        <button type="button" onClick={() => setRun((n) => n + 1)} className="min-h-10 rounded-lg border border-control bg-surface px-3 text-sm font-medium hover:bg-raised">
          {t('restart')}
        </button>
        {hasShake ? (
          <button type="button" onClick={() => project.design.components.filter((c) => c.type === 'ShakeSensor' && screenOf(c) === current?.screen && current?.get(c.id, 'Enabled') === true).forEach((c) => current?.fire(c.id, 'Shaking'))} className="min-h-10 rounded-lg border border-control bg-surface px-3 text-sm font-medium hover:bg-raised">
            {t('shakeTest')}
          </button>
        ) : null}
        {hasShake && needsPermission ? (
          <button type="button" onClick={() => void enableMotion()} className="min-h-10 rounded-lg border border-control bg-surface px-3 text-sm font-medium hover:bg-raised">
            {t('enableMotion')}
          </button>
        ) : null}
      </div>
    </div>
  );
}
