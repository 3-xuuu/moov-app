'use client';

import { useSyncExternalStore } from 'react';
import { BlobCache, speechWatchdogMs } from './playback';

/**
 * Đọc to cho em nhỏ (Nhóm 11, K8). MỘT bộ phát chung cho cả trang (mỗi lần chỉ một đoạn nói, bấm đoạn khác thì đoạn đang đọc dừng):
 * - có `audioUrl` (audio TTS dựng lúc xuất bản): tải bằng `fetch` rồi phát từ blob. KHÔNG đưa URL thẳng cho `<audio>`: Safari đòi Range cho thẻ audio, còn tải bằng fetch thì service worker
 *   (`sw.js`, đường `/api/public/read-aloud/`) giữ được file cho em học offline, và CSP cho `connect-src 'self'`.
 * - có `audio` (đọc theo yêu cầu, nút Nghe của popup tra từ): như trên nhưng nơi gọi tự tải.
 * - chưa có audio (dựng lỗi, ngôn ngữ mới, mất mạng lần đầu) hay phát lỗi: `window.speechSynthesis` của máy.
 * Tự đọc khi mở bài (`autoplay`) chỉ khi em đã chạm vào trang (trình duyệt chặn âm thanh trước cử chỉ) và em chưa tắt. KHÔNG xét `prefers-reduced-motion`: đó là cài đặt về chuyển động, không phải về âm thanh
 * (em cần giảm chuyển động vẫn có thể cần nghe đề); âm thanh đã có cử chỉ của em và công tắc "Tự đọc" của em chặn.
 */
const KEY = 'moov.readAloud';

export type Speakable = {
  id: string;
  markdown: string;
  lang?: string;
  audioUrl?: string;
  /** Audio dựng lúc em bấm: `key` để bấm lại không tải lại. Tải lỗi thì dùng giọng của máy, nhưng chỉ khi máy có giọng của `lang` (giọng tiếng khác đọc ra là sai). */
  audio?: { key: string; load: () => Promise<Blob> };
  /** Không phát được bằng cách nào. */
  onSilent?: () => void;
};

const listeners = new Set<() => void>();
const subscribe = (listener: () => void) => {
  listeners.add(listener);
  return () => listeners.delete(listener);
};
const notify = () => listeners.forEach((listener) => listener());

// ── Tự đọc: bật tắt, nhớ trên máy này (mặc định bật) ──────────────────────────────────────────
let autoNow: boolean | null = null;
function readAuto(): boolean {
  try {
    return window.localStorage.getItem(KEY) !== 'off';
  } catch {
    return true; // trình duyệt chặn lưu trữ: giữ mặc định
  }
}
const autoEnabled = () => (autoNow ??= readAuto());

export function setAutoRead(on: boolean) {
  try {
    window.localStorage.setItem(KEY, on ? 'on' : 'off');
  } catch {
    // không lưu được thì chỉ đổi trong lần mở này
  }
  autoNow = on;
  if (!on) stop();
  notify();
}

/** Tự đọc đang bật không (lúc render ở server coi là tắt: không có gì phát lúc đó). */
export function useAutoRead(): boolean {
  return useSyncExternalStore(subscribe, autoEnabled, () => false);
}

// ── Cử chỉ của người dùng ─────────────────────────────────────────────────────────────────────
let touched = false;
if (typeof window !== 'undefined') {
  const mark = () => {
    touched = true;
    for (const name of ['pointerdown', 'keydown', 'touchend']) window.removeEventListener(name, mark, true);
  };
  for (const name of ['pointerdown', 'keydown', 'touchend']) window.addEventListener(name, mark, { capture: true, passive: true });
}

/** Trình duyệt chỉ cho phát âm thanh sau cử chỉ của người dùng; `userActivation` (nếu có) đáng tin hơn cờ tự đặt. */
function hasGesture(): boolean {
  return navigator.userActivation?.hasBeenActive ?? touched;
}

/** Được tự đọc lúc này không: em chưa tắt và đã có cử chỉ. */
export function canAutoplay(): boolean {
  return typeof window !== 'undefined' && autoEnabled() && hasGesture();
}

// ── Chữ thuần cho giọng của máy (bản gọn của `ReadAloudText.plain` ở api) ───────────────────────
export function plainText(markdown: string): string {
  return markdown
    .normalize('NFKC')
    // Khối mã trong ba dấu ``` không đọc (như api); thiếu dấu đóng thì bỏ tới hết.
    .replace(/```[\s\S]*?(?:```|$(?![\s\S]))/g, ' ')
    .replace(/\$\$[\s\S]*?\$\$/g, ' ')
    .replace(/!\[([^\]]*)\]\([^)]*\)/g, '$1')
    .replace(/\[([^\]]*)\]\([^)]*\)/g, '$1')
    .replace(/^\s*(?:[-+*]|\d+\.)\s+/gm, '')
    .replace(/[*_`~\\]/g, '')
    .replace(/[#>|]/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

const SPEECH_LANG: Record<string, string> = { vi: 'vi-VN', en: 'en-US', fr: 'fr-FR', ja: 'ja-JP', ko: 'ko-KR', zh: 'zh-CN', th: 'th-TH', id: 'id-ID', ms: 'ms-MY', es: 'es-ES' };

/** Máy có giọng đọc cho ngôn ngữ này không (`und` là không). Chrome nạp danh sách giọng trễ: nghe thêm `subscribeVoices`. */
export function hasVoiceFor(lang: string): boolean {
  const synth = typeof window === 'undefined' ? undefined : window.speechSynthesis;
  return !!synth && synth.getVoices().some((voice) => voice.lang.toLowerCase().split(/[-_]/)[0] === lang);
}

export function subscribeVoices(listener: () => void): () => void {
  const synth = typeof window === 'undefined' ? undefined : window.speechSynthesis;
  synth?.addEventListener?.('voiceschanged', listener);
  return () => synth?.removeEventListener?.('voiceschanged', listener);
}

// ── Bộ phát ───────────────────────────────────────────────────────────────────────────────────
let playingId: string | null = null;
let run = 0;
let stopCurrent: (() => void) | null = null;

/** Đoạn đang đọc (cho nút loa đổi trạng thái). */
export function usePlayingId(): string | null {
  return useSyncExternalStore(subscribe, () => playingId, () => null);
}

export function stop() {
  run++;
  stopCurrent?.();
  stopCurrent = null;
  if (playingId !== null) {
    playingId = null;
    notify();
  }
}

/** Dừng chỉ khi đoạn `id` đang đọc: không cắt lời đọc của người khác. */
export function stopIf(id: string) {
  if (playingId === id) stop();
}

// Giữ vài file đã tải để bấm lại không tải lại (audio ngắn, mỗi file tới 5 MiB: trần 8 file; bộ nhớ đệm của service worker lo phần lâu dài). Bỏ file cũ nhất khi đầy, không bỏ file đang phát.
const MAX_BLOBS = 8;
const blobs = new BlobCache(MAX_BLOBS, (url) => URL.revokeObjectURL(url));
let playingSrc: string | null = null;
const inUse = (url: string) => url === playingSrc;

/** Giải phóng audio đã tải (trừ đoạn đang phát), khi rời màn học. */
export function releaseAudio() {
  blobs.clear(inUse);
}

async function fetchAudio(audioUrl: string): Promise<Blob> {
  const response = await fetch(audioUrl, { credentials: 'same-origin' });
  if (!response.ok) throw new Error(`audio ${response.status}`);
  return response.blob();
}

/** Lượt đang tải theo khoá: bấm dừng rồi bấm nghe lại ngay thì chờ chung, không tải (và không tính lượt) hai lần. */
const loading = new Map<string, Promise<string>>();

function blobUrl(key: string, load: () => Promise<Blob>): Promise<string> {
  const have = blobs.get(key);
  if (have) return Promise.resolve(have);
  let pending = loading.get(key);
  if (!pending) {
    pending = load()
      .then((blob) => {
        const url = URL.createObjectURL(blob);
        blobs.set(key, url, inUse);
        return url;
      })
      .finally(() => loading.delete(key));
    loading.set(key, pending);
  }
  return pending;
}

/** WAV 8 kHz, 8 bit, 1 ms lặng (blob, vì CSP không cho `data:` ở media). */
const SILENT_WAV = 'UklGRiwAAABXQVZFZm10IBAAAAABAAEAQB8AAEAfAAABAAgAZGF0YQgAAACAgICAgICAgA==';
let silence: string | null = null;
/**
 * Thẻ audio đã phát (một khoảng lặng) ngay trong cử chỉ của em. Audio theo yêu cầu về sau vài giây, lúc đó Safari không cho thẻ MỚI phát nữa, còn thẻ đã phát trong cử chỉ thì đổi `src` rồi phát tiếp được.
 */
function primedAudio(): HTMLAudioElement {
  silence ??= URL.createObjectURL(new Blob([Uint8Array.from(atob(SILENT_WAV), (c) => c.charCodeAt(0))], { type: 'audio/wav' }));
  const audio = new Audio(silence);
  audio.play().catch(() => {}); // bị chặn, hay bị cắt vì đổi `src`: lần phát thật tự báo lỗi
  return audio;
}

function playAudio(src: string, audio = new Audio()): Promise<void> {
  return new Promise((resolve, reject) => {
    audio.src = src;
    playingSrc = src;
    const done = () => {
      if (playingSrc === src) playingSrc = null;
    };
    stopCurrent = () => {
      audio.pause();
      done();
      resolve();
    };
    audio.onended = () => {
      done();
      resolve();
    };
    audio.onerror = () => {
      done();
      reject(new Error('audio error'));
    };
    audio.play().catch((error) => {
      done();
      reject(error);
    });
  });
}

function speakWithVoice(item: Speakable, mine: () => boolean): Promise<void> {
  return new Promise((resolve, reject) => {
    const synth = typeof window === 'undefined' ? undefined : window.speechSynthesis;
    const text = plainText(item.markdown);
    if (!synth || !text) {
      reject(new Error('no speech'));
      return;
    }
    const utterance = new SpeechSynthesisUtterance(text);
    if (item.lang) utterance.lang = SPEECH_LANG[item.lang] ?? item.lang;
    // `onend` không phải lúc nào cũng bắn (tab nền, giọng tải lỗi ở vài trình duyệt): bộ đếm giờ theo độ dài chữ đảm bảo lời hứa luôn xong, nút loa không kẹt "đang đọc".
    const timer: { id?: ReturnType<typeof setTimeout> } = {};
    const finish = () => {
      clearTimeout(timer.id);
      resolve();
    };
    utterance.onend = finish;
    utterance.onerror = finish; // bị huỷ (đoạn khác bấm đè) cũng là hết đoạn này
    stopCurrent = () => {
      synth.cancel();
      finish();
    };
    synth.cancel();
    if (!mine()) {
      finish();
      return;
    }
    timer.id = setTimeout(() => {
      synth.cancel();
      finish();
    }, speechWatchdogMs(text));
    synth.speak(utterance);
  });
}

/**
 * Đọc một đoạn: audio nếu có, không thì giọng của máy. Xong khi đọc hết hoặc bị `stop()`/đoạn khác đè. Lỗi (không audio, không giọng, trình duyệt chặn) nuốt lại: nút loa vẫn bấm được lần sau.
 *
 * @returns true nếu đoạn kết thúc TỰ NHIÊN (hay không đọc được), false nếu bị cắt bởi `stop()` hay một lần `speak` khác: hàng đợi tự đọc dựa vào đây để dừng khi em tự bấm.
 */
export async function speak(item: Speakable): Promise<boolean> {
  stop();
  const mine = run;
  const isMine = () => run === mine;
  playingId = item.id;
  notify();
  try {
    const { audio, audioUrl } = item;
    if (audio || audioUrl) {
      try {
        const player = audio && !blobs.get(audio.key) ? primedAudio() : undefined;
        // Cùng lý do cho giọng của máy: server lỗi thì nó được gọi sau cử chỉ, iOS chỉ cho nếu đã gọi một lần trong cử chỉ.
        if (player && hasVoiceFor(item.lang ?? '')) window.speechSynthesis.speak(new SpeechSynthesisUtterance(' '));
        const src = await (audio ? blobUrl(audio.key, audio.load) : blobUrl(audioUrl!, () => fetchAudio(audioUrl!)));
        if (!isMine()) return false;
        await playAudio(src, player);
        return isMine();
      } catch {
        if (!isMine()) return false;
        if (audio && !hasVoiceFor(item.lang ?? '')) throw new Error('no voice');
        // rơi xuống giọng của máy
      }
    }
    await speakWithVoice(item, isMine);
    return isMine();
  } catch {
    // máy không có giọng đọc, hay trình duyệt chặn: em vẫn đọc được chữ trên màn hình
    if (isMine()) item.onSilent?.();
    return isMine();
  } finally {
    if (isMine()) {
      stopCurrent = null;
      playingId = null;
      notify();
    }
  }
}
