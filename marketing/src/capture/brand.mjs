import { request } from 'playwright';
import { readFileSync } from 'node:fs';
const d = JSON.parse(readFileSync('demo.json', 'utf8'));
const origin = `http://${d.slug}.app.localhost:3000`;
const r = await request.newContext({ baseURL: origin, extraHTTPHeaders: { Origin: origin } });
let res = await r.post('/api/auth/login', { data: { email: d.owner, password: d.password } }); console.log('login', res.status());
res = await r.put('/api/admin/branding', { data: { appName: 'Bé Vui Học', hideMoovBadge: false, greeting: 'Chào em! Hôm nay mình khám phá gì nào?', mascot: 'robot', billingCountry: 'VN', locale: 'vi' } }); console.log('brand', res.status(), (await res.text()).slice(0,200));
res = await r.put('/api/admin/branding/logo', { multipart: { file: { name: 'logo.png', mimeType: 'image/png', buffer: readFileSync('logo-bevuihoc.png') } } }); console.log('logo', res.status(), (await res.text()).slice(0,200));
