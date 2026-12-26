// Kiểm phần thuần của việc giáo viên tự thu giọng mẫu: header WAV, cắt giá trị, tên file.
// Chạy: npm run test:unit (Node 22, tự bỏ kiểu của file .ts).
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { encodeWav, fileNamePart, WAV_RATE } from '../src/features/activities/speaking/wav.ts';

const ascii = (buffer, offset, length) => String.fromCharCode(...new Uint8Array(buffer, offset, length));

test('the header says RIFF WAVE, PCM, one channel, 24000 Hz, 16 bit, with the right lengths', () => {
  const buffer = encodeWav(new Float32Array(100), WAV_RATE);
  const view = new DataView(buffer);
  assert.equal(buffer.byteLength, 244);
  assert.equal(ascii(buffer, 0, 4), 'RIFF');
  assert.equal(view.getUint32(4, true), 236);
  assert.equal(ascii(buffer, 8, 8), 'WAVEfmt ');
  assert.equal(view.getUint32(16, true), 16);
  assert.equal(view.getUint16(20, true), 1); // PCM
  assert.equal(view.getUint16(22, true), 1); // mono
  assert.equal(view.getUint32(24, true), 24000);
  assert.equal(view.getUint32(28, true), 48000);
  assert.equal(view.getUint16(32, true), 2);
  assert.equal(view.getUint16(34, true), 16);
  assert.equal(ascii(buffer, 36, 4), 'data');
  assert.equal(view.getUint32(40, true), 200);
});

test('samples are written little endian and clipped to -1..1', () => {
  const buffer = encodeWav(Float32Array.from([0, 0.5, -0.5, 1, -1, 2, -3, NaN]), WAV_RATE);
  const view = new DataView(buffer);
  const written = Array.from({ length: 8 }, (_, i) => view.getInt16(44 + i * 2, true));
  assert.deepEqual(written, [0, 16384, -16384, 32767, -32768, 32767, -32768, 0]);
});

test('an empty recording is still a valid file', () => {
  const view = new DataView(encodeWav(new Float32Array(0), WAV_RATE));
  assert.equal(view.byteLength, 44);
  assert.equal(view.getUint32(40, true), 0);
});

test('the file name keeps the first 40 characters and drops what a file name cannot hold', () => {
  assert.equal(fileNamePart('The giraffe is tall'), 'The giraffe is tall');
  assert.equal(fileNamePart('Is it a "cat/dog"?\n Yes: <it> is|*.'), 'Is it a cat dog Yes it is');
  assert.equal(fileNamePart('a'.repeat(60)), 'a'.repeat(40));
  assert.equal(fileNamePart(`${'a'.repeat(39)}😀bc`), `${'a'.repeat(39)}😀`);
  assert.equal(fileNamePart(' ?? '), '');
});
