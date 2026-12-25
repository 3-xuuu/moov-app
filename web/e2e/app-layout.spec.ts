import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { expect, test } from '@playwright/test';
import { DEFAULT_LAYOUT, layoutOf, move, normalizeLayout, setMenuHidden } from '../src/shared/appLayout';
import { resetRateLimits } from './devDb';
import { skipIntro, studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

type Cases = { default: unknown; cases: { name: string; input: unknown; output: object | null }[] };
const file: Cases = JSON.parse(readFileSync(join(__dirname, '../../api/src/test/resources/app-layout-cases/cases.json'), 'utf-8'));

test('luật bố cục khớp api: chạy cùng bộ ca mẫu', () => {
  expect(DEFAULT_LAYOUT).toEqual(file.default);
  expect(file.cases.length).toBeGreaterThan(20);
  for (const { name, input, output } of file.cases) {
    const expected = output === null ? null : { ...(file.default as object), ...output };
    expect(normalizeLayout(input), name).toEqual(expected);
    expect(layoutOf(input), name).toEqual(expected ?? DEFAULT_LAYOUT);
  }
});

test('move và setMenuHidden: không ra ngoài danh sách; ẩn mục thì mục rời thanh dưới, thanh không bao giờ trống', () => {
  expect(move(['a', 'b', 'c'], 'b', -1)).toEqual(['b', 'a', 'c']);
  expect(move(['a', 'b', 'c'], 'a', -1)).toEqual(['a', 'b', 'c']);
  expect(move(['a', 'b', 'c'], 'c', 1)).toEqual(['a', 'b', 'c']);
  const noArena = setMenuHidden(DEFAULT_LAYOUT, 'arena', true);
  expect(noArena.tabs).toEqual(['quests', 'shop']);
  expect(normalizeLayout(noArena)).toEqual(noArena);
  const onlyArena = setMenuHidden({ ...DEFAULT_LAYOUT, tabs: ['arena'] }, 'arena', true);
  expect(onlyArena.tabs).toEqual(['quests']);
  expect(setMenuHidden(noArena, 'arena', false).menu.hidden).toEqual([]);
});

test('chủ trung tâm chỉnh bố cục: app học sinh đổi theo ở mọi lối vào, link trực tiếp vẫn mở được', async ({ page, browser }) => {
  test.setTimeout(100_000);
  const { center, student, home } = await studentWithCourse(page, browser, 2);
  const phone = (page.viewportSize()?.width ?? 0) < 1024;
  const shot = async (target: typeof page, name: string) => {
    if (process.env.E2E_SHOT) await target.screenshot({ path: `${process.env.E2E_SHOT}-${name}-${test.info().project.name}.png` });
  };
  // Mặc định: Đấu trường có ở thanh điều hướng.
  await student.goto(home);
  const nav = student.getByRole('navigation', { name: 'Điều hướng' }).filter({ visible: true });
  await expect(nav.getByRole('link', { name: 'Đấu trường' })).toBeVisible();
  const streak = student.getByText(/kỷ lục \d+ ngày/);
  await expect(streak).toHaveCount(1);

  await page.goto(`http://${center.slug}.app.localhost:3000/admin/branding`);
  await page.getByRole('button', { name: 'Bố cục app' }).click();
  const menu = page.getByRole('region', { name: 'Menu', exact: true });
  const bar = page.getByRole('region', { name: 'Thanh dưới trên điện thoại' });
  const homeCard = page.getByRole('region', { name: 'Trang chủ', exact: true });
  await menu.getByRole('switch', { name: 'Đấu trường' }).click();
  await expect(bar.getByRole('switch', { name: 'Đấu trường' })).toHaveAttribute('aria-checked', 'false');
  await expect(bar.getByRole('switch', { name: 'Đấu trường' })).toBeDisabled();
  await bar.getByRole('switch', { name: 'Bản đồ' }).click();
  await expect(bar.getByRole('switch', { name: 'Phòng thi' })).toBeDisabled(); // đủ ba mục
  await bar.getByRole('switch', { name: 'Nhiệm vụ' }).click();
  await homeCard.getByRole('switch', { name: 'Chuỗi ngày học' }).click();
  await expect(homeCard.getByRole('switch', { name: 'Ô nhập mã' })).toHaveCount(0);
  const up = homeCard.getByRole('button', { name: 'Đưa Ô nhập mã lên' });
  await up.click();
  await up.click();
  await expect(up).toBeFocused();
  await page.getByRole('button', { name: 'Nút chỉ có số' }).click();
  await page.getByRole('button', { name: 'Thẻ rộng, đáp án hai cột' }).click();
  await shot(page, 'layout');
  await page.getByRole('button', { name: 'Lưu bố cục' }).click();
  await expect(page.getByText('Đã lưu bố cục.')).toBeVisible();
  await page.reload();
  await page.getByRole('button', { name: 'Bố cục app' }).click();
  await expect(menu.getByRole('switch', { name: 'Đấu trường' })).toHaveAttribute('aria-checked', 'false');

  await student.goto(home);
  await expect(student.getByRole('heading', { name: 'Nhiệm vụ hôm nay' })).toBeVisible();
  await expect(streak).toHaveCount(0);
  await shot(student, 'home');
  await expect(nav.getByRole('link', { name: 'Đấu trường' })).toHaveCount(0);
  if (phone) await expect(nav.getByRole('link', { name: 'Bản đồ' })).toBeVisible();
  await student.goto(`${home}/me`);
  await expect(student.getByRole('button', { name: 'Đăng xuất' })).toBeVisible();
  await expect(student.locator('a[href="/arena"]').filter({ visible: true })).toHaveCount(0);
  // Nhiệm vụ không còn ở thanh dưới thì vẫn vào được: từ Em (điện thoại) hay thanh trên (máy tính).
  await expect(student.locator('a[href="/quests"]').filter({ visible: true }).filter({ hasText: 'Nhiệm vụ' })).toHaveCount(1);
  await shot(student, 'me');
  await student.goto(`${home}/quests`);
  await expect(student.locator('a[href="/arena"]').filter({ visible: true })).toHaveCount(0);
  await student.goto(`${home}/arena`);
  await expect(student.getByRole('heading', { name: /Đấu trường/ }).first()).toBeVisible();

  await skipIntro(student);
  await student.goto(`${home}/map`);
  await expect(student.locator('.trail-node').first()).toHaveCSS('aspect-ratio', '1 / 1');
  await student.getByRole('link', { name: 'Bắt đầu học' }).click();
  const a = await student.getByText('Blue', { exact: true }).boundingBox();
  const b = await student.getByText('Green', { exact: true }).boundingBox();
  if (phone) expect(b!.y).toBeGreaterThan(a!.y);
  else expect(b!.y).toBeCloseTo(a!.y, 0);
  await shot(student, 'wide');

  await page.getByRole('button', { name: 'Về mặc định' }).click();
  await page.getByRole('button', { name: 'Lưu bố cục' }).click();
  await expect(page.getByText('Đã lưu bố cục.')).toBeVisible();
  await student.goto(home);
  await expect(nav.getByRole('link', { name: 'Đấu trường' })).toBeVisible();
  await student.context().close();
});

test('tải lại ngầm bị lỗi không xoá bản nháp; ẩn Sổ từ thì nhiệm vụ ôn từ không dẫn vào Sổ từ', async ({ page, browser }) => {
  test.setTimeout(100_000);
  const { center, student, home } = await studentWithCourse(page, browser, 1);
  // Nhiệm vụ ôn từ chỉ có khi khoá có từ vựng: sửa phản hồi cho nhanh, luật nằm ở web.
  await student.route('**/api/student/quests', async (route) => {
    const response = await route.fetch();
    const board = await response.json();
    board.quests = [{ ...board.quests[0], kind: 'REVIEW_WRONG_WORDS', progress: 0, completed: false, claimed: false }];
    await route.fulfill({ response, json: board });
  });
  await student.goto(`${home}/quests`);
  const go = student.getByRole('main').locator('a[href^="/vocab?filter=WRONG"]').filter({ hasText: 'Đi làm' });
  await expect(go).toBeVisible();

  await page.clock.install();
  await page.goto(`http://${center.slug}.app.localhost:3000/admin/branding`);
  await page.getByRole('button', { name: 'Bố cục app' }).click();
  const vocab = page.getByRole('region', { name: 'Menu', exact: true }).getByRole('switch', { name: 'Sổ từ' });
  await vocab.click();
  // Quá hạn cache rồi rớt mạng và có lại: TanStack tự tải lại, api lỗi.
  let failed = 0;
  await page.route('**/api/admin/branding**', async (route) => {
    failed += 1;
    await route.fulfill({ status: 502, contentType: 'application/json', body: '{}' });
  });
  await page.clock.fastForward(60_000);
  await page.context().setOffline(true);
  await page.context().setOffline(false);
  await expect.poll(() => failed).toBeGreaterThanOrEqual(2);
  // Cho các lượt thử lại chạy hết để query chuyển sang trạng thái lỗi.
  for (let i = 0; i < 6; i += 1) {
    await page.clock.fastForward(10_000);
    await page.waitForTimeout(200);
  }
  await expect(vocab).toHaveAttribute('aria-checked', 'false');
  await page.unroute('**/api/admin/branding**');
  await page.getByRole('button', { name: 'Lưu bố cục' }).click();
  await expect(page.getByText('Đã lưu bố cục.')).toBeVisible();

  await student.reload();
  await expect(student.getByRole('heading', { name: 'Nhiệm vụ hôm nay' }).first()).toBeVisible();
  await expect(student.getByRole('main').getByText(/từ/i).first()).toBeVisible();
  await expect(student.locator('a[href^="/vocab"]').filter({ visible: true })).toHaveCount(0);
  await student.context().close();
});
