'use client';

import { useLocale, useTranslations } from 'next-intl';
import { useCallback, useEffect, useReducer, useRef, useState } from 'react';
import type { Asset } from './Designer';
import { proxyErrorCode } from './aiProxy';
import { AppRuntime } from './interpreter';
import { SPRITES, SENSOR_TYPES, screenDesign, screenOf, type ComponentType, type Project } from './model';
import { ScreenPreview } from './ScreenPreview';
import { ListenDialog, ScanDialog, SensorPanel } from './SensorPanel';
import { attachDevice, needsMotionPermission, requestMotionPermission } from './sensors';
import { localeTag } from '@/i18n/config';
import { TinyDb, localBackend } from './tinyDb';

/**
 * Chạy dự án (U20): dựng `AppRuntime` từ dự án, vẽ màn hình với trạng thái sống, nối bấm nút, gõ chữ, hẹn giờ, âm thanh và cảm biến lắc. Dự án hay `restartKey` đổi thì chạy lại
 * từ đầu (Screen1.Initialize). Hẹn giờ do MỘT đồng hồ 100 ms chung điều khiển và đọc `Enabled` và `Interval` hiện tại của từng Timer (khối đổi được chúng lúc chạy). Cảm biến lắc:
 * `devicemotion` (iOS phải xin quyền bằng một lần bấm), và nút "Lắc thử" cho máy không có cảm biến. Notifier hiện hộp thoại ngay trong khung chạy (không dùng `alert` của trình duyệt: nó chặn luồng);
 * TextToSpeech dùng Web Speech API (giọng theo ngôn ngữ giao diện), máy không hỗ trợ thì báo lỗi dễ hiểu. Mọi thứ chỉ chạy trong trình duyệt của em; dự án không bao giờ lên server để chạy.
 */
/** Hộp thoại chờ tối đa (Timer gọi báo mỗi giây không làm hàng đợi phình ra). */
const MAX_DIALOGS = 5;
let dialogSeq = 0;

/**
 * `storage`: ngăn TinyDB trong `localStorage` (xem `tinyDb.ts`); không có thì dữ liệu chỉ nằm trong bộ nhớ của lần chạy này (Studio).
 * `sensorsAllowed`: phụ huynh đã bật cảm biến cho em (K9a): máy thật (gia tốc, hướng, vị trí, camera quét mã, giọng nói) chỉ chạy khi true; bảng giả lập thì luôn dùng được.
 * Mặc định FALSE (an toàn): chỉ Studio của giáo viên (người soạn), phiên của chính em (công tắc phụ huynh) và app đã xuất bản (công tắc HIỆN TẠI của phụ huynh chủ app, api trả ở `sensors`) truyền true.
 * Trưng bày, dự án tự do, link chạy thử cho phụ huynh chỉ có bảng giả lập.
 * `translate` (K9): hàm dịch của khối `Translator` (gọi api `/api/student/stage/translate`). Chỉ truyền ở nơi có phiên đăng nhập của chính em (làm bài, chạy thử trên máy kia); Studio, trưng bày, link
 * chạy thử và app công khai không truyền nên `Translator.Translate` báo "chưa dùng được ở đây".
 */
export function RunnerView({ project, assets, restartKey = 0, storage, sensorsAllowed = false, translate, fill = false }: {
  project: Project;
  assets: Asset[];
  restartKey?: number;
  storage?: string;
  sensorsAllowed?: boolean;
  translate?: (text: string, language: string) => Promise<string>;
  /** App đã cài (trang app của em ở chế độ standalone): màn hình tràn khung nhìn, hộp thoại nổi ở đáy, không nút Chạy lại. */
  fill?: boolean;
}) {
  const t = useTranslations('student.learn.appBuilder');
  const locale = useLocale();
  const [, rerender] = useReducer((n: number) => n + 1, 0);
  // Lỗi gắn với lần chạy sinh ra nó: chạy lại hay đổi dự án thì lỗi cũ không còn hiện (không cần setState lúc khởi động).
  const [failure, setFailure] = useState<{ project: Project; run: number; restart: number; message: string } | null>(null);
  const [runtime, setRuntime] = useState<AppRuntime | null>(null);
  /** Hàng đợi hộp thoại của Notifier (hiện cái đầu), gắn với bộ chạy sinh ra chúng: chạy lại thì hộp cũ bị bỏ. Gọi liên tiếp không làm mất hộp đang chờ; quá {@link MAX_DIALOGS} thì bỏ bớt. `choose` có hai nút và gọi lại `AfterChoosing`. */
  type Dialog = { id: number; runtime: AppRuntime; component: string | null; message: string; options: string[] };
  const [dialogs, setDialogs] = useState<Dialog[]>([]);
  const [run, setRun] = useState(0);
  const audio = useRef(new Map<string, HTMLAudioElement>());
  const urls = Object.fromEntries(assets.filter((asset) => asset.url).map((asset) => [asset.id, asset.url as string]));
  const [needsPermission, setNeedsPermission] = useState(false);
  const hasShake = project.design.components.some((component) => component.type === 'ShakeSensor');
  const sensorTypes = new Set<ComponentType>(project.design.components.map((component) => component.type).filter((type) => SENSOR_TYPES.includes(type)));
  const usesSensors = sensorTypes.size > 0;
  // Cảm biến (K9a): bước đang đếm và số bước (theo lần chạy), hộp quét mã hay nghe giọng đang mở.
  const pedometer = useRef({ on: false, steps: 0 });
  const [deviceOn, setDeviceOn] = useState(false);
  const [deviceMessage, setDeviceMessage] = useState<'denied' | 'location' | null>(null);
  const [ask, setAsk] = useState<{ runtime: AppRuntime; component: string; kind: 'scan' | 'listen' } | null>(null);

  useEffect(() => {
    const sounds = audio.current;
    // Lời gọi dịch đang bay khi bộ chạy này bị thay: kết quả của nó không được chạy trong bộ chạy mới.
    let disposed = false;
    const enqueue = (dialog: Omit<Dialog, 'id'>) =>
      setDialogs((queue) => {
        const mine = queue.filter((d) => d.runtime === dialog.runtime);
        return mine.length >= MAX_DIALOGS ? mine : [...mine, { ...dialog, id: ++dialogSeq }];
      });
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
      showAlert: (message) => enqueue({ runtime: instance, component: null, message, options: [t('dialogOk')] }),
      showChoose: (component, message, first, second) => enqueue({ runtime: instance, component, message, options: [first, second] }),
      speak: (text) => {
        const synth = typeof window !== 'undefined' ? window.speechSynthesis : undefined;
        if (!synth || typeof SpeechSynthesisUtterance === 'undefined') {
          setFailure({ project, run, restart: restartKey, message: t('speechUnsupported') });
          return;
        }
        // Chỉ ngắt khi đang đọc dở: gọi `speak` ngay sau `cancel` làm Chrome bỏ câu mới.
        if (synth.speaking || synth.pending) synth.cancel();
        const utterance = new SpeechSynthesisUtterance(text);
        utterance.lang = localeTag(locale);
        synth.speak(utterance);
      },
      stopSpeaking: () => window.speechSynthesis?.cancel(),
      translate: (component, text, language) => {
        if (!translate) {
          setFailure({ project, run, restart: restartKey, message: t('translate.error.HERE') });
          return;
        }
        translate(text, language).then(
          (result) => {
            // Chạy lại hay đổi dự án trong lúc chờ thì kết quả cũ bị bỏ (bộ chạy mới là một `instance` khác).
            if (!disposed) instance.deliverText(component, result);
          },
          (error: unknown) => {
            if (disposed) return;
            const code = proxyErrorCode(error);
            setFailure({ project, run, restart: restartKey, message: t.has(`translate.error.${code}`) ? t(`translate.error.${code}`) : t('translate.error.UNKNOWN') });
          },
        );
      },
      data: storage ? new TinyDb(localBackend(storage)) : undefined,
      sensors: {
        pedometer: (action) => {
          pedometer.current.on = action === 'start' ? true : action === 'stop' ? false : pedometer.current.on;
          if (action === 'reset') pedometer.current.steps = 0;
        },
        scan: (component) => setAsk({ runtime: instance, component, kind: 'scan' }),
        listen: (component) => setAsk({ runtime: instance, component, kind: 'listen' }),
      },
      },
      new Set(assets.map((asset) => asset.id)),
    );
    setRuntime(instance);
    pedometer.current = { on: false, steps: 0 };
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

    // Nhân vật trên khung vẽ: di chuyển theo từng khung hình của trình duyệt (chỉ khi dự án có nhân vật).
    let frame = 0;
    if (project.design.components.some((component) => SPRITES.includes(component.type))) {
      let last = performance.now();
      const tick = (now: number) => {
        instance.advance(now - last);
        last = now;
        frame = window.requestAnimationFrame(tick);
      };
      frame = window.requestAnimationFrame(tick);
    }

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
      disposed = true;
      instance.stop();
      window.clearInterval(clock);
      window.cancelAnimationFrame(frame);
      window.removeEventListener('devicemotion', onMotion);
      for (const element of sounds.values()) element.pause();
      if (typeof window !== 'undefined') window.speechSynthesis?.cancel();
    };
    // `urls` đổi theo `assets` mỗi lần render nhưng dự án mới là thứ khởi động lại bộ chạy.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [project, restartKey, run, storage]);

  const addSteps = useCallback((count: number) => {
    // Bước giả lập hay thật đều chỉ tính khi Pedometer.Start đã gọi (như máy đếm bước thật).
    if (!pedometer.current.on) return;
    pedometer.current.steps += count;
    runtime?.feedSensor('Pedometer', { SimpleSteps: pedometer.current.steps });
  }, [runtime]);

  // Cảm biến thật: chỉ khi phụ huynh đã bật VÀ em bấm "Bật cảm biến của máy" (iOS cần cú bấm để xin quyền).
  useEffect(() => {
    if (!deviceOn || !sensorsAllowed || !runtime || !usesSensors) return;
    return attachDevice(
      {
        acceleration: (reading) => runtime.feedSensor('AccelerometerSensor', reading),
        orientation: (reading) => runtime.feedSensor('OrientationSensor', reading),
        steps: () => addSteps(1),
        location: (reading) => runtime.feedSensor('LocationSensor', reading),
        locationFailed: () => setDeviceMessage('location'),
      },
      { motion: sensorTypes.has('AccelerometerSensor'), orientation: sensorTypes.has('OrientationSensor'), location: sensorTypes.has('LocationSensor') },
      () => pedometer.current.on,
    );
    // `sensorTypes` dựng lại mỗi lần vẽ nhưng chỉ đổi khi dự án đổi (khi đó `runtime` cũng đổi).
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [deviceOn, sensorsAllowed, runtime, usesSensors, addSteps]);

  const enableDevice = useCallback(async () => {
    setDeviceMessage(null);
    if (!needsMotionPermission() || (await requestMotionPermission())) setDeviceOn(true);
    else setDeviceMessage('denied');
  }, []);

  const enableMotion = useCallback(async () => {
    const motion = DeviceMotionEvent as unknown as { requestPermission?: () => Promise<string> };
    try {
      if ((await motion.requestPermission?.()) === 'granted') setNeedsPermission(false);
    } catch {
      // Em từ chối hay trình duyệt không cho: nút "Lắc thử" vẫn dùng được.
    }
  }, []);

  const current = runtime;
  const dialog = dialogs.find((d) => d.runtime === current) ?? null;
  const asking = ask && ask.runtime === current ? ask : null;
  const error = failure && failure.project === project && failure.run === run && failure.restart === restartKey ? failure.message : null;
  return (
    <div className={fill ? 'flex min-h-dvh flex-1 flex-col' : 'flex flex-col gap-3'}>
      <Overlay fill={fill}>
        {error ? (
          <p role="alert" className="rounded-lg border border-negative bg-white p-3 text-sm text-negative shadow-lg">
            {error}
          </p>
        ) : null}
      </Overlay>
      <ScreenPreview
        design={screenDesign(project.design, current?.screen ?? 'Screen1')}
        screen={current?.screen}
        propsOf={(component) => current?.props.get(component.id) ?? component.props}
        assets={urls}
        onClick={(id) => current?.fire(id, 'Click')}
        onType={(id, text) => current?.typeInto(id, text)}
        onSlide={(id, value) => current?.slide(id, value)}
        onToggle={(id, checked) => current?.toggle(id, checked)}
        shapesOf={(id) => current?.shapes.get(id) ?? []}
        onCanvasPointer={(id, kind, x, y) => current?.pointer(id, kind, x, y)}
        fill={fill}
      />
      <Overlay fill={fill}>
      {dialog ? (
        <div key={dialog.id} role="alertdialog" aria-modal="false" aria-label={dialog.message} className="mx-auto flex w-full max-w-[320px] flex-col gap-3 rounded-xl border-2 border-ink bg-white p-4 shadow-lg">
          <p className="break-words whitespace-pre-wrap text-base">{dialog.message}</p>
          <div className="flex flex-wrap justify-end gap-2">
            {dialog.options.map((raw, index) => {
              // Khối mới kéo ra chưa gõ chữ nút: hiện "Lựa chọn n" để em phân biệt được hai nút và `Choice` không rỗng.
              const option = raw.trim() === '' && dialog.options.length > 1 ? t('dialogOption', { n: index + 1 }) : raw;
              return (
                <button
                  key={index}
                  type="button"
                  autoFocus={index === 0}
                  onClick={() => {
                    setDialogs((queue) => queue.filter((d) => d !== dialog));
                    if (dialog.component) current?.choose(dialog.component, option);
                  }}
                  className="min-h-11 rounded-lg bg-primary px-4 text-sm font-semibold text-white"
                >
                  {option}
                </button>
              );
            })}
          </div>
        </div>
      ) : null}
      {asking?.kind === 'scan' ? (
        <ScanDialog
          allowed={sensorsAllowed}
          onCancel={() => setAsk(null)}
          onResult={(text) => {
            setAsk(null);
            current?.deliverText(asking.component, text);
          }}
        />
      ) : null}
      {asking?.kind === 'listen' ? (
        <ListenDialog
          allowed={sensorsAllowed}
          onCancel={() => setAsk(null)}
          onResult={(text) => {
            setAsk(null);
            current?.deliverText(asking.component, text);
          }}
        />
      ) : null}
      </Overlay>
      {usesSensors ? <SensorPanel types={sensorTypes} runtime={current} allowed={sensorsAllowed} deviceOn={deviceOn} needsGesture={needsMotionPermission()} onEnable={() => void enableDevice()} onSimSteps={addSteps} message={deviceMessage} /> : null}
      {fill && !hasShake ? null : (
      <div className={fill ? 'flex flex-wrap justify-center gap-2 p-3 pb-[max(0.75rem,env(safe-area-inset-bottom))]' : 'flex flex-wrap justify-center gap-2'}>
        {fill ? null : (
          <button type="button" onClick={() => setRun((n) => n + 1)} className="min-h-11 rounded-lg border border-control bg-surface px-3 text-sm font-medium hover:bg-raised">
            {t('restart')}
          </button>
        )}
        {hasShake ? (
          <button type="button" onClick={() => project.design.components.filter((c) => c.type === 'ShakeSensor' && screenOf(c) === current?.screen && current?.get(c.id, 'Enabled') === true).forEach((c) => current?.fire(c.id, 'Shaking'))} className="min-h-11 rounded-lg border border-control bg-surface px-3 text-sm font-medium hover:bg-raised">
            {t('shakeTest')}
          </button>
        ) : null}
        {hasShake && needsPermission ? (
          <button type="button" onClick={() => void enableMotion()} className="min-h-11 rounded-lg border border-control bg-surface px-3 text-sm font-medium hover:bg-raised">
            {t('enableMotion')}
          </button>
        ) : null}
      </div>
      )}
    </div>
  );
}

/** Ở app đã cài, hộp thoại và lỗi nổi ở đáy khung nhìn: màn hình chiếm trọn khung nên nếu để dưới màn thì nằm ngoài tầm nhìn. */
function Overlay({ fill, children }: { fill: boolean; children: React.ReactNode }) {
  return fill ? <div className="fixed inset-x-3 bottom-[max(0.75rem,env(safe-area-inset-bottom))] z-50 flex flex-col gap-3">{children}</div> : <>{children}</>;
}
