// node shoot.mjs <stateName> <outDir> <name>=<path> ... ; viewport 390x844, DSF 3; saves state back (refresh token rotates)
import { chromium } from 'playwright';
const [state, out, ...shots] = process.argv.slice(2);
const slug = JSON.parse((await import('node:fs')).readFileSync('demo.json','utf8')).slug;
const browser = await chromium.launch();
const ctx = await browser.newContext({ storageState: `${state}`, viewport: { width: 390, height: 844 }, deviceScaleFactor: 3, locale: 'vi-VN', isMobile: true, hasTouch: true, reducedMotion: 'reduce' });
const page = await ctx.newPage();
for (const s of shots) {
  const [name, path] = s.split('=');
  await page.goto(`http://${slug}.app.localhost:3000${path}`, { waitUntil: 'networkidle' });
  await page.addStyleTag({ content: 'nextjs-portal{display:none!important}' });
  const later = page.getByRole('button', { name: 'Để sau' });
  if (await later.isVisible().catch(() => false)) { await later.click(); await page.waitForTimeout(500); }
  await page.waitForTimeout(2500);
  await page.screenshot({ path: `${out}/${name}.png` });
  console.log('shot', name, page.url());
}
await ctx.storageState({ path: state });
await browser.close();
