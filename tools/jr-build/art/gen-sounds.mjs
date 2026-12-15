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
  'moov-bell': () => render(0.82, (t) => (Math.sin(TAU * 660 * t) + 0.45 * Math.sin(TAU * 1320 * t) * Math.exp(-4 * t) + 0.25 * Math.sin(TAU * 1980 * t) * Math.exp(-7 * t)) * env(t, 0.003, 3.8) * 0.55),
  'moov-chime': () => { const notes = [880, 1108.73, 1318.51]; return render(0.85, (t) => {
    let v = 0; notes.forEach((f, i) => { const s = t - i * 0.12; if (s >= 0) v += Math.sin(TAU * f * s) * env(s, 0.003, 5) * 0.5; }); return v; }); },
  'moov-clap': () => { const r = rng(23); let lp = 0; return render(0.36, (t) => {
    const burst = Math.max(0, 1 - Math.abs(t - 0.02) * 90) + Math.max(0, 1 - Math.abs(t - 0.1) * 90) + Math.max(0, 1 - Math.abs(t - 0.18) * 90);
    const n = r(); lp += 0.35 * (n - lp); return lp * burst * 1.5; }); },
  'moov-click': () => render(0.09, (t) => (Math.sin(TAU * 1400 * t) * 0.6 + square(TAU * 700 * t) * 0.25) * Math.exp(-t * 70) * Math.min(1, t / 0.002)),
  'moov-coin': () => render(0.36, (t) => {
    const f = t < 0.12 ? 1318.51 : 1760; const s = t < 0.12 ? t : t - 0.12;
    return (Math.sin(TAU * f * s) + 0.3 * square(TAU * f * s)) * env(s, 0.002, 14) * 0.45 * Math.min(1, s / 0.002); }),
  'moov-fanfare': () => { const notes = [523.25, 659.25, 783.99, 1046.5, 1318.51]; return render(0.84, (t) => {
    let v = 0; notes.forEach((f, i) => { const s = t - i * 0.1; if (s >= 0) v += (Math.sin(TAU * f * s) + 0.35 * square(TAU * f * s)) * env(s, 0.004, i === notes.length - 1 ? 4 : 8) * 0.28; }); return v; }); },
  'moov-jump': () => { const ph = sweep(280, 920, 0.28); return render(0.34, (t) => Math.sin(ph(t)) * env(t, 0.006, 5) * 0.75); },
  'moov-meow': () => { const f = (t) => 620 + 260 * Math.sin(Math.PI * Math.min(1, t / 0.58)) - 120 * Math.min(1, t / 0.58); return render(0.62, (t) => {
    const ph = TAU * (620 * t + (260 * 0.58 / Math.PI) * (1 - Math.cos(Math.PI * Math.min(1, t / 0.58))) - 60 * t * t / 0.58);
    return (0.65 * Math.sin(ph) + 0.25 * saw(ph) + 0.1 * Math.sin(2 * ph)) * env(t, 0.03, 4) * (1 - Math.max(0, (t - 0.45) / 0.17) * 0.6); }); },
  'moov-splash': () => { const r = rng(37); let lp = 0; return render(0.72, (t) => {
    const x = Math.min(1, t / 0.72); const cut = 0.35 * Math.exp(-t * 5) + 0.02;
    lp += cut * (r() - lp); return lp * Math.exp(-t * 5) * (1 - x) * 2.8 + Math.sin(TAU * 180 * t) * Math.exp(-t * 16) * 0.2; }); },
  'moov-powerup': () => { const notes = [392, 523.25, 659.25, 783.99, 1046.5, 1318.51]; return render(0.84, (t) => {
    let v = 0; notes.forEach((f, i) => { const s = t - i * 0.08; if (s >= 0 && s < 0.24) v += (Math.sin(TAU * f * s) + 0.3 * saw(TAU * f * s)) * env(s, 0.002, 12) * 0.32; }); return v; }); },
  // Bộ âm thanh thứ hai (20 âm): cùng cách tổng hợp bằng toán, không mẫu thu sẵn.
  'moov-tada': () => { const notes = [523.25, 659.25, 783.99, 1046.5]; return render(0.8, (t) => {
    let v = 0; notes.forEach((f, i) => { const s = t - i * 0.12; if (s >= 0) v += (Math.sin(TAU * f * s) + 0.3 * saw(TAU * f * s) + 0.25 * Math.sin(TAU * 2 * f * s)) * env(s, 0.005, i === 3 ? 3.4 : 7) * 0.34; }); return v; }); },
  'moov-alarm': () => render(0.72, (t) => {
    const slot = t % 0.18; const hi = Math.floor(t / 0.18) % 2 === 0; const f = hi ? 932 : 698;
    return (Math.sin(TAU * f * t) * 0.7 + 0.3 * square(TAU * f * t)) * env(slot, 0.004, 3) * Math.min(1, (0.16 - slot) / 0.03) * 0.55; }),
  'moov-buzz': () => render(0.45, (t) => {
    const g = Math.min(1, t / 0.01) * Math.min(1, (0.43 - t) / 0.04); const wob = 0.75 + 0.25 * Math.sin(TAU * 38 * t);
    return (saw(TAU * 110 * t) * 0.65 + square(TAU * 55 * t) * 0.35) * wob * g * 0.45; }),
  'moov-tick': () => render(0.5, (t) => {
    let v = 0; for (const [at, f] of [[0.01, 1850], [0.25, 1450]]) { const s = t - at; if (s >= 0) v += (Math.sin(TAU * f * s) + 0.35 * Math.sin(TAU * 2.3 * f * s)) * Math.exp(-s * 85) * Math.min(1, s / 0.0015); }
    return v * 0.7; }),
  'moov-boom': () => { const r = rng(53); let lp = 0; const ph = sweep(150, 38, 0.5); return render(0.8, (t) => {
    const n = r(); lp += (0.04 + 0.28 * Math.exp(-t * 5)) * (n - lp);
    return (Math.sin(ph(t)) * env(t, 0.004, 4.2) * 0.8 + lp * Math.exp(-t * 4.8) * 2.4) * 0.85; }); },
  'moov-twinkle': () => { const notes = [1046.5, 1318.51, 1567.98, 1760, 2093, 2637.02]; return render(0.78, (t) => {
    let v = 0; notes.forEach((f, i) => { const s = t - i * 0.095; if (s >= 0) v += (Math.sin(TAU * f * s) + 0.3 * Math.sin(TAU * 3 * f * s) * Math.exp(-s * 10)) * env(s, 0.003, 7) * 0.34; }); return v; }); },
  'moov-flute': () => { const notes = [587.33, 698.46, 783.99, 880]; return render(0.8, (t) => {
    const i = Math.min(3, Math.floor(t / 0.2)); const s = t - i * 0.2; const f = notes[i];
    const vib = 1 + 0.012 * Math.sin(TAU * 6 * t); const p = TAU * f * vib * s;
    return (Math.sin(p) + 0.18 * Math.sin(2 * p) + 0.06 * Math.sin(3 * p)) * env(t, 0.025, 0.6) * Math.min(1, (0.19 - s) / 0.02) * 0.55; }); },
  'moov-guitar': () => { const notes = [196, 246.94, 293.66]; return render(0.75, (t) => {
    let v = 0; notes.forEach((f, i) => { const s = t - i * 0.03; if (s >= 0) v += (Math.sin(TAU * f * s) + 0.4 * saw(TAU * f * s) + 0.25 * Math.sin(TAU * 2 * f * s)) * env(s, 0.003, 5.2) * 0.34; }); return v; }); },
  'moov-piano': () => { const notes = [261.63, 329.63, 392, 523.25]; return render(0.8, (t) => {
    let v = 0; notes.forEach((f, i) => { const s = t - i * 0.02; if (s >= 0) v += (Math.sin(TAU * f * s) + 0.4 * Math.sin(TAU * 2 * f * s) * Math.exp(-s * 4) + 0.18 * Math.sin(TAU * 3 * f * s) * Math.exp(-s * 8)) * env(s, 0.003, 3.8) * 0.3; }); return v; }); },
  'moov-xylophone': () => { const notes = [784, 659.25, 523.25, 783.99]; return render(0.76, (t) => {
    let v = 0; notes.forEach((f, i) => { const s = t - i * 0.13; if (s >= 0) v += (Math.sin(TAU * f * s) + 0.45 * Math.sin(TAU * 3.9 * f * s) * Math.exp(-s * 25)) * env(s, 0.002, 14) * 0.5; }); return v; }); },
  'moov-whistle': () => { const up = sweep(760, 1720, 0.22); const down = sweep(1720, 1180, 0.24); return render(0.6, (t) => {
    const p = t < 0.24 ? up(t) : up(0.24) + (down(t - 0.22) - down(0));
    return (Math.sin(p) + 0.15 * Math.sin(2 * p)) * Math.min(1, t / 0.02) * Math.min(1, (0.58 - t) / 0.06) * 0.62; }); },
  'moov-rain': () => { const r = rng(71); let lp = 0; const drops = [0.03, 0.11, 0.17, 0.26, 0.33, 0.43, 0.49, 0.6, 0.68, 0.76]; return render(0.8, (t) => {
    const n = r(); lp += 0.16 * (n - lp); let v = lp * 0.5 * Math.sin(Math.PI * Math.min(1, t / 0.8));
    drops.forEach((at, i) => { const s = t - at; if (s >= 0) { const f = 1400 + (i * 137) % 900; v += Math.sin(TAU * f * s) * Math.exp(-s * 95) * 0.4; } }); return v; }); },
  'moov-wind': () => { const r = rng(83); let lp = 0; return render(0.8, (t) => {
    const x = t / 0.8; const cut = 0.015 + 0.12 * Math.sin(Math.PI * x) ** 2; lp += cut * (r() - lp);
    return lp * (0.4 + 0.6 * Math.sin(Math.PI * x)) * 2.2 * 0.7; }); },
  'moov-thunder': () => { const r = rng(97); let lp = 0; const ph = sweep(95, 30, 0.55); return render(0.8, (t) => {
    const n = r(); lp += (0.03 + 0.2 * Math.exp(-t * 3)) * (n - lp); const crack = r() * Math.exp(-t * 28) * 0.55;
    return (Math.sin(ph(t)) * env(t, 0.01, 3.4) * 0.9 + lp * Math.exp(-t * 3.1) * 2.6 + crack) * 0.75; }); },
  'moov-siren': () => render(0.8, (t) => {
    const cyc = (t % 0.4) / 0.4; const f = 520 + 380 * Math.sin(Math.PI * cyc);
    const p = TAU * f * t; return (Math.sin(p) + 0.25 * square(p)) * 0.48 * Math.min(1, t / 0.02) * Math.min(1, (0.78 - t) / 0.04); }),
  'moov-sparkle': () => { const notes = [1567.98, 1975.53, 2349.32, 2637.02, 3135.96]; return render(0.66, (t) => {
    let v = 0; notes.forEach((f, i) => { const s = t - i * 0.075; if (s >= 0) v += (Math.sin(TAU * f * s) + 0.25 * Math.sin(TAU * 2 * f * s)) * env(s, 0.002, 10) * 0.36; }); return v; }); },
  'moov-bloop': () => render(0.42, (t) => {
    let v = 0; for (const [at, f0, f1] of [[0.01, 190, 520], [0.21, 150, 430]]) { const s = t - at; if (s >= 0 && s < 0.16) { const ph = sweep(f0, f1, 0.1); v += Math.sin(ph(s)) * Math.exp(-s * 16) * Math.min(1, s / 0.004) * 0.75; } } return v; }),
  'moov-swoosh': () => { const r = rng(109); let lp = 0; let hp = 0; return render(0.35, (t) => {
    const x = t / 0.35; const n = r(); const cut = 0.05 + 0.5 * Math.sin(Math.PI * x) ** 2; lp += cut * (n - lp); hp += 0.02 * (lp - hp);
    return (lp - hp) * Math.sin(Math.PI * x) * 2.6; }); },
  'moov-bird': () => { const chirps = [[0.02, 0.1, 2100, 3300], [0.18, 0.09, 2400, 3500], [0.3, 0.12, 1900, 3000], [0.48, 0.09, 2600, 3600]]; return render(0.62, (t) => {
    let v = 0; chirps.forEach(([at, dur, f0, f1]) => { const s = t - at; if (s >= 0 && s < dur) { const p = sweep(f0, f1, dur)(s); const e = Math.sin(Math.PI * s / dur) ** 0.7; v += (Math.sin(p) + 0.3 * Math.sin(2 * p)) * e * 0.5; } }); return v; }); },
  'moov-robot': () => { const seq = [440, 330, 554.37, 440, 659.25, 330]; return render(0.72, (t) => {
    const i = Math.min(seq.length - 1, Math.floor(t / 0.12)); const s = t - i * 0.12; const f = seq[i];
    const p = TAU * f * s; return (square(p) * 0.45 + Math.sin(p) * 0.35) * env(s, 0.003, 5) * 0.55; }); },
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
