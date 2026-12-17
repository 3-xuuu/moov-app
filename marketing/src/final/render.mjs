// Render một trang HTML ra PNG. Chạy từ thư mục marketing:
//   node src/final/render.mjs <file.html> <out.png> <width> <height> [deviceScaleFactor=2] [transparent]
// In ra các ảnh lỗi và mọi phần tử chữ bị tràn (scrollWidth > clientWidth) hay xuống dòng ngoài ý muốn (data-one-line).
import { chromium } from 'playwright';
import path from 'node:path';
const [file, out, w, h, dsf = '2', bg] = process.argv.slice(2);
const browser = await chromium.launch();
const page = await browser.newPage({ viewport: { width: +w, height: +h }, deviceScaleFactor: +dsf });
await page.goto('file://' + path.resolve(file));
await page.evaluate(() => document.fonts.ready);
await page.waitForTimeout(400);
const report = await page.evaluate(() => {
  const bad = [];
  for (const i of document.images) if (!i.complete || !i.naturalWidth) bad.push('IMG ' + i.src.slice(0, 60));
  // Ảnh bị phóng to quá kích thước gốc (theo px CSS).
  for (const i of document.images) {
    const r = i.getBoundingClientRect();
    const fit = getComputedStyle(i).objectFit;
    const scale = fit === 'cover' ? Math.max(r.width / i.naturalWidth, r.height / i.naturalHeight) : Math.min(r.width / i.naturalWidth, r.height / i.naturalHeight);
    if (scale > 1.001 && i.dataset.scale !== 'ok') bad.push(`UPSCALE ${scale.toFixed(2)} ${i.alt || i.src.slice(-30)}`);
  }
  for (const el of document.querySelectorAll('[data-one-line]')) {
    const lh = parseFloat(getComputedStyle(el).lineHeight) || parseFloat(getComputedStyle(el).fontSize) * 1.2;
    if (el.getBoundingClientRect().height > lh * 1.5) bad.push('WRAP ' + el.textContent.trim().slice(0, 40));
    if (el.scrollWidth > el.clientWidth + 1) bad.push('OVERFLOW ' + el.textContent.trim().slice(0, 40));
  }
  for (const el of document.querySelectorAll('[data-fit]')) {
    const p = el.getBoundingClientRect(), c = el.closest('[data-tile]')?.getBoundingClientRect();
    if (c && (p.right > c.right + 0.5 || p.bottom > c.bottom + 0.5 || p.left < c.left - 0.5)) bad.push('OUTSIDE ' + (el.dataset.fit || el.className));
  }
  return bad;
});
for (const r of report) console.warn(r);
await page.screenshot({ path: out, omitBackground: bg === 'transparent' });
console.log('rendered', out, report.length ? `(${report.length} warnings)` : '(clean)');
await browser.close();
