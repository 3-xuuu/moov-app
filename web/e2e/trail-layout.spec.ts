import { expect, test } from '@playwright/test';
import { crowded, fitsZoom, layoutTrail, nameSpot, nodeState } from '../src/features/student/ui/map/trail/layout';
import { TRAIL_TEMPLATES } from '../src/shared/worldScene';

const pins: [number, number][] = [
  [500, 125],
  [600, 375],
  [400, 625],
  [550, 875],
];

test('chấm đặt theo thứ tự và ảnh lặp lại khi hết chấm', () => {
  const { tiles, nodes } = layoutTrail(6, pins);
  expect(tiles).toBe(2);
  expect(nodes.map((n) => n.tile)).toEqual([0, 0, 0, 0, 1, 1]);
  expect(nodes[0]).toMatchObject({ x: 50, y: 6.25 });
  // Bài 5 dùng lại chấm 1 ở ảnh thứ hai: y = (1 + 0.125) / 2.
  expect(nodes[4]).toMatchObject({ x: 50, y: 56.25 });
  expect(nodes[5]!.x).toBe(60);
});

test('một ảnh đủ chỗ thì không lặp; không bài hay không chấm thì rỗng', () => {
  expect(layoutTrail(3, pins).tiles).toBe(1);
  expect(layoutTrail(4, pins).tiles).toBe(1);
  expect(layoutTrail(5, pins).tiles).toBe(2);
  expect(layoutTrail(0, pins).nodes).toEqual([]);
  expect(layoutTrail(5, []).nodes).toEqual([]);
});

test('mọi mẫu của Moov đủ chỗ cho bảng tên ở điện thoại nhỏ, tablet, máy tính; chấm quá sát thì đổi sang nút tròn', () => {
  expect(Object.keys(TRAIL_TEMPLATES).filter((slug) => !slug.endsWith('-h')).sort()).toEqual(['castle', 'ice', 'jungle', 'ocean', 'pyramid', 'robot', 'sky', 'space']);
  for (const [slug, { tile }] of Object.entries(TRAIL_TEMPLATES)) {
    const horizontal = tile.dir === 'h';
    if (!horizontal) expect(fitsZoom(tile.pins), slug).toBe(true);
    // Đi dọc: bề ngang bản đồ (điện thoại 320 px phóng 1,25 lần là 400). Đi ngang: chiều cao khung.
    for (const across of horizontal ? [480, 844, 1080] : [400, 488, 820, 1440, 2560]) expect(crowded(tile.pins, tile.ratio, horizontal, across), `${slug} ở ${across}`).toBe(false);
  }
  // Mười hai chấm trên một ảnh, hay hai chấm cách nhau 5% chiều cao: bảng tên đè nhau.
  const dense = Array.from({ length: 12 }, (_, i): [number, number] => [500, 40 + i * 80]);
  expect(crowded(dense, [1024, 1184], false, 488)).toBe(true);
  expect(crowded([[500, 500], [520, 550]], [1024, 1184], false, 1440)).toBe(true);
  // Chấm cuối ảnh này sát chấm đầu của ảnh lặp lại.
  expect(crowded([[500, 20], [500, 980]], [1024, 1184], false, 488)).toBe(true);
  // Chấm sát mép bị đẩy vào trong khi vẽ: xét chỗ vẽ, không xét chấm gốc.
  expect(crowded([[60, 200], [350, 220]], [1024, 1184], false, 390)).toBe(true);
  // Đi ngang: hai chấm sát đáy và lệch cao thấp bị đẩy về cùng một mức, khỏi nằm dưới nút ở đáy.
  expect(crowded([[400, 780], [520, 980]], [1184, 1024], true, 480)).toBe(true);
});

test('điện thoại chỉ phóng bản đồ khi không chấm nào rơi vào phần bị cắt', () => {
  expect(fitsZoom([[270, 100], [730, 900]])).toBe(true);
  expect(fitsZoom([[500, 100], [120, 900]])).toBe(false);
});

test('tên bài cạnh nút tròn: phía ngoài nếu đủ chỗ, không thì sang bên rộng hơn, không bao giờ ra khỏi màn hình', () => {
  // Điện thoại 390 px, bản đồ phóng 1,25 lần: còn thấy 390 trong 488 px.
  expect(nameSpot(56, 488, 390)).toMatchObject({ side: 'right', outer: true });
  expect(nameSpot(70, 488, 390)).toMatchObject({ side: 'left', outer: false });
  expect(nameSpot(30, 488, 390)).toMatchObject({ side: 'right', outer: false });
  for (const [across, visible] of [[400, 320], [488, 390], [390, 390], [820, 820], [1440, 1440]] as const) {
    for (let x = 0; x <= 100; x += 5) {
      if (visible < across && (x < 27 || x > 73)) continue; // Có chấm ngoài khoảng này thì bản đồ không phóng (`fitsZoom`).
      const { side, width } = nameSpot(x, across, visible);
      expect(width, `x=${x} bản đồ ${across}`).toBeGreaterThanOrEqual(90);
      const cut = (across - visible) / 2;
      const inset = Math.max(114, Math.min(250, across * 0.19)) * 0.57;
      const centre = Math.max(inset, Math.min(across - inset, (x / 100) * across));
      const edge = Math.max(56, Math.min(110, across * 0.13)) / 2 + 6 + width;
      expect(side === 'right' ? centre + edge <= across - cut : centre - edge >= cut, `x=${x} bản đồ ${across}`).toBe(true);
    }
  }
});

test('trạng thái bài: khoá mềm', () => {
  const base = { done: false, isCurrent: false, currentNumber: 3, activitiesDone: 0 };
  expect(nodeState({ ...base, number: 3, isCurrent: true })).toBe('current');
  expect(nodeState({ ...base, number: 2, done: true })).toBe('done');
  expect(nodeState({ ...base, number: 5 })).toBe('locked');
  expect(nodeState({ ...base, number: 5, activitiesDone: 1 })).toBe('open');
  expect(nodeState({ ...base, number: 1 })).toBe('open');
  expect(nodeState({ ...base, number: 9, currentNumber: null })).toBe('open');
});

test('đi ngang: các ảnh xếp ngang, x chạy dọc theo đường, y là vị trí trên đường', () => {
  const horizontal: [number, number][] = [[125, 480], [375, 400], [625, 550], [875, 450]];
  const { tiles, nodes } = layoutTrail(6, horizontal, true);
  expect(tiles).toBe(2);
  expect(nodes[0]).toMatchObject({ x: 6.25, y: 48 });
  // Bài 5 dùng lại chấm 1 ở ảnh thứ hai: x = (1 + 0.125) / 2.
  expect(nodes[4]).toMatchObject({ x: 56.25, y: 48 });
  expect(nodes[5]!.y).toBe(40);
});
