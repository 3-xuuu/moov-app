import { chromium } from 'playwright';
import { readFileSync } from 'node:fs';
const d = JSON.parse(readFileSync('demo.json', 'utf8'));
const state = 'state-SócNhí.json';
const browser = await chromium.launch();
const ctx = await browser.newContext({ storageState: state, viewport: { width: 390, height: 844 }, deviceScaleFactor: 3, locale: 'vi-VN', isMobile: true, hasTouch: true, reducedMotion: 'reduce' });
const page = await ctx.newPage();
const hide = () => page.addStyleTag({ content: 'nextjs-portal{display:none!important}' });
await page.goto(`http://${d.slug}.app.localhost:3000/courses/${d.courseId}/lessons/${d.lessons[4].id}`, { waitUntil: 'networkidle' });
await hide(); await page.waitForTimeout(2500);
await page.screenshot({ path: 'raw/lesson-q.png' });
console.log((await page.getByRole('button').allInnerTexts()).join(' | '));
const pairs = [['ball','quả bóng'],['teddy bear','gấu bông'],['kite','cái diều'],['robot','người máy']];
for (const [k,[l,r]] of pairs.entries()) {
  await page.getByRole('button', { name: l, exact: true }).click();
  await page.getByRole('button', { name: r, exact: true }).click();
  await page.waitForTimeout(400);
  if (k === 1) await page.screenshot({ path: 'raw/match-mid.png' });
}
await page.waitForTimeout(500);
await page.screenshot({ path: 'raw/lesson-picked.png' });
console.log((await page.getByRole('button').allInnerTexts()).join(' | '));
await page.getByRole('button', { name: /Kiểm tra|Nộp|Trả lời/ }).first().click();
await page.waitForTimeout(2500);
await page.screenshot({ path: 'raw/lesson-correct.png' });
await ctx.storageState({ path: state });
await browser.close();
