// Render bản v2 ra PNG (deviceScaleFactor 2) và báo ảnh nào bị phóng to quá độ phân giải gốc.
// Chạy từ thư mục marketing: node src/render-v2.mjs option-a option-b option-c thumbnails
import { chromium } from 'playwright';
import { fileURLToPath } from 'node:url';
import path from 'node:path';
const root = path.dirname(path.dirname(fileURLToPath(import.meta.url)));
const DSF = 2;
const names = process.argv.slice(2).length ? process.argv.slice(2) : ['option-a', 'option-b', 'option-c'];
const browser = await chromium.launch();
const page = await browser.newPage({ viewport: { width: 1920, height: 1080 }, deviceScaleFactor: DSF });
for (const name of names) {
  await page.goto('file://' + path.join(root, 'v2', `${name}.html`));
  await page.evaluate(() => document.fonts.ready);
  await page.waitForTimeout(400);
  const report = await page.evaluate((dsf) => {
    const out = { missing: [], upscaled: [], overflow: [] };
    for (const img of document.images) {
      if (!img.complete || !img.naturalWidth) { out.missing.push(img.src); continue; }
      const r = img.getBoundingClientRect();
      // object-fit: cover dùng tỉ lệ lớn hơn của hai chiều.
      const scale = Math.max((r.width * dsf) / img.naturalWidth, (r.height * dsf) / img.naturalHeight);
      if (scale > 1.02) out.upscaled.push(`${img.src.split('/').pop()} x${scale.toFixed(2)}`);
    }
    // Chữ tràn khỏi hộp của nó (nhãn, nút xuống dòng hay bị cắt).
    for (const el of document.querySelectorAll('[data-oneline]')) {
      if (el.scrollWidth > el.clientWidth + 1 || el.getClientRects().length > 1 || el.offsetHeight > parseFloat(getComputedStyle(el).lineHeight) * 1.6 + 40) out.overflow.push(el.textContent.trim().slice(0, 40));
    }
    return out;
  }, DSF);
  for (const [k, v] of Object.entries(report)) if (v.length) console.warn(name, k.toUpperCase(), v.join(' | '));
  await page.screenshot({ path: path.join(root, 'output', 'v2', `${name}.png`) });
  console.log('rendered', name);
}
await browser.close();
