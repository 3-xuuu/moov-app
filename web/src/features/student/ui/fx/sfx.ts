'use client';

import { useSyncExternalStore } from 'react';

/**
 * Âm thanh hiệu ứng của app học sinh (bấm, đúng, sai, xong bài, nhận thưởng). Tổng hợp bằng Web Audio ngay trên máy, không
 * có file âm thanh: không tốn tải mạng, không lo bản quyền. AGENTS.md (mục Audio) chỉ cho dùng Web Audio cho hiệu ứng: iPhone
 * ở chế độ im lặng tắt Web Audio, đúng ý (bài nghe vẫn dùng `<audio>`). Bật tắt ở menu "Em" (Figma V3-17), nhớ trên máy này
 * (`localStorage`); mặc định bật.
 */
const KEY = 'moov.sfx';
const listeners = new Set<() => void>();
const subscribe = (listener: () => void) => {
  listeners.add(listener);
  return () => listeners.delete(listener);
};

function readEnabled(): boolean {
  try {
    return window.localStorage.getItem(KEY) !== 'off';
  } catch {
    return true; // trình duyệt chặn lưu trữ: giữ mặc định
  }
}

export function setSfxEnabled(on: boolean) {
  try {
    window.localStorage.setItem(KEY, on ? 'on' : 'off');
  } catch {
    // không lưu được thì chỉ đổi trong lần mở này
  }
  enabledNow = on;
  listeners.forEach((listener) => listener());
  if (on) sfx.tap();
}

let enabledNow: boolean | null = null;
const enabled = () => (enabledNow ??= readEnabled());

/** Âm thanh đang bật không. Lúc render ở server coi là tắt (không có nút nào phát lúc đó). */
export function useSfxEnabled(): boolean {
  return useSyncExternalStore(subscribe, enabled, () => false);
}

let ctx: AudioContext | null = null;
let out: AudioNode | null = null;
/** Độ to chung: nhân mọi nốt. Đi qua bộ nén ở cuối để nhiều nốt chồng nhau không bị rè. */
const VOLUME = 2.4;

/** AudioContext tạo ở lần phát đầu (luôn sau một cú chạm: trình duyệt chỉ cho phát âm thanh sau thao tác của người dùng). */
function audio(): AudioContext | null {
  if (typeof window === 'undefined' || !enabled()) return null;
  if (!ctx) {
    // Safari cũ chỉ có bản tiền tố `webkitAudioContext` (không có trong type chuẩn).
    const Ctor: typeof AudioContext | undefined = window.AudioContext ?? Reflect.get(window, 'webkitAudioContext');
    if (!Ctor) return null;
    ctx = new Ctor();
    const limiter = ctx.createDynamicsCompressor();
    limiter.threshold.value = -6;
    limiter.ratio.value = 12;
    limiter.connect(ctx.destination);
    out = limiter;
  }
  if (ctx.state === 'suspended') void ctx.resume();
  return ctx;
}

type Note = { freq: number; at?: number; dur: number; type?: OscillatorType; gain?: number; to?: number };

function play(notes: Note[]) {
  const c = audio();
  if (!c) return;
  const now = c.currentTime;
  for (const note of notes) {
    const start = now + (note.at ?? 0);
    const osc = c.createOscillator();
    const amp = c.createGain();
    osc.type = note.type ?? 'sine';
    osc.frequency.setValueAtTime(note.freq, start);
    if (note.to) osc.frequency.exponentialRampToValueAtTime(note.to, start + note.dur);
    // Lên nhanh, tắt dần: không có tiếng "bụp" ở đầu và cuối nốt.
    amp.gain.setValueAtTime(0.0001, start);
    amp.gain.exponentialRampToValueAtTime(Math.min((note.gain ?? 0.12) * VOLUME, 0.6), start + 0.012);
    amp.gain.exponentialRampToValueAtTime(0.0001, start + note.dur);
    osc.connect(amp).connect(out ?? c.destination);
    osc.start(start);
    osc.stop(start + note.dur + 0.02);
  }
}

export const sfx = {
  /** Cú chạm nhẹ trên nút. */
  tap: () => play([{ freq: 880, dur: 0.05, type: 'sine', gain: 0.035, to: 660 }]),
  /** Trả lời đúng: hai nốt đi lên. */
  correct: () =>
    play([
      { freq: 659, dur: 0.12, type: 'triangle', gain: 0.14 },
      { freq: 988, at: 0.1, dur: 0.22, type: 'triangle', gain: 0.14 },
    ]),
  /** Đúng một phần: một nốt sáng ngắn. */
  partial: () =>
    play([
      { freq: 587, dur: 0.12, type: 'triangle', gain: 0.12 },
      { freq: 740, at: 0.1, dur: 0.16, type: 'triangle', gain: 0.1 },
    ]),
  /** Trả lời sai: tiếng trầm đi xuống, nhẹ (không doạ trẻ). */
  wrong: () =>
    play([
      { freq: 311, dur: 0.14, type: 'triangle', gain: 0.13, to: 262 },
      { freq: 233, at: 0.13, dur: 0.24, type: 'triangle', gain: 0.12, to: 196 },
    ]),
  /** Xong bài tập không chấm điểm (bài đọc, thẻ từ). */
  done: () => play([{ freq: 784, dur: 0.18, type: 'sine', gain: 0.1 }]),
  /** Hoàn thành bài học: hợp âm rải đi lên. */
  complete: () =>
    play([
      { freq: 523, dur: 0.16, type: 'triangle', gain: 0.13 },
      { freq: 659, at: 0.12, dur: 0.16, type: 'triangle', gain: 0.13 },
      { freq: 784, at: 0.24, dur: 0.16, type: 'triangle', gain: 0.13 },
      { freq: 1047, at: 0.36, dur: 0.42, type: 'triangle', gain: 0.15 },
    ]),
  /** Nhận thưởng (nhiệm vụ, rương, mua đồ): tiếng xu. */
  reward: () =>
    play([
      { freq: 988, dur: 0.08, type: 'square', gain: 0.05 },
      { freq: 1319, at: 0.07, dur: 0.28, type: 'square', gain: 0.05 },
    ]),
  /** Mặc trang phục, khung, theme (cửa hàng): hai nốt "tách" đi lên. */
  equip: () =>
    play([
      { freq: 523, dur: 0.07, type: 'triangle', gain: 0.1 },
      { freq: 784, at: 0.06, dur: 0.14, type: 'triangle', gain: 0.11 },
    ]),
  /** Bỏ trang phục ra: một nốt đi xuống nhẹ. */
  unequip: () => play([{ freq: 660, dur: 0.1, type: 'triangle', gain: 0.08, to: 440 }]),
  /** Robot đi một bước (lập trình Robot): tiếng bước nhỏ, lặp mỗi khung nên rất nhẹ. */
  step: () => play([{ freq: 330, dur: 0.06, type: 'triangle', gain: 0.06, to: 280 }]),
  /** Robot nhặt được xu. */
  coin: () =>
    play([
      { freq: 1175, dur: 0.06, type: 'square', gain: 0.04 },
      { freq: 1568, at: 0.05, dur: 0.16, type: 'square', gain: 0.04 },
    ]),
  /** Robot đụng thùng, cây, nước hay ra ngoài lưới: tiếng "bụp" trầm, ngắn, không doạ trẻ. */
  bump: () => play([{ freq: 180, dur: 0.18, type: 'triangle', gain: 0.14, to: 110 }]),
  /** Ghép được trận ở Đấu trường: hai nốt sáng đi lên. */
  match: () =>
    play([
      { freq: 784, dur: 0.1, type: 'triangle', gain: 0.12 },
      { freq: 1175, at: 0.09, dur: 0.26, type: 'triangle', gain: 0.13 },
    ]),
  /** Một nhịp đếm ngược (3, 2). */
  tick: () => play([{ freq: 660, dur: 0.08, type: 'sine', gain: 0.1 }]),
  /** Nhịp cuối của đếm ngược, trước câu đầu tiên: cao hơn và dài hơn nhịp thường. */
  go: () =>
    play([
      { freq: 880, dur: 0.12, type: 'triangle', gain: 0.13 },
      { freq: 1319, at: 0.1, dur: 0.3, type: 'triangle', gain: 0.14 },
    ]),
};
