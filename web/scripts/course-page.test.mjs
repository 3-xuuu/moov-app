// Kiểm phần thuần của trang khoá cho khách toàn cầu (B29 L6): `?lang=` (canonical, hreflang, đổi ngôn ngữ) và form tư vấn.
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { inquiryProblems, isInVietnam, normalizePhone } from '../src/features/public-site/courses/inquiry.ts';
import { langAlternates, ogLocale, urlLocale, withoutLang } from '../src/i18n/config.ts';

test('?lang= only works on public site pages and only with a known language', () => {
  for (const path of ['/', '/parents', '/parents/abc/courses/scratch-jr', '/worlds/space', '/educators/pricing', '/terms', '/privacy', '/start', '/contact']) assert.equal(urlLocale(path, 'fr'), 'fr', path);
  for (const path of ['/login', '/register', '/moov-admin', '/verify/ABC', '/parentsx', '/activate']) assert.equal(urlLocale(path, 'fr'), null, path);
  for (const value of [null, '', 'de', 'zh-Hans', 'FR']) assert.equal(urlLocale('/parents', value), null, String(value));
});

test('canonical follows the address, hreflang lists six languages plus x-default', () => {
  assert.equal(langAlternates('/parents', null).canonical, '/parents');
  assert.equal(langAlternates('/parents', 'zh').canonical, '/parents?lang=zh');
  const { languages } = langAlternates('/parents', null);
  assert.deepEqual(Object.keys(languages), ['vi', 'en', 'zh-Hans', 'fr', 'es', 'id', 'x-default']);
  assert.equal(languages['zh-Hans'], '/parents?lang=zh');
  assert.equal(languages['x-default'], '/parents');
});

test('legal pages only have vi and en', () => {
  const { canonical, languages } = langAlternates('/terms', 'fr', ['vi', 'en']);
  assert.equal(canonical, '/terms?lang=en');
  assert.deepEqual(Object.keys(languages), ['vi', 'en', 'x-default']);
  assert.equal(langAlternates('/terms', 'vi', ['vi', 'en']).canonical, '/terms?lang=vi');
});

test('og:locale', () => {
  assert.equal(ogLocale('fr'), 'fr_FR');
  assert.equal(ogLocale('zh'), 'zh_CN');
});

test('switching language drops lang and keeps the other parameters', () => {
  assert.equal(withoutLang('/parents/a', '?lang=fr&country=FR'), '/parents/a?country=FR');
  assert.equal(withoutLang('/parents/a', '?lang=fr'), '/parents/a');
  assert.equal(withoutLang('/parents/a', '?country=FR'), null);
});

test('Zalo and local numbers are for visitors in Vietnam', () => {
  assert.equal(isInVietnam('VN', 'en'), true);
  assert.equal(isInVietnam('', 'vi'), true);
  assert.equal(isInVietnam('', 'en'), false);
  assert.equal(isInVietnam('US', 'vi'), false);
});

test('phone: E.164 everywhere, national format only for Vietnam', () => {
  assert.equal(normalizePhone('+33 6 12 34 56 78', false), '+33612345678');
  assert.equal(normalizePhone('0033 6.12.34.56.78', false), '+33612345678');
  assert.equal(normalizePhone('0912 345 678', true), '0912345678');
  assert.equal(normalizePhone('84912345678', true), '84912345678');
  // Di động Pháp viết trong nước trùng dạng số Việt Nam: khách nước khác phải ghi mã nước.
  assert.equal(normalizePhone('07 12 34 56 78', false), null);
  for (const bad of ['', '12345', '+0912345678', '+1234567890123456', '0212345678', 'abc']) assert.equal(normalizePhone(bad, true), null, bad);
});

test('inquiry needs a name, an age and at least one of email or phone', () => {
  const ok = { parentName: 'Ann', email: 'a@b.co', phone: '', childAge: '8' };
  assert.deepEqual(inquiryProblems(ok, false), {});
  assert.deepEqual(inquiryProblems({ ...ok, email: '', phone: '+1 415 555 2671' }, false), {});
  assert.deepEqual(inquiryProblems({ ...ok, email: '' }, false), { email: 'contact', phone: 'contact' });
  assert.deepEqual(inquiryProblems({ parentName: ' a ', email: 'a@b', phone: '123', childAge: '2' }, false), { parentName: 'name', email: 'email', phone: 'phone', childAge: 'age' });
  assert.deepEqual(inquiryProblems({ ...ok, childAge: '' }, false), { childAge: 'age' });
});
