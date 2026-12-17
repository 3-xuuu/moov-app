import { chromium } from 'playwright';
import { readFileSync } from 'node:fs';
const d = JSON.parse(readFileSync('demo.json', 'utf8'));
const origin = `http://${d.slug}.app.localhost:3000`;
const browser = await chromium.launch();
const hide = (p) => p.addStyleTag({ content: 'nextjs-portal{display:none!important}' });
// phone, logged out: activation
let ctx = await browser.newContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 3, locale: 'vi-VN', isMobile: true, hasTouch: true, reducedMotion: 'reduce' });
let p = await ctx.newPage();
await p.goto(`${origin}/activate?code=${d.freeCode}`, { waitUntil: 'load' }); await hide(p); await p.waitForTimeout(4000);
await p.screenshot({ path: 'raw/activate.png' });
await p.goto(`http://app.localhost:3000/`, { waitUntil: 'load' }); await hide(p); await p.waitForTimeout(4000);
await p.screenshot({ path: 'raw/landing-phone.png' });
await ctx.close();
// desktop
ctx = await browser.newContext({ viewport: { width: 1440, height: 900 }, deviceScaleFactor: 2, locale: 'vi-VN', reducedMotion: 'reduce' });
p = await ctx.newPage();
await p.goto(`http://app.localhost:3000/`, { waitUntil: 'load' }); await hide(p); await p.waitForTimeout(4000);
await p.screenshot({ path: 'raw/landing-desktop.png' });
await p.goto(`http://app.localhost:3000/educators`, { waitUntil: 'load' }); await hide(p); await p.waitForTimeout(4000);
await p.screenshot({ path: 'raw/educators-desktop.png' });
const r = await p.request.post(`${origin}/api/auth/login`, { headers: { Origin: origin }, data: { email: d.owner, password: d.password } });
console.log('login', r.status());
for (const [name, path] of [['admin-home', '/admin'], ['admin-course', `/admin/courses/${d.courseId}`], ['admin-codes', '/admin/codes'], ['admin-students', '/admin/students'], ['admin-branding', '/admin/branding']]) {
  await p.goto(`${origin}${path}`, { waitUntil: 'load' }); await hide(p); await p.waitForTimeout(4000);
  await p.screenshot({ path: `raw/${name}.png` }); console.log(name, p.url());
}
await browser.close();
