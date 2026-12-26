import { expect, test, type Page } from '@playwright/test';
import { introHash, isStory, hasStages, splitScenes, stageOf } from '../src/features/activities/story/scenes';
import { parseActivity, type Block } from '../src/features/activities/types';
import { introOf, readIntroSeen, writeIntroSeen } from '../src/features/student/ui/intro/frames';
import { resetRateLimits } from './devDb';
import { studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

const say = (text: string, mood: Extract<Block, { type: 'SAY' }>['mood'] = 'HAPPY'): Block => ({ type: 'SAY', text, mood });
const step = (text: string): Block => ({ type: 'STEP', text });
const text = (markdown: string): Block => ({ type: 'TEXT', markdown });

// ── Hàm thuần: không cần trình duyệt, api hay đăng nhập ──────────────────────────────────────────

test('splitScenes: SAY mở màn mới, khối đứng sau thuộc màn đó, STEP mỗi bước một màn', () => {
  const scenes = splitScenes([text('mở'), say('A'), text('a1'), text('a2'), say('B', 'EXCITED'), step('s1'), step('s2'), text('sau bước'), say('C')]);
  expect(scenes.map((s) => s.kind)).toEqual(['plain', 'say', 'say', 'step', 'step', 'plain', 'say']);
  expect(scenes[0]).toMatchObject({ kind: 'plain', blocks: [{ type: 'TEXT' }] });
  expect(scenes[1]).toMatchObject({ kind: 'say', say: { text: 'A' }, blocks: [{ markdown: 'a1' }, { markdown: 'a2' }] });
  expect(scenes[2]).toMatchObject({ kind: 'say', say: { text: 'B', mood: 'EXCITED' }, blocks: [] });
  // Dãy STEP liền nhau đánh số 1/2, 2/2; khối chữ sau dãy bước là màn riêng chứ không dính vào bước.
  expect(scenes[3]).toMatchObject({ kind: 'step', n: 1, of: 2 });
  expect(scenes[4]).toMatchObject({ kind: 'step', n: 2, of: 2 });
  expect(scenes[5]).toMatchObject({ kind: 'plain', blocks: [{ markdown: 'sau bước' }] });
});

test('splitScenes: trang chỉ có STEP, hai dãy STEP cách nhau bởi SAY, trang rỗng', () => {
  expect(splitScenes([step('a'), step('b'), step('c')]).map((s) => (s.kind === 'step' ? `${s.n}/${s.of}` : s.kind))).toEqual(['1/3', '2/3', '3/3']);
  expect(splitScenes([step('a'), say('x'), step('b')]).map((s) => (s.kind === 'step' ? `${s.n}/${s.of}` : s.kind))).toEqual(['1/1', 'say', '1/1']);
  expect(splitScenes([])).toEqual([]);
});

test('isStory: chỉ khi có SAY hay STEP; hasStages và stageOf theo phase', () => {
  expect(isStory([text('x')])).toBe(false);
  expect(isStory([text('x'), say('y')])).toBe(true);
  expect(isStory([step('y')])).toBe(true);
  expect(stageOf('CONTENT', 'OPEN')).toBe('OPEN');
  expect(stageOf('CONTENT', 'TRY')).toBe('TRY');
  expect(stageOf('CONTENT', 'CLOSE')).toBe('CLOSE');
  expect(stageOf('CONTENT', 'EXPLORE')).toBe('EXPLORE');
  expect(stageOf('CONTENT', undefined)).toBe('EXPLORE');
  expect(stageOf('MCQ', undefined)).toBe('TASK');
  expect(stageOf('BLOCK_JR', undefined)).toBe('TASK');
  // Không CONTENT nào có phase thì giữ header cũ.
  expect(hasStages([{ type: 'CONTENT' }, { type: 'MCQ' }])).toBe(false);
  expect(hasStages([{ type: 'CONTENT', phase: 'OPEN' }, { type: 'MCQ' }])).toBe(true);
});

test('introHash ổn định, đổi khi đổi chữ, phân biệt cách chia khung', () => {
  expect(introHash(['a', 'b'])).toBe(introHash(['a', 'b']));
  expect(introHash(['a', 'b'])).not.toBe(introHash(['a', 'c']));
  expect(introHash(['ab', 'c'])).not.toBe(introHash(['a', 'bc']));
});

test('parseActivity giữ SAY, STEP, phase và các trường đọc to; cảm xúc lạ về HAPPY; CONTENT cũ không đổi', () => {
  const parsed = parseActivity('CONTENT', {
    phase: 'TRY',
    blocks: [
      { type: 'SAY', text: 'Chào', mood: 'WAVE', speak: true, lang: 'vi', audioUrl: '/a.mp3', autoplay: true },
      { type: 'SAY', text: 'Ơ', mood: 'GRUMPY' },
      { type: 'STEP', text: 'Kéo khối', imageUrl: 'https://x/y.png', speak: true, lang: 'vi', audioUrl: '/b.mp3' },
      { type: 'TEXT', markdown: 'chữ', speak: true },
    ],
  });
  expect(parsed).toEqual({
    type: 'CONTENT',
    phase: 'TRY',
    blocks: [
      { type: 'SAY', text: 'Chào', mood: 'WAVE', speak: true, lang: 'vi', audioUrl: '/a.mp3', autoplay: true },
      { type: 'SAY', text: 'Ơ', mood: 'HAPPY' },
      { type: 'STEP', text: 'Kéo khối', imageUrl: 'https://x/y.png', speak: true, lang: 'vi', audioUrl: '/b.mp3' },
      { type: 'TEXT', markdown: 'chữ', speak: true },
    ],
  });
  // CONTENT cũ: không có `phase`, không thêm khoá nào.
  expect(parseActivity('CONTENT', { blocks: [{ type: 'TEXT', markdown: 'x' }] })).toEqual({ type: 'CONTENT', blocks: [{ type: 'TEXT', markdown: 'x' }] });
  // Hình dạng sai vẫn là null (màn báo lỗi chứ không vỡ).
  expect(parseActivity('CONTENT', { blocks: [{ type: 'SAY' }] })).toBeNull();
  expect(parseActivity('CONTENT', { blocks: [{ type: 'STEP', text: 5 }] })).toBeNull();
  expect(parseActivity('CONTENT', { phase: 'NOPE', blocks: [] })).toEqual({ type: 'CONTENT', blocks: [] });
});

test('đã xem truyện mở đầu nhớ trong phiên kể cả khi localStorage bị chặn (ở Node không có window nên mọi truy cập lưu trữ đều lỗi)', () => {
  expect(readIntroSeen('moov:intro:s1:c1:x')).toBe(false);
  writeIntroSeen('moov:intro:s1:c1:x');
  expect(readIntroSeen('moov:intro:s1:c1:x')).toBe(true);
  expect(readIntroSeen('moov:intro:s2:c1:x')).toBe(false);
});

test('introOf: đọc intro của sườn khoá, sai hình dạng hay rỗng thì null', () => {
  expect(introOf({ intro: null })).toBeNull();
  expect(introOf({ intro: [] })).toBeNull();
  expect(introOf({})).toBeNull();
  expect(introOf({ intro: [{ say: '' }] })).toBeNull();
  expect(introOf({ intro: [{ say: 'Chào', mood: 'EXCITED', imageUrl: 'https://x/i.png', speak: true, lang: 'vi' }, { say: 'Hai' }] })).toEqual([
    { say: 'Chào', mood: 'EXCITED', imageUrl: 'https://x/i.png', speak: true, lang: 'vi' },
    { say: 'Hai', mood: 'HAPPY' },
  ]);
});

// ── Giao diện: api dev có thể là bản cũ (chưa nhận SAY, STEP), nên bài và sườn khoá được GIẢ ở trình duyệt (route) trên dữ liệu thật ────

type Json = Record<string, unknown>;

/** Dựng bài dẫn chuyện từ bài thật: bài 1–3 và 5 của khoá thành CONTENT (api cũ không tạo được), bài 0 giữ nguyên làm "Nhiệm vụ". Nộp CONTENT cũng được giả (`{}` là xong). */
async function mockStory(student: Page, home: string, courseId: string) {
  const lessonUrl = new RegExp(`/api/student/courses/${courseId}/lessons/[0-9a-f-]{36}$`);
  const courseUrl = new RegExp(`/api/student/courses/${courseId}$`);
  const attemptUrl = /\/api\/student\/courses\/[^/]+\/activities\/([0-9a-f-]{36})\/attempts$/;
  const fake = new Set<string>();
  let lessonId = '';
  await student.route(courseUrl, async (route) => {
    const real = (await (await route.fetch()).json()) as Json & { modules?: { lessons?: { id: string }[] }[] };
    lessonId = real.modules?.[0]?.lessons?.[0]?.id ?? '';
    await route.fulfill({
      json: {
        ...real,
        modulesTotal: 6,
        ageMin: 5,
        ageMax: 8,
        durationWeeks: 24,
        intro: [
          { say: 'Chào cậu! Tớ là robot dẫn đường của cậu.', mood: 'WAVE', speak: true, lang: 'vi', audioUrl: '/api/public/read-aloud/intro' },
          { say: 'Mình cùng đi khám phá Kim Tự Tháp nhé.', mood: 'EXCITED' },
          { say: 'Học xong mỗi bài, mình đi sâu thêm một chút.', mood: 'PROUD' },
        ],
      },
    });
  });
  await student.route(lessonUrl, async (route) => {
    const real = (await (await route.fetch()).json()) as { activities: Json[] } & Json;
    const [task, a1, a2, a3, a4] = real.activities;
    const content = (activity: Json, title: string, phase: string, blocks: Json[]): Json => ({ ...activity, type: 'CONTENT', title, done: false, hintAvailable: false, content: { phase, blocks } });
    for (const id of [a1, a2, a3, a4]) fake.add(String(id?.id));
    await route.fulfill({
      json: {
        ...real,
        activities: [
          content(a1!, 'Nhiệm vụ của mèo', 'OPEN', [
            { type: 'SAY', text: 'Chào cậu! Hôm nay mình cùng làm một chú mèo biết nhảy nhé.', mood: 'WAVE', speak: true, lang: 'vi', audioUrl: '/api/public/read-aloud/scene' },
            { type: 'SAY', text: 'Cậu chỉ cần ghép ba khối là xong.', mood: 'EXCITED', speak: true, lang: 'vi', autoplay: true, audioUrl: '/api/public/read-aloud/scene-2' },
            { type: 'TEXT', markdown: 'Khối màu vàng làm mèo nhảy lên.', speak: true, lang: 'vi', autoplay: true, audioUrl: '/api/public/read-aloud/text-2' },
          ]),
          content(a2!, 'Khám phá khối nhảy', 'EXPLORE', [
            { type: 'SAY', text: 'Khối này làm mèo bay lên cao đó.', mood: 'CURIOUS' },
            { type: 'SAY', text: 'Cậu thử đoán xem sao nhé?', mood: 'THINKING' },
          ]),
          content(a3!, 'Thử tay', 'TRY', [
            { type: 'STEP', text: 'Kéo khối màu vàng vào sân khấu.', speak: true, lang: 'vi' },
            { type: 'STEP', text: 'Bấm vào khối để mèo nhảy.' },
          ]),
          task,
          content(a4!, 'Kết chuyện', 'CLOSE', [{ type: 'SAY', text: 'Mèo nhảy rồi! Cậu giỏi quá.', mood: 'PROUD' }]),
        ],
      },
    });
  });
  await student.route(attemptUrl, async (route) => {
    const id = attemptUrl.exec(route.request().url())?.[1] ?? '';
    if (!fake.has(id)) return route.fallback();
    await route.fulfill({ json: { fraction: 1, correct: true, pointsPossible: 0, pointsEarned: 0, counted: false, replay: false, xpGained: 0, feedback: { explanation: null, correct: null, results: null } } });
  });
  // Id bài đầu lấy từ sườn khoá thật mà trình duyệt tải khi mở bản đồ (api trả cho trình duyệt, không cho `request` riêng).
  return async () => {
    await student.goto(`${home}/courses/${courseId}`);
    await expect.poll(() => lessonId).not.toBe('');
    return lessonId;
  };
}

/** Không tràn ngang và mọi nút, liên kết bấm được đủ 48px (nút nhỏ hơn thì báo tên để sửa). */
async function expectComfortable(page: Page, scope = 'main') {
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  const small = await page.locator(`${scope} :is(button, a):visible`).evaluateAll((els) =>
    els.map((el) => ({ name: (el.getAttribute('aria-label') ?? el.textContent ?? '').trim().slice(0, 30), h: Math.round(el.getBoundingClientRect().height), w: Math.round(el.getBoundingClientRect().width) })).filter((b) => b.h < 48 || b.w < 48),
  );
  expect(small).toEqual([]);
}

test('truyện mở đầu khoá, bài dẫn chuyện 5 chặng, thử tay, kết chuyện (dữ liệu giả ở trình duyệt)', async ({ page, browser }) => {
  test.setTimeout(240_000);
  const { student, home, courseId } = await studentWithCourse(page, browser, 5, false, false, false, false, false, false, false, 'pyramid', 5);
  const openMap = await mockStory(student, home, courseId);
  // Chụp sau khi chữ robot hiện đủ (không chụp giữa lúc đang hiện dần).
  const shot = async (name: string) => {
    if (!process.env.E2E_SHOT) return;
    await expect.poll(async () => (await student.locator('[role=group] p span').evaluateAll((els) => els.map((el) => getComputedStyle(el).opacity))).filter((o) => o !== '1')).toEqual([]);
    await student.waitForTimeout(450); // chờ màn vào xong (animation trượt)
    await student.screenshot({ path: `${process.env.E2E_SHOT}-${name}-${test.info().project.name}.png` });
  };

  // 1) Truyện mở đầu hiện ở lần mở bản đồ đầu tiên; "Tiếp" qua khung, "Bỏ qua" đóng và nhớ.
  const lessonId = await openMap();
  const intro = student.getByRole('dialog', { name: 'Truyện mở đầu của khoá học' });
  await expect(intro).toBeVisible();
  await expect(intro.getByText('Chào cậu! Tớ là robot dẫn đường của cậu.')).toBeVisible();
  await expect(intro.getByRole('button', { name: 'Nghe đọc' })).toBeVisible();
  await expect(intro.getByRole('button', { name: 'Quay lại' })).toHaveCount(0);
  await shot('intro');
  await expectComfortable(student, '[role=dialog], dialog');
  await intro.getByRole('button', { name: 'Tiếp', exact: true }).click();
  await expect(intro.getByText('Mình cùng đi khám phá Kim Tự Tháp nhé.')).toBeVisible();
  // Chưa có file giọng thì không có nút loa (không đọc thay bằng giọng của máy).
  await expect(intro.getByRole('button', { name: 'Nghe đọc' })).toHaveCount(0);
  await expect(intro.getByRole('progressbar')).toHaveAttribute('aria-valuenow', '2');
  await intro.getByRole('button', { name: 'Quay lại' }).click();
  await expect(intro.getByText('Chào cậu! Tớ là robot dẫn đường của cậu.')).toBeVisible();
  await intro.getByRole('button', { name: 'Bỏ qua' }).click();
  await expect(student.getByRole('dialog')).toHaveCount(0);
  await student.reload();
  await expect(student.getByRole('list', { name: 'Đường học' })).toBeVisible();
  await expect(student.getByRole('dialog')).toHaveCount(0);
  // Xem lại truyện từ bảng Khoá học; Esc đóng.
  await student.getByRole('button', { name: 'Khoá học' }).click();
  await student.getByRole('button', { name: 'Xem lại truyện' }).click();
  await expect(student.getByRole('dialog', { name: 'Truyện mở đầu của khoá học' })).toBeVisible();
  await student.keyboard.press('Escape');
  await expect(student.getByRole('dialog')).toHaveCount(0);

  // 2) Bài dẫn chuyện: thanh 5 chặng, robot nói, từng cảnh một ý.
  await student.evaluate(() => {
    for (const key of Object.keys(localStorage)) if (key.startsWith('moov:course-overview:')) localStorage.removeItem(key);
  });
  await student.goto(`${home}/courses/${courseId}/lessons/${lessonId}`);
  const stages = student.getByRole('list', { name: 'Các chặng của bài học' });
  await expect(student.getByRole('heading', { name: /^Hành trình \d+ chặng/ })).toBeVisible();
  await expect(stages).toHaveCount(0);
  await student.getByRole('button', { name: 'Bắt đầu làm bài' }).click();
  await expect(stages.getByRole('listitem')).toHaveCount(5); // 4 gạch nối giữa các chặng ẩn với trình đọc màn hình
  await expect(stages.locator('[aria-current=step]')).toContainText('Mở chuyện');
  const scene = student.getByRole('region', { name: 'Cảnh truyện' });
  await expect(scene.getByText('Chào cậu! Hôm nay mình cùng làm một chú mèo biết nhảy nhé.')).toBeVisible();
  await expect(scene.getByRole('group', { name: 'Robot vẫy tay chào và nói' })).toBeVisible();
  await expect(scene.getByRole('button', { name: 'Nghe đọc' })).toBeVisible();
  // Chữ lời robot >= 20px, dòng 1,5.
  const style = await scene.getByText('Chào cậu! Hôm nay mình cùng làm một chú mèo biết nhảy nhé.').evaluate((el) => {
    const css = getComputedStyle(el.closest('p') ?? el);
    return { size: parseFloat(css.fontSize), ratio: parseFloat(css.lineHeight) / parseFloat(css.fontSize) };
  });
  expect(style.size).toBeGreaterThanOrEqual(20);
  expect(style.ratio).toBeGreaterThanOrEqual(1.5);
  const next = scene.getByRole('button', { name: 'Tiếp', exact: true });
  expect((await next.boundingBox())!.height).toBeGreaterThanOrEqual(56);
  await shot('scene');
  await expectComfortable(student);
  await next.click();
  await expect(scene.getByText('Cậu chỉ cần ghép ba khối là xong.')).toBeVisible();
  await expect(scene.getByText('Khối màu vàng làm mèo nhảy lên.')).toBeVisible(); // khối TEXT sau SAY nằm trong cảnh đó
  await expect(scene.getByRole('progressbar')).toHaveAttribute('aria-valuenow', '2');
  // Cảnh SAY có TEXT tự đọc đứng sau: chỉ MỘT nguồn tự đọc (bong bóng robot) nên chỉ MỘT công tắc "Tự đọc" trên trang.
  await expect(student.getByRole('switch', { name: 'Tự đọc' })).toHaveCount(1);
  // Cảnh cuối: nút "Xong" nộp bài (giả), thanh dưới có "Tiếp tục".
  await scene.getByRole('button', { name: 'Xong', exact: true }).click();
  // Đã nộp: nút "Xong" ẩn, khỏi bấm lần nữa.
  await expect(scene.getByRole('button', { name: 'Xong', exact: true })).toHaveCount(0);
  await student.getByRole('button', { name: 'Tiếp tục' }).click();
  await expect(stages.locator('[aria-current=step]')).toContainText('Khám phá');
  // Năm chặng nằm trọn trong khung của nó, kể cả điện thoại có nút lùi (không chui xuống dưới nút bên cạnh); nút hình nền chỉ hiện một.
  expect(await stages.evaluate((list) => list.scrollWidth <= list.clientWidth)).toBe(true);
  await expect(student.getByRole('button', { name: 'Chọn hình nền' })).toHaveCount(1);
  if (process.env.E2E_SHOT) await student.screenshot({ path: `${process.env.E2E_SHOT}-story-${test.info().project.name}.png` });
  await scene.getByRole('button', { name: 'Tiếp', exact: true }).click();
  await expect(scene.getByText('Cậu thử đoán xem sao nhé?')).toBeVisible();
  await scene.getByRole('button', { name: 'Xong', exact: true }).click();
  await student.getByRole('button', { name: 'Tiếp tục' }).click();

  // 3) Thử tay: mỗi bước một màn, "Tớ làm xong rồi".
  await expect(stages.locator('[aria-current=step]')).toContainText('Thử tay');
  await expect(scene.getByText('Kéo khối màu vàng vào sân khấu.')).toBeVisible();
  await expect(scene.getByText('Bước 1/2')).toBeVisible();
  await shot('steps');
  await expectComfortable(student);
  await scene.getByRole('button', { name: 'Tớ làm xong rồi' }).click();
  await expect(scene.getByText('Bấm vào khối để mèo nhảy.')).toBeVisible();
  await expect(scene.getByText('Bước 2/2')).toBeVisible();
  await scene.getByRole('button', { name: 'Tớ làm xong rồi' }).click();
  await student.getByRole('button', { name: 'Tiếp tục' }).click();

  // 4) Nhiệm vụ = bài chấm được (câu thật của api), rồi kết chuyện, rồi màn hoàn thành có lời robot.
  await expect(stages.locator('[aria-current=step]')).toContainText('Nhiệm vụ');
  await student.getByRole('radio', { name: 'Blue' }).check();
  await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
  await expect(student.getByRole('status').filter({ hasText: 'Chính xác' })).toBeVisible();
  await student.getByRole('button', { name: 'Tiếp tục' }).click();
  await expect(stages.locator('[aria-current=step]')).toContainText('Kết chuyện');
  await expect(scene.getByText('Mèo nhảy rồi! Cậu giỏi quá.')).toBeVisible();
  await scene.getByRole('button', { name: 'Xong', exact: true }).click();
  await student.getByRole('button', { name: 'Hoàn thành bài học' }).click();
  await expect(student.getByRole('heading', { name: 'Hoàn thành bài học!' })).toBeVisible();
  await expect(student.getByText('Cậu làm được rồi! Tớ tự hào về cậu lắm.')).toBeVisible();
  // Xem lại bài (P6): có nút dẫn tới màn xem lại của bài vừa làm.
  await expect(student.getByRole('link', { name: 'Xem lại bài' })).toHaveAttribute('href', `/courses/${courseId}/lessons/${lessonId}/review`);
  await shot('complete');
});

test('giảm chuyển động: chữ robot hiện đủ ngay, không có animation chạy', async ({ page, browser }) => {
  test.setTimeout(180_000);
  const { student, home, courseId } = await studentWithCourse(page, browser, 5, false, false, false, false, false, false, false, 'pyramid', 5);
  const lessonId = await (await mockStory(student, home, courseId))();
  await student.emulateMedia({ reducedMotion: 'reduce' });
  await student.goto(`${home}/courses/${courseId}/lessons/${lessonId}`);
  const bubble = student.getByRole('region', { name: 'Cảnh truyện' }).getByRole('group');
  await expect(bubble).toBeVisible();
  const opacities = await bubble.locator('p span').evaluateAll((els) => els.map((el) => getComputedStyle(el).opacity));
  expect(opacities.length).toBeGreaterThan(3);
  expect(new Set(opacities)).toEqual(new Set(['1']));
  const animations = await student.evaluate(() => document.getAnimations().filter((a) => getComputedStyle(((a as CSSAnimation).effect as KeyframeEffect).target as Element).animationName.startsWith('story-')).length);
  expect(animations).toBe(0);
});

test('chữ robot hiện dần theo từ rồi đủ (có chuyển động)', async ({ page, browser }) => {
  test.setTimeout(180_000);
  const { student, home, courseId } = await studentWithCourse(page, browser, 5, false, false, false, false, false, false, false, 'pyramid', 5);
  const lessonId = await (await mockStory(student, home, courseId))();
  await student.goto(`${home}/courses/${courseId}/lessons/${lessonId}`);
  const words = student.getByRole('region', { name: 'Cảnh truyện' }).getByRole('group').locator('p span');
  await expect(words.first()).toBeVisible();
  // Cuối cùng mọi từ đều hiện (55ms mỗi từ).
  await expect.poll(async () => new Set(await words.evaluateAll((els) => els.map((el) => getComputedStyle(el).opacity)))).toEqual(new Set(['1']));
});

test('chụp 375, 820, 1440 cho cảnh truyện và thử tay', async ({ page, browser }, info) => {
  test.skip(!process.env.E2E_SHOT || info.project.name !== 'desktop', 'chỉ chụp khi đặt E2E_SHOT, một lần ở project desktop');
  test.setTimeout(240_000);
  const { student, home, courseId } = await studentWithCourse(page, browser, 5, false, false, false, false, false, false, false, 'pyramid', 5);
  const lessonId = await (await mockStory(student, home, courseId))();
  for (const [w, h] of [[375, 667], [820, 1180], [1440, 900]] as const) {
    await student.setViewportSize({ width: w, height: h });
    await student.goto(`${home}/courses/${courseId}/lessons/${lessonId}`);
    const scene = student.getByRole('region', { name: 'Cảnh truyện' });
    await expect(scene.getByRole('button', { name: 'Tiếp', exact: true })).toBeVisible();
    await expect.poll(async () => new Set(await scene.locator('p span').evaluateAll((els) => els.map((el) => getComputedStyle(el).opacity)))).toEqual(new Set(['1']));
    await expectComfortable(student);
    await student.screenshot({ path: `${process.env.E2E_SHOT}-scene-${w}.png` });
  }
});
