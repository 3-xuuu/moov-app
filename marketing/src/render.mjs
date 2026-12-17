// Render các phương án ra PNG (deviceScaleFactor 2). Chạy: node src/render.mjs [a b c] (từ thư mục marketing, cần playwright).
import { chromium } from 'playwright';
import { fileURLToPath } from 'node:url';
import path from 'node:path';
const root = path.dirname(path.dirname(fileURLToPath(import.meta.url)));
const ids = process.argv.slice(2).length ? process.argv.slice(2) : ['a', 'b', 'c'];
const browser = await chromium.launch();
const page = await browser.newPage({ viewport: { width: 1920, height: 1080 }, deviceScaleFactor: 2 });
for (const id of ids) {
  await page.goto('file://' + path.join(root, `option-${id}.html`));
  await page.evaluate(() => document.fonts.ready);
  await page.waitForTimeout(300);
  const missing = await page.evaluate(() => [...document.images].filter((i) => !i.complete || !i.naturalWidth).map((i) => i.src));
  if (missing.length) console.warn('MISSING', missing);
  await page.screenshot({ path: path.join(root, 'output', `option-${id}-1920x1080.png`) });
  console.log('rendered', id);
}
await browser.close();
