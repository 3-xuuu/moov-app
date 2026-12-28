// Kiểm phần thuần của ngôn ngữ giao diện (B29): đọc Accept-Language, rút về vi/en, bù chuỗi thiếu bằng tiếng Anh.
// Chạy: npm run test:unit (Node 22, tự bỏ kiểu của file .ts).
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { fromAcceptLanguage, htmlLang, LANGUAGES, localeTag, locales, viOrEn } from '../src/i18n/config.ts';
import { withFallback } from '../src/i18n/messages.ts';

test('simplified Chinese goes to zh, Taiwan, Hong Kong, Macau and traditional script go to English', () => {
  for (const tag of ['zh', 'zh-CN', 'zh-SG', 'zh-Hans', 'zh-Hans-CN', 'zh-Hans-HK', 'ZH-cn']) assert.equal(fromAcceptLanguage(tag), 'zh', tag);
  for (const tag of ['zh-TW', 'zh-HK', 'zh-MO', 'zh-Hant', 'zh-Hant-CN']) assert.equal(fromAcceptLanguage(tag), 'en', tag);
});

test('the browser order and q values decide', () => {
  assert.equal(fromAcceptLanguage('de-DE,de;q=0.9,fr;q=0.8,en;q=0.7'), 'fr');
  assert.equal(fromAcceptLanguage('es-419,es;q=0.9,en;q=0.8'), 'es');
  assert.equal(fromAcceptLanguage('en;q=0.5, id-ID'), 'id');
  assert.equal(fromAcceptLanguage('in-ID'), 'id');
  assert.equal(fromAcceptLanguage('zh-TW,zh;q=0.9'), 'en');
  assert.equal(fromAcceptLanguage('fr;q=0, vi;q=0.3'), 'vi');
});

test('unsupported and three letter codes do not match a two letter prefix', () => {
  for (const header of ['', '*', 'de-DE', 'fil-PH', 'vie', 'eng', 'frr', 'est', 'idn', 'zha']) assert.equal(fromAcceptLanguage(header), null, header);
});

test('only Vietnamese stays Vietnamese where just vi and en exist', () => {
  assert.equal(viOrEn('vi'), 'vi');
  for (const locale of ['en', 'zh', 'fr', 'es', 'id']) assert.equal(viOrEn(locale), 'en', locale);
});

test('every language has a name and a tag', () => {
  assert.deepEqual(Object.keys(LANGUAGES), [...locales]);
  assert.equal(localeTag('zh'), 'zh-CN');
  assert.equal(localeTag('xx'), 'en-US');
  assert.equal(htmlLang('zh'), 'zh-CN');
  assert.equal(htmlLang('fr'), 'fr');
});

test('missing keys come from English, translated keys win, and the merge happens once', () => {
  const en = { a: { b: 'B', c: 'C' }, d: 'D' };
  const fr = { a: { c: 'C fr' } };
  const result = withFallback(en, fr);
  assert.deepEqual(result, { a: { b: 'B', c: 'C fr' }, d: 'D' });
  assert.equal(withFallback(en, fr), result);
  assert.deepEqual(en, { a: { b: 'B', c: 'C' }, d: 'D' });
  // Hot reload: file đổi là object mới.
  assert.notEqual(withFallback(en, { ...fr }), result);
  assert.notEqual(withFallback({ ...en }, fr), result);
});
