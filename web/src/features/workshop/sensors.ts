/**
 * Cảm biến của máy cho Xưởng App (K9a, Nhóm 11). Mọi thứ chạy ở trình duyệt của em: số đo, giọng nói và vị trí KHÔNG gửi về server (giọng nói đi tới máy chủ của hãng
 * trình duyệt khi dùng Web Speech API, chính sách riêng tư phải ghi điều này). Phụ huynh phải bật cảm biến (cài đặt `sensorsEnabled`) thì máy thật mới được dùng; bảng giả lập thì
 * luôn dùng được vì không chạm vào cảm biến nào.
 *
 * Phần tính THUẦN (`StepDetector`, `orientationOf`, `accelerationOf`) tách khỏi trình duyệt để test không cần máy thật.
 */
import type { SensorReading } from './interpreter';

/** Gia tốc trọng trường (m/s²). */
const GRAVITY = 9.81;

/**
 * Đếm bước từ độ lớn gia tốc (gồm trọng lực): một bước là lúc độ lớn VƯỢT ngưỡng đi lên, cách bước trước ít nhất {@link StepDetector.MIN_GAP_MS}.
 * Đơn giản có chủ ý (App Inventor cũng chỉ đếm gần đúng): lắc tay mạnh cũng bị đếm, em biết nên không phải lỗi.
 */
export class StepDetector {
  static readonly THRESHOLD = GRAVITY + 2.2;
  static readonly MIN_GAP_MS = 350;
  private above = false;
  private lastAt = -Infinity;

  /** @returns true khi mẫu này là một bước mới */
  feed(magnitude: number, nowMs: number): boolean {
    if (!Number.isFinite(magnitude)) return false;
    if (magnitude > StepDetector.THRESHOLD) {
      const wasAbove = this.above;
      this.above = true;
      if (!wasAbove && nowMs - this.lastAt >= StepDetector.MIN_GAP_MS) {
        this.lastAt = nowMs;
        return true;
      }
      return false;
    }
    // Rơi xuống dưới ngưỡng trừ một khoảng nhỏ (độ trễ) mới tính là kết thúc nhịp, để số đo dao động quanh ngưỡng không đếm nhiều lần.
    if (magnitude < StepDetector.THRESHOLD - 1) this.above = false;
    return false;
  }

  reset() {
    this.above = false;
    this.lastAt = -Infinity;
  }
}

/**
 * Hướng máy từ `deviceorientation`: `beta` là nghiêng trước sau (Pitch), `gamma` là nghiêng trái phải (Roll). Phương hướng (Azimuth, 0 là bắc, theo chiều kim đồng hồ):
 * iOS có `webkitCompassHeading` (đã là la bàn); Android chỉ có `alpha` quay NGƯỢC chiều kim đồng hồ nên đảo lại. Thiếu số liệu thì null (máy không có cảm biến).
 */
export function orientationOf(event: { alpha: number | null; beta: number | null; gamma: number | null; webkitCompassHeading?: number }): SensorReading | null {
  if (event.beta === null || event.gamma === null) return null;
  const compass = typeof event.webkitCompassHeading === 'number' ? event.webkitCompassHeading : event.alpha === null ? 0 : 360 - event.alpha;
  return { Azimuth: ((compass % 360) + 360) % 360, Pitch: event.beta, Roll: event.gamma };
}

/**
 * Gia tốc theo quy ước Android (x sang phải, y lên trên, z ra khỏi màn hình; nằm phẳng thì z gần +9,8). iOS báo NGƯỢC dấu so với Android nên đảo lại, để một dự án
 * chạy giống nhau trên mọi máy. Thiếu số liệu thì null.
 */
export function accelerationOf(a: { x: number | null; y: number | null; z: number | null } | null | undefined, ios: boolean): SensorReading | null {
  if (!a || a.x === null || a.y === null || a.z === null) return null;
  const sign = ios ? -1 : 1;
  return { XAccel: sign * a.x, YAccel: sign * a.y, ZAccel: sign * a.z };
}

export const isIos = (): boolean => typeof navigator !== 'undefined' && /iPad|iPhone|iPod/.test(navigator.userAgent);

/** Cảm biến có hỏi quyền bằng một lần bấm không (iOS 13+): phải gọi trong lúc xử lý cú bấm của em. */
export function needsMotionPermission(): boolean {
  if (typeof DeviceMotionEvent === 'undefined') return false;
  return typeof (DeviceMotionEvent as unknown as { requestPermission?: unknown }).requestPermission === 'function';
}

export async function requestMotionPermission(): Promise<boolean> {
  const targets = [DeviceMotionEvent, typeof DeviceOrientationEvent === 'undefined' ? undefined : DeviceOrientationEvent] as ({ requestPermission?: () => Promise<string> } | undefined)[];
  // Cả hai lời xin được GỌI ĐỒNG THỜI trong lúc xử lý cú bấm (iOS chỉ cho xin quyền trong cử chỉ của người dùng: gọi lời thứ hai sau khi đợi lời thứ nhất là bị từ chối).
  const asked = targets.map((target) => {
    try {
      return target?.requestPermission ? target.requestPermission() : Promise.resolve('granted');
    } catch {
      return Promise.resolve('denied');
    }
  });
  const results = await Promise.allSettled(asked);
  return results.every((result) => result.status === 'fulfilled' && result.value === 'granted');
}

/** Tần suất báo tối đa mỗi cảm biến (ms): cảm biến thật báo 60 lần mỗi giây, khối của em không cần nhiều thế. */
export const MIN_INTERVAL_MS = 100;

export type DeviceHandlers = {
  acceleration: (reading: SensorReading) => void;
  orientation: (reading: SensorReading) => void;
  steps: () => void;
  location: (reading: SensorReading) => void;
  /** Vị trí không lấy được (em hay máy từ chối, hết thời gian): để màn báo cho em thay vì im lặng ra số 0. */
  locationFailed: () => void;
};

/**
 * Nối cảm biến thật của máy (gia tốc, hướng, vị trí) với các hàm nhận số đo; trả hàm gỡ. Chỉ gọi sau khi phụ huynh đã bật VÀ em bấm "Bật cảm biến của máy".
 * `wants` cho biết dự án dùng cảm biến nào để khỏi nghe thứ không cần (vị trí hỏi quyền riêng của trình duyệt, chỉ hỏi khi dự án có LocationSensor).
 */
export function attachDevice(handlers: DeviceHandlers, wants: { motion: boolean; orientation: boolean; location: boolean }, pedometerOn: () => boolean): () => void {
  const detector = new StepDetector();
  let lastMotion = 0;
  let lastOrientation = 0;
  const ios = isIos();
  const onMotion = (event: DeviceMotionEvent) => {
    const now = Date.now();
    const a = event.accelerationIncludingGravity;
    if (pedometerOn() && a && detector.feed(Math.hypot(a.x ?? 0, a.y ?? 0, a.z ?? 0), now)) handlers.steps();
    if (!wants.motion || now - lastMotion < MIN_INTERVAL_MS) return;
    const reading = accelerationOf(a, ios);
    if (reading) {
      lastMotion = now;
      handlers.acceleration(reading);
    }
  };
  const onOrientation = (event: DeviceOrientationEvent) => {
    const now = Date.now();
    if (now - lastOrientation < MIN_INTERVAL_MS) return;
    const reading = orientationOf(event as DeviceOrientationEvent & { webkitCompassHeading?: number });
    if (reading) {
      lastOrientation = now;
      handlers.orientation(reading);
    }
  };
  window.addEventListener('devicemotion', onMotion);
  if (wants.orientation) window.addEventListener('deviceorientation', onOrientation);
  let watch: number | null = null;
  if (wants.location && typeof navigator !== 'undefined' && navigator.geolocation) {
    watch = navigator.geolocation.watchPosition(
      (position) => handlers.location({ Latitude: position.coords.latitude, Longitude: position.coords.longitude }),
      () => handlers.locationFailed(),
      { maximumAge: 5000, timeout: 15000 },
    );
  }
  return () => {
    window.removeEventListener('devicemotion', onMotion);
    window.removeEventListener('deviceorientation', onOrientation);
    if (watch !== null) navigator.geolocation.clearWatch(watch);
  };
}

/** Trình duyệt có nhận giọng nói không (Chrome, Android; Safari hạn chế). */
export function speechRecognitionCtor(): (new () => SpeechRecognitionLike) | null {
  if (typeof window === 'undefined') return null;
  const w = window as unknown as { SpeechRecognition?: new () => SpeechRecognitionLike; webkitSpeechRecognition?: new () => SpeechRecognitionLike };
  return w.SpeechRecognition ?? w.webkitSpeechRecognition ?? null;
}

/** Phần của Web Speech API mà app dùng (kiểu của TypeScript chưa có sẵn). */
export type SpeechRecognitionLike = {
  lang: string;
  interimResults: boolean;
  maxAlternatives: number;
  onresult: ((event: { results: ArrayLike<ArrayLike<{ transcript: string }>> }) => void) | null;
  onerror: ((event: { error?: string }) => void) | null;
  onend: (() => void) | null;
  start: () => void;
  stop: () => void;
  abort: () => void;
};

/** Trình duyệt có `BarcodeDetector` không (Chrome Android; nhiều định dạng mã). Nơi khác quét mã QR bằng jsQR. */
export function barcodeDetectorCtor(): (new (options?: { formats?: string[] }) => { detect: (source: CanvasImageSource) => Promise<{ rawValue: string }[]> }) | null {
  if (typeof window === 'undefined') return null;
  const ctor = (window as unknown as { BarcodeDetector?: new () => never }).BarcodeDetector;
  return (ctor as never) ?? null;
}

/** Máy có camera cho trang web dùng không (cần HTTPS, hay localhost). */
export function cameraAvailable(): boolean {
  return typeof navigator !== 'undefined' && Boolean(navigator.mediaDevices?.getUserMedia);
}

/** Cạnh dài nhất của khung hình đem đi giải mã (jsQR chạy trên luồng chính: khung nhỏ để không giật). */
const SCAN_SIZE = 480;

/**
 * Đọc mã từ một khung hình của camera. Có `BarcodeDetector` thì dùng nó; không (iOS Safari, Firefox) thì vẽ khung hình lên canvas rồi giải mã QR bằng jsQR (nạp khi cần, nên
 * trang không có quét mã không tải thư viện). Hình chỉ nằm trong canvas tạm của trình duyệt: không lưu, không gửi đi. Trả null khi chưa thấy mã.
 */
export async function createFrameReader(): Promise<(video: HTMLVideoElement) => Promise<string | null>> {
  const Detector = barcodeDetectorCtor();
  if (Detector) {
    const detector = new Detector();
    return async (video) => (await detector.detect(video))[0]?.rawValue ?? null;
  }
  const { default: jsQR } = await import('jsqr');
  const canvas = document.createElement('canvas');
  const context = canvas.getContext('2d', { willReadFrequently: true });
  return async (video) => {
    if (!context || !video.videoWidth || !video.videoHeight) return null;
    const scale = Math.min(1, SCAN_SIZE / Math.max(video.videoWidth, video.videoHeight));
    canvas.width = Math.round(video.videoWidth * scale);
    canvas.height = Math.round(video.videoHeight * scale);
    context.drawImage(video, 0, 0, canvas.width, canvas.height);
    const image = context.getImageData(0, 0, canvas.width, canvas.height);
    return jsQR(image.data, image.width, image.height, { inversionAttempts: 'dontInvert' })?.data ?? null;
  };
}
