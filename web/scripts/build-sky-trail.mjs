/**
 * Ghép ảnh map Bầu Trời (Nhóm 14, U3) từ tranh có sẵn ở `docs/design/assets`: không gọi AI, không tốn phí.
 * Mọi vật vẽ lại ở y - 1440, y, y + 1440 nên mép trên và mép dưới tự khớp, không cần trộn mép. Đường dùng đúng hình của `trail-road-guide.mjs`, nên chung bộ chấm.
 * Dùng: node scripts/build-sky-trail.mjs <ra.png>   (ra 2048x2880)
 */
import { chromium } from 'playwright';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const W = 1024, P = 1440, q = P / 4, R = W * 0.75, M = W / 2, L = W * 0.25;
const asset = (name) => `data:image/png;base64,${readFileSync(fileURLToPath(new URL(`../../docs/design/assets/${name}.png`, import.meta.url))).toString('base64')}`;
let d = `M${R},${-P}`;
for (let t = -P; t < 2 * P; t += P) d += ` C${R},${t + q * 0.62} ${(R + M) / 2},${t + q} ${M},${t + q} C${(L + M) / 2},${t + q} ${L},${t + q * 1.38} ${L},${t + 2 * q} C${L},${t + q * 2.62} ${(L + M) / 2},${t + 3 * q} ${M},${t + 3 * q} C${(R + M) / 2},${t + 3 * q} ${R},${t + q * 3.38} ${R},${t + 4 * q}`;
const img = (name, x, y, w, extra = '') => `<image href="${asset(name)}" x="${x - w / 2}" y="${y - w / 2}" width="${w}" height="${w}" ${extra}/>`;
const cloud = (x, y, s, o = 1) => `<g transform="translate(${x} ${y}) scale(${s})" opacity="${o}"><ellipse cx="0" cy="34" rx="104" ry="20" fill="#5aa7de" opacity=".25"/><g fill="#d6ebfb"><circle cx="-62" cy="8" r="32"/><circle cx="60" cy="10" r="30"/><circle cx="0" cy="4" r="46"/><rect x="-92" y="2" width="182" height="36" rx="18"/></g><g fill="#fff"><circle cx="-60" cy="2" r="30"/><circle cx="58" cy="4" r="27"/><circle cx="-14" cy="-14" r="42"/><circle cx="28" cy="-6" r="34"/><rect x="-90" y="0" width="176" height="30" rx="15"/></g></g>`;
const balloon = (x, y, s, a, b) => `<g transform="translate(${x} ${y}) scale(${s})"><path d="M-22 52-12 84M22 52 12 84" stroke="#8a5a2c" stroke-width="3"/><rect x="-15" y="82" width="30" height="24" rx="6" fill="#b9773a" stroke="#8a5a2c" stroke-width="3"/><path d="M0-62c40 0 60 28 60 56 0 30-26 50-38 62h-44c-12-12-38-32-38-62 0-28 20-56 60-56Z" fill="${a}"/><path d="M0-62c18 0 28 28 28 56 0 30-10 50-16 62h-24c-6-12-16-32-16-62 0-28 10-56 28-56Z" fill="${b}"/><path d="M0-62c7 0 10 28 10 56 0 30-4 50-6 62h-8c-2-12-6-32-6-62 0-28 3-56 10-56Z" fill="${a}"/><ellipse cx="-26" cy="-30" rx="10" ry="18" fill="#fff" opacity=".4" transform="rotate(28 -26 -30)"/></g>`;
const bird = (x, y, s, c) => `<g transform="translate(${x} ${y}) scale(${s})"><path d="M-4 0C-20-34-44-34-52-26c14 2 22 16 28 30Z" fill="${c}"/><ellipse cx="0" cy="8" rx="30" ry="19" fill="${c}"/><ellipse cx="4" cy="14" rx="20" ry="11" fill="#fff" opacity=".75"/><path d="M-26 8l-24 2 16 12Z" fill="${c}"/><circle cx="26" cy="-4" r="16" fill="${c}"/><circle cx="31" cy="-7" r="4" fill="#0b2551"/><circle cx="32" cy="-8.500" r="1.400" fill="#fff"/><path d="M40-3l15 5-15 5Z" fill="#ff9d2e"/><path d="M4 2C10-34 34-40 44-34 32-26 26-10 20 8Z" fill="${c}" stroke="#fff" stroke-opacity=".5" stroke-width="2"/></g>`;
const star = (x, y, s) => `<path transform="translate(${x} ${y}) scale(${s})" d="M0-11 3.200-3.800 11-3 5.200 2.200 6.800 10 0 6-6.800 10-5.200 2.200-11-3-3.200-3.800Z" fill="#ffd84d" stroke="#f0a51c" stroke-width="2" stroke-linejoin="round"/>`;
const one =
  cloud(110, 250, 1.1, 0.9) + cloud(935, 455, 0.95, 0.9) + cloud(70, 1010, 0.9, 0.9) + cloud(560, 1255, 0.8, 0.85) + cloud(960, 180, 0.7, 0.9) + cloud(470, 545, 0.75, 0.85) + cloud(80, 470, 0.7, 0.8) + cloud(905, 1010, 1, 0.9) +
  img('island-language', 575, 735, 380) + img('island-math', 858, 660, 320) + img('island-life', 440, 12, 390) + img('island-coding', 150, 40, 300) +
  cloud(590, 905, 0.8) + cloud(430, 180, 0.75) + cloud(845, 815, 0.7) + cloud(165, 185, 0.65) +
  balloon(82, 700, 1.05, '#ff7d6b', '#ffe08a') + balloon(948, 1235, 1.1, '#4f9df5', '#ffffff') + balloon(945, 60, 0.85, '#a37bf0', '#ffd1ec') +
  img('mascot-rocket', 185, 1190, 210) + bird(90, 895, 0.95, '#4f9df5') + bird(760, 930, 0.8, '#ff9d5c') + bird(205, 325, 0.7, '#a37bf0') + bird(930, 330, 0.85, '#38bfa7') +
  [[330, 1325, 1.300], [70, 590, 1.100], [690, 480, 1.200], [975, 560, 1], [285, 1075, 1], [575, 205, 1.100]].map((s) => star(...s)).join('');
const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="${W}" height="${P}" viewBox="0 0 ${W} ${P}"><rect width="${W}" height="${P}" fill="#8accfb"/>
<g id="puffs"></g>
${[['#6fb4e6', 206, 0.5], ['#ffffff', 192, 1], ['#ffb9cf', 172, 1], ['#ffdca6', 160, 1], ['#fff4b8', 148, 1], ['#fffaf0', 136, 1]].map(([c, w, o]) => `<path class="road" d="${d}" fill="none" stroke="${c}" stroke-width="${w}" opacity="${o}"/>`).join('')}
<path d="${d}" fill="none" stroke="#ffc96b" stroke-width="7" stroke-linecap="round" stroke-dasharray="26 34"/>
${[-P, 0, P].map((y) => `<g transform="translate(0 ${y})">${one}</g>`).join('')}</svg>`;
const browser = await chromium.launch();
const page = await browser.newPage({ viewport: { width: W, height: P }, deviceScaleFactor: 2 });
await page.setContent(`<body style="margin:0">${svg}</body>`);
// Viền mây xốp dọc hai bên đường; số cụm mỗi chu kỳ là số nguyên nên mép trên và dưới khớp nhau.
await page.evaluate(([period]) => {
  const path = document.querySelector('.road'), g = document.getElementById('puffs');
  const at = (y) => { let a = 0, b = path.getTotalLength(); for (let i = 0; i < 40; i++) { const m = (a + b) / 2; if (path.getPointAtLength(m).y < y) a = m; else b = m; } return a; };
  const start = at(0), len = at(period) - start, n = 44;
  let out = '';
  for (let i = -8; i < n + 8; i++) { const p = path.getPointAtLength(start + (len / n) * i), k = path.getPointAtLength(start + (len / n) * i + 1), nx = -(k.y - p.y), ny = k.x - p.x; for (const s of [-1, 1]) { const r = 21 + (((i % n) + n) % n % 3) * 5; out += `<circle cx="${p.x + nx * s * 90}" cy="${p.y + ny * s * 90 + 7}" r="${r}" fill="#6fb4e6" opacity=".4"/>`; } }
  for (let i = -8; i < n + 8; i++) { const p = path.getPointAtLength(start + (len / n) * i), k = path.getPointAtLength(start + (len / n) * i + 1), nx = -(k.y - p.y), ny = k.x - p.x; for (const s of [-1, 1]) { const r = 21 + (((i % n) + n) % n % 3) * 5; out += `<circle cx="${p.x + nx * s * 90}" cy="${p.y + ny * s * 90}" r="${r}" fill="#fff"/>`; } }
  g.innerHTML = out;
  const roads = document.querySelectorAll('.road'); roads[0].after(g);
}, [P]);
await page.waitForTimeout(300);
await page.screenshot({ path: process.argv[2] });
await browser.close();
