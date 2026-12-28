'use client';

import { useLocale, useTranslations } from 'next-intl';
import { useEffect, useRef, useState } from 'react';
import type { AppRuntime } from './interpreter';
import type { ComponentType } from './model';
import { localeTag } from '@/i18n/config';
import { cameraAvailable, createFrameReader, speechRecognitionCtor, type SpeechRecognitionLike } from './sensors';

const BUTTON = 'min-h-11 rounded-lg border border-control bg-surface px-3 text-sm font-medium hover:bg-raised';
const INPUT = 'min-h-11 w-full rounded-lg border border-control bg-white px-3 text-sm';

/**
 * Bảng cảm biến dưới khung chạy (K9a). Hai phần:
 * - Máy thật: nút "Bật cảm biến của máy" chỉ hiện khi phụ huynh đã bật (`allowed`); chưa bật thì báo em nhờ phụ huynh (PIN ở chế độ phụ huynh).
 * - Bảng giả lập: luôn có (không chạm vào cảm biến nào), để chạy thử trên máy tính hay khi chưa được phép. Mỗi thanh trượt đẩy một số đo vào bộ chạy như cảm biến thật.
 */
export function SensorPanel({
  types,
  runtime,
  allowed,
  deviceOn,
  needsGesture,
  onEnable,
  onSimSteps,
  message,
}: {
  types: ReadonlySet<ComponentType>;
  runtime: AppRuntime | null;
  allowed: boolean;
  deviceOn: boolean;
  needsGesture: boolean;
  onEnable: () => void;
  onSimSteps: (count: number) => void;
  /** Lý do cảm biến thật không chạy được (em từ chối quyền, vị trí không lấy được). */
  message: 'denied' | 'location' | null;
}) {
  const t = useTranslations('student.learn.appBuilder.sensor');
  const [accel, setAccel] = useState({ XAccel: 0, YAccel: 0, ZAccel: 9.8 });
  const [orient, setOrient] = useState({ Azimuth: 0, Pitch: 0, Roll: 0 });
  const [place, setPlace] = useState({ Latitude: '10.7769', Longitude: '106.7009' });

  const slider = (id: string, label: string, value: number, min: number, max: number, step: number, set: (n: number) => void) => (
    <label key={id} className="flex items-center gap-2 text-sm">
      <span className="w-20 shrink-0">{label}</span>
      <input type="range" min={min} max={max} step={step} value={value} onChange={(e) => set(Number(e.target.value))} className="min-h-11 flex-1" />
      <output className="w-12 shrink-0 text-right tabular-nums">{value}</output>
    </label>
  );

  return (
    <section aria-label={t('title')} className="mx-auto flex w-full max-w-[320px] flex-col gap-2 rounded-xl border border-control bg-white p-3">
      {allowed ? (
        deviceOn ? (
          <p className="text-sm text-muted" role="status">
            {t('deviceOn')}
          </p>
        ) : (
          <button type="button" onClick={onEnable} className={BUTTON}>
            {needsGesture ? t('enableAsk') : t('enable')}
          </button>
        )
      ) : (
        <p className="rounded-lg bg-raised p-2 text-sm" role="note">
          {t('locked')}
        </p>
      )}
      {message ? (
        <p role="alert" className="text-sm text-negative">
          {t(message === 'denied' ? 'permissionDenied' : 'locationFailed')}
        </p>
      ) : null}
      <details>
        <summary className="min-h-11 cursor-pointer py-2 text-sm font-medium">{t('simulator')}</summary>
        <div className="flex flex-col gap-2 pb-1">
          {types.has('AccelerometerSensor') ? (
            <fieldset className="flex flex-col gap-1">
              <legend className="text-sm font-semibold">{t('tilt')}</legend>
              {(['XAccel', 'YAccel', 'ZAccel'] as const).map((key) =>
                slider(key, key[0], accel[key], -20, 20, 0.5, (n) => {
                  const next = { ...accel, [key]: n };
                  setAccel(next);
                  runtime?.feedSensor('AccelerometerSensor', next);
                }),
              )}
            </fieldset>
          ) : null}
          {types.has('OrientationSensor') ? (
            <fieldset className="flex flex-col gap-1">
              <legend className="text-sm font-semibold">{t('compass')}</legend>
              {slider('Azimuth', t('azimuth'), orient.Azimuth, 0, 359, 1, (n) => update('Azimuth', n))}
              {slider('Pitch', t('pitch'), orient.Pitch, -180, 180, 1, (n) => update('Pitch', n))}
              {slider('Roll', t('roll'), orient.Roll, -90, 90, 1, (n) => update('Roll', n))}
            </fieldset>
          ) : null}
          {types.has('Pedometer') ? (
            <div className="flex flex-wrap gap-2">
              <button type="button" className={BUTTON} onClick={() => onSimSteps(1)}>
                {t('addStep')}
              </button>
              <button type="button" className={BUTTON} onClick={() => onSimSteps(10)}>
                {t('addTenSteps')}
              </button>
            </div>
          ) : null}
          {types.has('LocationSensor') ? (
            <fieldset className="flex flex-col gap-1">
              <legend className="text-sm font-semibold">{t('place')}</legend>
              <label className="flex items-center gap-2 text-sm">
                <span className="w-20 shrink-0">{t('latitude')}</span>
                <input inputMode="decimal" value={place.Latitude} onChange={(e) => setPlace({ ...place, Latitude: e.target.value })} className={INPUT} />
              </label>
              <label className="flex items-center gap-2 text-sm">
                <span className="w-20 shrink-0">{t('longitude')}</span>
                <input inputMode="decimal" value={place.Longitude} onChange={(e) => setPlace({ ...place, Longitude: e.target.value })} className={INPUT} />
              </label>
              <button
                type="button"
                className={BUTTON}
                onClick={() => {
                  const lat = Number(place.Latitude);
                  const lng = Number(place.Longitude);
                  if (Math.abs(lat) <= 90 && Math.abs(lng) <= 180) runtime?.feedSensor('LocationSensor', { Latitude: lat, Longitude: lng });
                }}
              >
                {t('setPlace')}
              </button>
            </fieldset>
          ) : null}
          {types.has('BarcodeScanner') || types.has('SpeechRecognizer') ? <p className="text-sm text-muted">{t('dialogHint')}</p> : null}
        </div>
      </details>
    </section>
  );

  function update(key: 'Azimuth' | 'Pitch' | 'Roll', n: number) {
    const next = { ...orient, [key]: n };
    setOrient(next);
    runtime?.feedSensor('OrientationSensor', next);
  }
}

/**
 * Quét mã (BarcodeScanner.DoScan): camera khi phụ huynh đã bật cảm biến (`BarcodeDetector` nếu có, không thì jsQR đọc mã QR: chạy cả iOS); nếu không (hay không có camera, hay em không cho) thì em gõ nội dung mã.
 * Hình từ camera chỉ nằm trong thẻ video của trình duyệt: không chụp, không lưu, không gửi đi; đóng hộp là tắt camera.
 */
export function ScanDialog({ allowed, onResult, onCancel }: { allowed: boolean; onResult: (text: string) => void; onCancel: () => void }) {
  const t = useTranslations('student.learn.appBuilder.sensor');
  const video = useRef<HTMLVideoElement>(null);
  const [camera, setCamera] = useState<'trying' | 'on' | 'off'>(() => (allowed && cameraAvailable() ? 'trying' : 'off'));
  const [text, setText] = useState('');

  useEffect(() => {
    if (camera === 'off') return;
    let stream: MediaStream | null = null;
    let timer = 0;
    let cancelled = false;
    (async () => {
      try {
        stream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: 'environment' }, audio: false });
        if (cancelled || !video.current) {
          stream.getTracks().forEach((track) => track.stop());
          return;
        }
        video.current.srcObject = stream;
        await video.current.play();
        if (cancelled) {
          stream.getTracks().forEach((track) => track.stop());
          return;
        }
        setCamera('on');
        const read = await createFrameReader();
        if (cancelled) return;
        let busy = false;
        timer = window.setInterval(async () => {
          if (!video.current || busy) return;
          busy = true;
          try {
            const found = await read(video.current);
            if (found && !cancelled) onResult(found.slice(0, 500));
          } catch {
            // Khung hình chưa sẵn sàng: thử lại ở nhịp sau.
          } finally {
            busy = false;
          }
        }, 400);
      } catch {
        // Đã xin được camera mà phát hình lỗi: tắt hẳn (đèn camera không được sáng khi chỉ còn ô gõ).
        stream?.getTracks().forEach((track) => track.stop());
        if (!cancelled) setCamera('off');
      }
    })();
    return () => {
      cancelled = true;
      window.clearInterval(timer);
      stream?.getTracks().forEach((track) => track.stop());
    };
    // onResult do cha tạo mới mỗi lần vẽ; camera chỉ cần mở một lần cho mỗi hộp.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  return (
    <div role="dialog" aria-modal="false" aria-label={t('scanTitle')} className="mx-auto flex w-full max-w-[320px] flex-col gap-3 rounded-xl border-2 border-ink bg-white p-4 shadow-lg">
      <p className="text-base font-semibold">{t('scanTitle')}</p>
      {camera !== 'off' ? <video ref={video} muted playsInline className="aspect-square w-full rounded-lg bg-black object-cover" /> : <p className="text-sm text-muted">{t('scanManual')}</p>}
      <label className="flex flex-col gap-1 text-sm">
        {t('scanTyped')}
        <input value={text} maxLength={500} onChange={(e) => setText(e.target.value)} className={INPUT} />
      </label>
      <div className="flex justify-end gap-2">
        <button type="button" className={BUTTON} onClick={onCancel}>
          {t('cancel')}
        </button>
        <button type="button" disabled={text.trim() === ''} className="min-h-11 rounded-lg bg-primary px-4 text-sm font-semibold text-white disabled:opacity-50" onClick={() => onResult(text.trim())}>
          {t('use')}
        </button>
      </div>
    </div>
  );
}

/**
 * Nghe một câu (SpeechRecognizer.GetText). Web Speech API gửi tiếng nói tới máy chủ của hãng trình duyệt: chỉ chạy khi `allowed` (phụ huynh đã bật). Nơi không có API hay chưa được
 * phép thì em gõ câu thay cho nói (cũng là cách thử trên máy tính).
 */
export function ListenDialog({ allowed, onResult, onCancel }: { allowed: boolean; onResult: (text: string) => void; onCancel: () => void }) {
  const t = useTranslations('student.learn.appBuilder.sensor');
  const locale = useLocale();
  const [state, setState] = useState<'idle' | 'listening' | 'failed'>('idle');
  const [text, setText] = useState('');
  const recognizer = useRef<SpeechRecognitionLike | null>(null);
  const canSpeak = allowed && speechRecognitionCtor() !== null;

  useEffect(() => () => recognizer.current?.abort(), []);

  const listen = () => {
    const Ctor = speechRecognitionCtor();
    if (!Ctor) return;
    const recognition = new Ctor();
    recognition.lang = localeTag(locale);
    recognition.interimResults = false;
    recognition.maxAlternatives = 1;
    recognition.onresult = (event) => {
      const heard = event.results[0]?.[0]?.transcript;
      if (heard) onResult(heard);
    };
    recognition.onerror = () => setState('failed');
    recognition.onend = () => setState((s) => (s === 'listening' ? 'idle' : s));
    recognizer.current = recognition;
    setState('listening');
    try {
      recognition.start();
    } catch {
      setState('failed');
    }
  };

  return (
    <div role="dialog" aria-modal="false" aria-label={t('listenTitle')} className="mx-auto flex w-full max-w-[320px] flex-col gap-3 rounded-xl border-2 border-ink bg-white p-4 shadow-lg">
      <p className="text-base font-semibold">{t('listenTitle')}</p>
      {canSpeak ? (
        <button type="button" onClick={listen} disabled={state === 'listening'} className="min-h-11 rounded-lg bg-primary px-4 text-sm font-semibold text-white disabled:opacity-60">
          {state === 'listening' ? t('listening') : t('speak')}
        </button>
      ) : (
        <p className="text-sm text-muted">{allowed ? t('listenManual') : t('listenLocked')}</p>
      )}
      {state === 'failed' ? (
        <p role="alert" className="text-sm text-negative">
          {t('listenFailed')}
        </p>
      ) : null}
      <label className="flex flex-col gap-1 text-sm">
        {t('listenTyped')}
        <input value={text} maxLength={500} onChange={(e) => setText(e.target.value)} className={INPUT} />
      </label>
      <div className="flex justify-end gap-2">
        <button type="button" className={BUTTON} onClick={onCancel}>
          {t('cancel')}
        </button>
        <button type="button" disabled={text.trim() === ''} className="min-h-11 rounded-lg bg-primary px-4 text-sm font-semibold text-white disabled:opacity-50" onClick={() => onResult(text.trim())}>
          {t('use')}
        </button>
      </div>
    </div>
  );
}
