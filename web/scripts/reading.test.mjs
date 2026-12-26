// Luật "câu ngắn hay đoạn dài" của bài đọc to: phải khớp ReadingTextTest.java ở api (cùng các ca biên).
// Chạy: npm run test:unit (Node 22, tự bỏ kiểu của file .ts).
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { isLongReading, readingWords } from '../src/features/activities/speaking/reading.ts';

test('đếm từ: dấu nháy ở giữa không tách từ, số và dấu câu không phải từ', () => {
  assert.equal(readingWords("Don't stop, it\u2019s 3 o'clock!"), 4);
  assert.equal(readingWords(' '), 0);
});

test('đoạn dài khi trên 200 ký tự hoặc trên 60 từ', () => {
  assert.equal(isLongReading('x'.repeat(200)), false);
  assert.equal(isLongReading('x'.repeat(201)), true);
  assert.equal(isLongReading('a '.repeat(60)), false);
  assert.equal(isLongReading('a '.repeat(61)), true);
  // Ký tự ngoài BMP tính là một, như api.
  assert.equal(isLongReading('\u{1F600}'.repeat(200)), false);
});
