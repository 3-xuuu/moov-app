// Âm thanh gốc của Moov, tổng hợp bằng toán (sin, nhiễu giả ngẫu nhiên có hạt giống cố định). Cùng phiên bản Node thì ra cùng kết quả mỗi lần chạy;
// KHÔNG hứa giống từng byte giữa các phiên bản Node/V8 khác nhau (Math.sin/exp/pow không được chuẩn hoá tới từng bit), nên bản dựng ghi sha256 của từng WAV
// ra log (build-art.mjs) để so khi nghi ngờ, và nên dựng bản phát hành bằng cùng một phiên bản Node (xem README).
// WAV PCM 16 bit, đơn kênh, 22050 Hz. Mỗi tệp đều dưới 40 KB. Không dùng mẫu thu sẵn nào.
const RATE = 22050;
const TAU = Math.PI * 2;

function rng(seed) { let s = seed >>> 0; return () => { s = (Math.imul(s, 1664525) + 1013904223) >>> 0; return s / 4294967296 * 2 - 1; }; }
const env = (t, a, d) => Math.min(1, t / a) * Math.exp(-t * d); // vào nhanh, tắt dần
function render(seconds, fn) {
  const n = Math.round(seconds * RATE), out = new Float32Array(n);
  for (let i = 0; i < n; i++) out[i] = fn(i / RATE, i);
  return out;
}
function sweep(f0, f1, dur) { // pha của sóng quét tần số mũ f0 -> f1 trong dur giây
  const k = Math.log(f1 / f0) / dur;
  return (t) => TAU * f0 * (Math.exp(k * Math.min(t, dur)) - 1) / k + (t > dur ? TAU * f1 * (t - dur) : 0);
}
const saw = (p) => { const x = (p / TAU) % 1; return 2 * (x < 0 ? x + 1 : x) - 1; };
const square = (p) => (Math.sin(p) >= 0 ? 1 : -1);

const SOUNDS = {
  'moov-pop': () => { const ph = sweep(900, 180, 0.08); return render(0.16, (t) => Math.sin(ph(t)) * env(t, 0.002, 38)); },
  'moov-boing': () => render(0.7, (t) => {
    const f = 260 + 170 * Math.exp(-3.2 * t) * Math.sin(TAU * 11 * t) ;
    return (Math.sin(TAU * f * t) + 0.35 * Math.sin(TAU * 2 * f * t)) * env(t, 0.004, 4.5) * 0.7;
  }),
  'moov-ding': () => render(0.9, (t) => (Math.sin(TAU * 988 * t) + 0.5 * Math.sin(TAU * 1976 * t) * Math.exp(-3 * t) + 0.25 * Math.sin(TAU * 2964 * t) * Math.exp(-6 * t)) * env(t, 0.002, 4.2) * 0.6),
  'moov-whoosh': () => { const r = rng(7); let lp = 0; return render(0.7, (t) => {
    const x = t / 0.7, cut = 0.02 + 0.5 * Math.sin(Math.PI * x) ** 2;
    lp += cut * (r() - lp); return lp * Math.sin(Math.PI * x) * 3; }); },
  'moov-cheer': () => { const notes = [523.25, 659.25, 783.99, 1046.5]; return render(0.9, (t) => {
    let v = 0;
    notes.forEach((f, i) => { const s = t - i * 0.11; if (s >= 0) v += (Math.sin(TAU * f * s) + 0.4 * Math.sin(TAU * 2 * f * s)) * env(s, 0.005, i === 3 ? 3 : 7); });
    return v * 0.38; }); },
  'moov-laser': () => { const ph = sweep(2000, 220, 0.28); return render(0.32, (t) => saw(ph(t)) * 0.5 * Math.exp(-t * 6) * Math.min(1, t / 0.003)); },
  'moov-beep': () => render(0.34, (t) => { const on = t < 0.09 || (t > 0.17 && t < 0.26); return on ? Math.sin(TAU * 1040 * t) * 0.6 * Math.min(1, (t % 0.17) / 0.004) : 0; }),
  'moov-drum': () => { const r = rng(11), ph = sweep(190, 55, 0.18); return render(0.45, (t) => (Math.sin(ph(t)) * env(t, 0.002, 9) + r() * Math.exp(-t * 60) * 0.5) * 0.9); },
  'moov-honk': () => render(0.42, (t) => {
    const g = t < 0.36 ? Math.min(1, t / 0.015) * Math.min(1, (0.36 - t) / 0.03) : 0;
    return (square(TAU * 349 * t) * 0.5 + square(TAU * 440 * t) * 0.5) * g * 0.3; }),
  'moov-bubble': () => render(0.34, (t) => {
    const a = t % 0.17, ph = sweep(380, 1100, 0.1);
    return Math.sin(ph(Math.min(a, 0.1))) * Math.exp(-a * 18) * Math.min(1, a / 0.004) * (t < 0.34 ? 0.8 : 0); }),
};

export const SOUND_NAMES = Object.keys(SOUNDS);

export function wav(name) {
  const gen = SOUNDS[name];
  if (!gen) throw new Error('không có âm thanh ' + name);
  const f = gen();
  let peak = 0; for (const v of f) peak = Math.max(peak, Math.abs(v));
  const gain = peak > 0 ? 0.8 / peak : 1;
  const fadeN = Math.round(RATE * 0.004);
  const buf = Buffer.alloc(44 + f.length * 2);
  buf.write('RIFF', 0); buf.writeUInt32LE(36 + f.length * 2, 4); buf.write('WAVEfmt ', 8);
  buf.writeUInt32LE(16, 16); buf.writeUInt16LE(1, 20); buf.writeUInt16LE(1, 22); buf.writeUInt32LE(RATE, 24);
  buf.writeUInt32LE(RATE * 2, 28); buf.writeUInt16LE(2, 32); buf.writeUInt16LE(16, 34); buf.write('data', 36); buf.writeUInt32LE(f.length * 2, 40);
  for (let i = 0; i < f.length; i++) {
    const fade = Math.min(1, (f.length - 1 - i) / fadeN); // tắt 4 ms cuối cho khỏi tiếng "tách"
    buf.writeInt16LE(Math.round(Math.max(-1, Math.min(1, f[i] * gain * fade)) * 32767), 44 + i * 2);
  }
  return buf;
}
