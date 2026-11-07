// Usage: node shot.mjs file.html outdir -> một PNG cho mỗi .frame (tên theo data-name)
import { chromium } from '/data/projects/source/moovpark/moov-app/web/node_modules/playwright/index.mjs';
const [file, outdir] = process.argv.slice(2);
const b = await chromium.launch();
const p = await b.newPage({ viewport: { width: 1600, height: 1000 }, deviceScaleFactor: 1 });
await p.goto('file://' + file);
await p.evaluate(() => document.fonts.ready);
const frames = await p.$$('.frame');
for (const [i, f] of frames.entries()) {
  const n = (await f.getAttribute('data-name')) || String(i);
  await f.screenshot({ path: `${outdir}/${String(i).padStart(2, '0')}-${n.replace(/[^\w-]+/g, '_')}.png` });
}
console.log(frames.length, 'frames');
await b.close();
