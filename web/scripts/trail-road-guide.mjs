/**
 * Vẽ khuôn con đường của ảnh map mới (Nhóm 14, U3) để đưa cho AI vẽ cảnh quanh nó, và in vị trí chấm bài (phần nghìn của ảnh ĐÃ cắt 96 hàng nối mép).
 * Một chu kỳ cao 1440: cua phải ở mép trên, cua trái ở giữa; mép ảnh rơi đúng chỗ đường chạy thẳng đứng nên dễ nối. Ảnh ra 1024x1536 (thêm 96 hàng để `build-trail-tile.py` trộn).
 * Dùng: node scripts/trail-road-guide.mjs <ra.png>
 */
import { chromium } from 'playwright';

const W = 1024, PERIOD = 1440, H = PERIOD + 96, ROAD = 170, PINS = 6;
const right = W * 0.75, mid = W / 2, left = W * 0.25, q = PERIOD / 4;
let d = `M${right},${-PERIOD}`;
for (let top = -PERIOD; top < H; top += PERIOD) {
  d += ` C${right},${top + q * 0.62} ${(right + mid) / 2},${top + q} ${mid},${top + q}`;
  d += ` C${(left + mid) / 2},${top + q} ${left},${top + q * 1.38} ${left},${top + 2 * q}`;
  d += ` C${left},${top + q * 2.62} ${(left + mid) / 2},${top + 3 * q} ${mid},${top + 3 * q}`;
  d += ` C${(right + mid) / 2},${top + 3 * q} ${right},${top + q * 3.38} ${right},${top + 4 * q}`;
}
const line = (color, width, dash = '') => `<path d="${d}" fill="none" stroke="${color}" stroke-width="${width}" stroke-dasharray="${dash}"/>`;
const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="${W}" height="${H}" viewBox="0 0 ${W} ${H}"><rect width="${W}" height="${H}" fill="#a9cdf0"/>${line('#fff', ROAD + 16)}${line('#8b98a8', ROAD)}${line('#ffd45c', 7, '30 26')}</svg>`;
const browser = await chromium.launch();
const page = await browser.newPage({ viewport: { width: W, height: H } });
await page.setContent(`<body style="margin:0">${svg}</body>`);
await page.screenshot({ path: process.argv[2] });
// Chấm cách đều theo CHIỀU DÀI đường, không theo chiều cao: chỗ cua không bị chấm dồn sát nhau.
const pins = await page.evaluate(([period, count, width]) => {
  const path = document.querySelector('path');
  const at = (y) => { let a = 0, b = path.getTotalLength(); for (let i = 0; i < 40; i++) { const m = (a + b) / 2; if (path.getPointAtLength(m).y < y) a = m; else b = m; } return a; };
  const start = at(0), step = (at(period) - start) / count;
  return Array.from({ length: count }, (_, i) => { const p = path.getPointAtLength(start + step * (i + 0.5)); return [Math.round((p.x / width) * 1000), Math.round((p.y / period) * 1000)]; });
}, [PERIOD, PINS, W]);
console.log(JSON.stringify({ ratio: [W, PERIOD], pins }));
await browser.close();
