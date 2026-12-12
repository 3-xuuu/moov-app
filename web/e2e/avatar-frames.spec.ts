import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { expect, test } from '@playwright/test';
import { FRAME_GEOMETRY, frameBox } from '../src/features/student/ui/hub/frameGeometry';

test('mọi khung avatar trong cửa hàng đều có số đo lỗ (thiếu thì khung không hiện)', () => {
  const shop = readFileSync(join(__dirname, '../src/features/student/ui/hub/shop.ts'), 'utf-8');
  const frames = [...shop.matchAll(/'(frame-[a-z0-9-]+)'/g)].map((m) => m[1]);
  expect(frames.length).toBeGreaterThan(0);
  for (const key of new Set(frames)) {
    expect(FRAME_GEOMETRY[key], `thiếu số đo lỗ cho ${key}: đo lỗ trong suốt của ảnh rồi thêm vào FRAME_GEOMETRY`).toBeTruthy();
  }
});

test('lỗ khung trùng tâm avatar và nhỏ hơn avatar 5%', () => {
  for (const [key, g] of Object.entries(FRAME_GEOMETRY)) {
    for (const size of [40, 56, 112]) {
      const box = frameBox(key, size)!;
      const scale = box.width / g.w;
      expect(box.left + g.cx * box.width).toBeCloseTo(size / 2, 5);
      expect(box.top + g.cy * box.height).toBeCloseTo(size / 2, 5);
      expect(g.hole * scale).toBeCloseTo(size * 0.95, 5);
    }
  }
  expect(frameBox('khong-co', 56)).toBeNull();
});
