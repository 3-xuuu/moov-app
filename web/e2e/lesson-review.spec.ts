import { expect, test, type Page } from '@playwright/test';
import { countStatuses, retryPath, reviewPath, scoreOf, starsOf, startIndex, statusOf } from '../src/features/student/ui/review/model';
import { resetRateLimits } from './devDb';
import { skipIntro, studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

// ── Hàm thuần: không cần trình duyệt, api hay đăng nhập ──────────────────────────────────────────

test('starsOf: mốc 0,9 và 0,6, lớn hơn 0 là 1 sao, chưa có điểm là 0 sao', () => {
  expect(starsOf(1)).toBe(3);
  expect(starsOf(0.9)).toBe(3);
  expect(starsOf(0.8999)).toBe(2);
  expect(starsOf(0.6)).toBe(2);
  expect(starsOf(0.5999)).toBe(1);
  expect(starsOf(0.01)).toBe(1);
  expect(starsOf(0)).toBe(0);
  expect(starsOf(null)).toBe(0);
  expect(starsOf(undefined)).toBe(0);
  expect(starsOf(Number.NaN)).toBe(0);
  expect(starsOf(-1)).toBe(0);
});

test('statusOf: chưa làm, đã xem (không điểm), đúng, một phần, sai; sai số số thực vẫn là đúng', () => {
  expect(statusOf({ type: 'MCQ', attempted: false, fraction: null })).toBe('todo');
  expect(statusOf({ type: 'MCQ', attempted: true, fraction: null })).toBe('seen');
  expect(statusOf({ type: 'MCQ', attempted: true, fraction: 1 })).toBe('right');
  expect(statusOf({ type: 'MCQ', attempted: true, fraction: 0.9999999999 })).toBe('right');
  expect(statusOf({ type: 'MCQ', attempted: true, fraction: 0.5 })).toBe('partial');
  expect(statusOf({ type: 'MCQ', attempted: true, fraction: 0.01 })).toBe('partial');
  expect(statusOf({ type: 'MCQ', attempted: true, fraction: 0 })).toBe('wrong');
  // Api trả fraction 1 cho bài không chấm đã nộp (CONTENT, FLASHCARD, WRITING): vẫn là "đã xem".
  for (const type of ['CONTENT', 'FLASHCARD', 'WRITING']) expect(statusOf({ type, attempted: true, fraction: 1 })).toBe('seen');
  // Chưa làm thì bỏ qua fraction (api luôn trả null, nhưng không tin).
  expect(statusOf({ type: 'MCQ', attempted: false, fraction: 1 })).toBe('todo');
});

test('countStatuses đếm theo trạng thái', () => {
  const counts = countStatuses([
    { type: 'MCQ', attempted: true, fraction: 1 },
    { type: 'MCQ', attempted: true, fraction: 1 },
    { type: 'MCQ', attempted: true, fraction: 0.4 },
    { type: 'MCQ', attempted: true, fraction: 0 },
    { type: 'MCQ', attempted: true, fraction: null },
    { type: 'MCQ', attempted: false, fraction: null },
  ]);
  expect(counts).toEqual({ right: 2, partial: 1, wrong: 1, seen: 1, todo: 1 });
});

test('scoreOf đọc score của sườn khoá, thiếu hay sai kiểu thì null; đường dẫn và tham số bắt đầu', () => {
  expect(scoreOf({ score: 0.7 })).toBe(0.7);
  expect(scoreOf({ score: null })).toBeNull();
  expect(scoreOf({})).toBeNull();
  expect(scoreOf(undefined)).toBeNull();
  expect(scoreOf({ score: '1' })).toBeNull();
  expect(reviewPath('c1', 'l1')).toBe('/courses/c1/lessons/l1/review');
  expect(retryPath('c1', 'l1', 'a 1')).toBe('/courses/c1/lessons/l1?activity=a%201');
  expect(startIndex(['a', 'b', 'c'], 'b')).toBe(1);
  expect(startIndex(['a', 'b', 'c'], 'x')).toBeNull();
  expect(startIndex(['a', 'b', 'c'], null)).toBeNull();
  expect(startIndex([undefined, 'b'], 'undefined')).toBeNull();
});

// ── Giao diện: api dev có thể là bản cũ (chưa có endpoint review), nên phản hồi được GIẢ ở trình duyệt (route) trên khoá thật ────

type Json = Record<string, unknown>;

/**
 * Bài học thật có 6 bài trắc nghiệm; ở trình duyệt đổi thành: 1 MCQ đúng, 2 điền chỗ trống một phần, 3 nhập số sai, 4 sắp xếp một phần,
 * 5 MCQ chưa làm, 6 bài Sân khấu Bé (tóm tắt điều kiện). Sườn khoá báo bài 1 đã xong kèm điểm 0,7 (2 sao).
 */
async function mockReview(student: Page, home: string, courseId: string) {
  const lessonUrl = new RegExp(`/api/student/courses/${courseId}/lessons/([0-9a-f-]{36})$`);
  const reviewUrl = new RegExp(`/api/student/courses/${courseId}/lessons/([0-9a-f-]{36})/review$`);
  const courseUrl = new RegExp(`/api/student/courses/${courseId}$`);
  let lessonId = '';
  const fakeActivities = (real: { activities: Json[] }): Json[] => {
    const [a1, a2, a3, a4, a5, a6] = real.activities;
    const as = (activity: Json | undefined, type: string, title: string, content: Json): Json => ({ ...activity, type, title, done: type !== 'MCQ' || title === 'Chọn màu', hintAvailable: false, content });
    return [
      as(a1, 'MCQ', 'Chọn màu', { prompt: [{ type: 'TEXT', markdown: 'Chọn màu xanh dương' }], options: [{ id: 'a', text: 'Blue' }, { id: 'b', text: 'Green' }] }),
      as(a2, 'FILL_BLANK', 'Điền từ', { text: 'The sky is {{1}} and grass is {{2}}.', blankCount: 2 }),
      as(a3, 'NUMERIC', 'Phép cộng', { prompt: [{ type: 'TEXT', markdown: '2 + 2 = ?' }], unit: null }),
      as(a4, 'ORDER', 'Sắp xếp câu chuyện', { items: [{ id: 'i1', text: 'Mở đầu' }, { id: 'i2', text: 'Giữa truyện' }, { id: 'i3', text: 'Kết thúc' }] }),
      as(a5, 'MCQ', 'Chọn con vật', { prompt: [{ type: 'TEXT', markdown: 'Con nào biết bay?' }], options: [{ id: 'a', text: 'Chim' }, { id: 'b', text: 'Cá' }] }),
      as(a6, 'BLOCK_JR', 'Mèo đi dạo', { prompt: [{ type: 'TEXT', markdown: 'Cho mèo đi sang phải.' }], rubric: { minSprites: 1, minPages: 1, requiredOpcodes: [], minBlocks: 3 }, hasStarter: false }),
    ];
  };
  await student.route(courseUrl, async (route) => {
    const real = (await (await route.fetch()).json()) as { modules: { lessons: Json[] }[] } & Json;
    const first = real.modules[0]!.lessons[0]!;
    lessonId = String(first.id);
    first.activitiesDone = first.activitiesTotal;
    first.score = 0.7;
    await route.fulfill({ json: real });
  });
  await student.route(lessonUrl, async (route) => {
    const real = (await (await route.fetch()).json()) as { activities: Json[] } & Json;
    await route.fulfill({ json: { ...real, activities: fakeActivities(real) } });
  });
  await student.route(reviewUrl, async (route) => {
    const real = (await (await route.fetch({ url: route.request().url().replace(/\/review$/, '') })).json()) as { activities: Json[]; title: string };
    const ids = real.activities.map((activity) => String(activity.id));
    await route.fulfill({
      json: {
        lessonId,
        title: real.title,
        activities: [
          { activityId: ids[0], type: 'MCQ', title: 'Chọn màu', attempted: true, fraction: 1, answer: { optionIds: ['a'] }, feedback: { explanation: 'Blue là màu xanh dương, cậu chọn đúng rồi!', correct: { optionIds: ['a'] }, results: null } },
          { activityId: ids[1], type: 'FILL_BLANK', title: 'Điền từ', attempted: true, fraction: 0.5, answer: { answers: ['blue', 'red'] }, feedback: { explanation: 'Cỏ màu xanh lá (green).', correct: { answers: ['blue', 'green'] }, results: [true, false] } },
          { activityId: ids[2], type: 'NUMERIC', title: 'Phép cộng', attempted: true, fraction: 0, answer: { value: 5 }, feedback: { explanation: null, correct: { value: 4 }, results: null } },
          { activityId: ids[3], type: 'ORDER', title: 'Sắp xếp câu chuyện', attempted: true, fraction: 0.33, answer: { itemIds: ['i2', 'i1', 'i3'] }, feedback: { explanation: null, correct: { itemIds: ['i1', 'i2', 'i3'] }, results: [false, false, true] } },
          { activityId: ids[4], type: 'MCQ', title: 'Chọn con vật', attempted: false, fraction: null, answer: null, feedback: null },
          { activityId: ids[5], type: 'BLOCK_JR', title: 'Mèo đi dạo', attempted: true, fraction: 0.5, answer: null, feedback: { explanation: null, checks: [{ kind: 'BLOCKS', name: 'Có khối cờ xanh', ok: true }, { kind: 'BLOCKS', name: 'Có ít nhất 3 khối', ok: false }] } },
          // Api trả fraction 1 cho bài không chấm đã nộp: màn vẫn phải hiện "Đã xem", không phải "Đúng", và không có dấu %.
          { activityId: `${ids[0]}-doc`, type: 'CONTENT', title: 'Bài đọc', attempted: true, fraction: 1, answer: {}, feedback: null },
          { activityId: `${ids[0]}-card`, type: 'FLASHCARD', title: 'Thẻ từ', attempted: true, fraction: 1, answer: {}, feedback: null },
        ],
      },
    });
  });
  return async () => {
    await student.goto(`${home}/courses/${courseId}`);
    await expect.poll(() => lessonId).not.toBe('');
    return lessonId;
  };
}

/** Không tràn ngang và mọi nút, liên kết đang bật đủ 48px (nút nhỏ hơn thì báo tên để sửa). */
async function expectComfortable(page: Page, scope = 'main') {
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  const small = await page.locator(`${scope} :is(button, a):visible:not(:disabled)`).evaluateAll((els) =>
    els.map((el) => ({ name: (el.getAttribute('aria-label') ?? el.textContent ?? '').trim().slice(0, 30), h: Math.round(el.getBoundingClientRect().height), w: Math.round(el.getBoundingClientRect().width) })).filter((b) => b.h < 48 || b.w < 48),
  );
  expect(small).toEqual([]);
}

test('xem lại bài: danh sách, chi tiết chỉ xem, Esc trả focus, Làm lại, bản đồ vào xem lại (dữ liệu giả ở trình duyệt)', async ({ page, browser }, info) => {
  test.setTimeout(240_000);
  const { student, home, courseId } = await studentWithCourse(page, browser, 6, false, false, false, false, false, false, false, 'pyramid', 5);
  await skipIntro(student);
  const openMap = await mockReview(student, home, courseId);
  const phone = info.project.name === 'phone';
  const shot = async (name: string) => {
    if (process.env.E2E_SHOT) await student.screenshot({ path: `${process.env.E2E_SHOT}-${name}-${info.project.name}.png` });
  };

  // 1) Bản đồ: bài đã xong, chọn nút thì thanh dưới có "Xem lại bài" cạnh "Ôn lại".
  const lessonId = await openMap();
  await student.getByRole('button', { name: /^Bài 1:/ }).click();
  const bar = student.getByRole('region', { name: 'Bài đang chọn' });
  await expect(bar.getByRole('link', { name: 'Ôn lại' })).toBeVisible();
  await expectComfortable(student, '[aria-label="Bài đang chọn"]');
  await shot('map-bar');
  await bar.getByRole('link', { name: 'Xem lại bài' }).click();
  await expect(student).toHaveURL(new RegExp(`/courses/${courseId}/lessons/${lessonId}/review$`));

  // 2) Danh sách: 8 bài tập, mỗi bài có trạng thái bằng chữ; tóm tắt; sao của bài.
  const list = student.getByRole('list', { name: 'Các bài tập của bài học' });
  await expect(list.getByRole('listitem')).toHaveCount(8);
  await expect(student.getByText('2 trên 3 sao')).toBeAttached();
  const row = (title: string) => list.getByRole('button', { name: new RegExp(title) });
  await expect(row('Chọn màu')).toContainText('Đúng');
  await expect(row('Điền từ')).toContainText('Đúng một phần');
  await expect(row('Phép cộng')).toContainText('Sai');
  await expect(row('Chọn con vật')).toContainText('Chưa làm');
  await expect(row('Bài đọc')).toContainText('Đã xem');
  await expect(row('Thẻ từ')).toContainText('Đã xem');
  await expect(row('Bài đọc')).not.toContainText('100%');
  const summary = student.getByRole('list', { name: 'Tóm tắt kết quả' });
  await expect(summary).toContainText('1 Đúng');
  await expect(summary).toContainText('3 Đúng một phần');
  await expect(summary).toContainText('1 Sai');
  await expect(summary).toContainText('1 Chưa làm');
  await expect(summary).toContainText('2 Đã xem');
  await expectComfortable(student);

  if (phone) {
    // Điện thoại: bấm một bài tập mở bottom sheet (hộp thoại modal), Esc đóng và focus về đúng nút đã bấm.
    expect(await student.getByRole('dialog').count()).toBe(0);
    await row('Điền từ').click();
    const sheet = student.getByRole('dialog', { name: 'Điền từ' });
    await expect(sheet).toBeVisible();
    expect(await sheet.getAttribute('aria-modal')).toBe('true');
    await expect(sheet.getByText('Câu trả lời của em')).toBeVisible();
    // Chỉ xem: ô nhập bị khoá, giữ chữ em đã điền và hiện đáp án đúng.
    const inputs = sheet.getByRole('textbox');
    await expect(inputs).toHaveCount(2);
    await expect(inputs.nth(0)).toBeDisabled();
    await expect(inputs.nth(0)).toHaveValue('blue');
    await expect(inputs.nth(1)).toHaveValue('red');
    await expect(sheet.getByText('green', { exact: false }).first()).toBeVisible();
    await expect(sheet.getByText('Cỏ màu xanh lá (green).')).toBeVisible();
    await expectComfortable(student, 'dialog');
    await shot('sheet');
    await student.keyboard.press('Escape');
    await expect(student.getByRole('dialog')).toHaveCount(0);
    await expect(row('Điền từ')).toBeFocused();

    // Focus bị giữ trong sheet: Tab nhiều lần không ra ngoài hộp thoại.
    await row('Chọn màu').click();
    const mcq = student.getByRole('dialog', { name: 'Chọn màu' });
    await expect(mcq.getByRole('radio', { name: /Blue/ })).toBeChecked();
    await expect(mcq.getByRole('radio', { name: /Blue/ })).toBeDisabled();
    for (let i = 0; i < 6; i++) await student.keyboard.press('Tab');
    expect(await student.evaluate(() => !!document.activeElement?.closest('dialog'))).toBe(true);
    // Nút Đóng cũng đóng được.
    await mcq.getByRole('button', { name: 'Đóng' }).click();
    await expect(student.getByRole('dialog')).toHaveCount(0);
    await expect(row('Chọn màu')).toBeFocused();

    // Bài dự án: tóm tắt điều kiện; bài chưa làm: nút "Làm bài này".
    await row('Mèo đi dạo').click();
    await expect(student.getByRole('dialog', { name: 'Mèo đi dạo' }).getByText('Đạt 1/2 điều kiện')).toBeVisible();
    await expect(student.getByRole('dialog').getByText('Có ít nhất 3 khối')).toBeVisible();
    await student.keyboard.press('Escape');
    await row('Chọn con vật').click();
    await expect(student.getByRole('dialog').getByText('Em chưa làm bài tập này.')).toBeVisible();
    await expect(student.getByRole('dialog').getByRole('link', { name: 'Làm bài này' })).toBeVisible();
    await student.keyboard.press('Escape');

    // "Làm lại" mở bài học và bắt đầu đúng ở bài tập đó.
    await row('Phép cộng').click();
    await student.getByRole('dialog').getByRole('link', { name: 'Làm lại' }).click();
  } else {
    // Máy rộng: chi tiết ở cột phải (không phải hộp thoại), bài đầu tiên được chọn sẵn; chọn bài khác thì cột đổi theo.
    await expect(student.getByRole('dialog')).toHaveCount(0);
    const side = student.getByRole('complementary');
    await expect(side.getByRole('heading', { name: 'Chọn màu' })).toBeVisible();
    await expect(side.getByRole('radio', { name: /Blue/ })).toBeChecked();
    await expect(row('Chọn màu')).toHaveAttribute('aria-current', 'true');
    await row('Sắp xếp câu chuyện').click();
    await expect(side.getByRole('heading', { name: 'Sắp xếp câu chuyện' })).toBeVisible();
    await expect(side.getByText('Thứ tự đúng')).toBeVisible();
    await row('Phép cộng').click();
    await expect(side.getByRole('textbox')).toBeDisabled();
    await expect(side.getByRole('textbox')).toHaveValue('5');
    await expectComfortable(student);
    await shot('detail');
    await side.getByRole('link', { name: 'Làm lại' }).click();
  }
  // Cả hai: đã sang màn làm bài, tham số `activity` chọn đúng bài "Phép cộng" (bài thứ 3 trong 6).
  await expect(student).toHaveURL(new RegExp(`/courses/${courseId}/lessons/${lessonId}\\?activity=`));
  await expect(student.getByRole('heading', { level: 2, name: 'Phép cộng' })).toBeVisible();
  await expect(student.getByText('Câu 3/6').first()).toBeAttached();
});

test('xem lại bài: đề thi không xem lại được (404 REVIEW_NOT_AVAILABLE)', async ({ page, browser }) => {
  test.setTimeout(180_000);
  const { student, home, courseId } = await studentWithCourse(page, browser, 1);
  await student.route(new RegExp(`/api/student/courses/${courseId}/lessons/[0-9a-f-]{36}/review$`), (route) =>
    route.fulfill({ status: 404, json: { code: 'REVIEW_NOT_AVAILABLE', message: 'Exam' } }),
  );
  await student.goto(`${home}/courses/${courseId}`);
  await student.goto(`${home}/courses/${courseId}/lessons/00000000-0000-0000-0000-000000000001/review`);
  await expect(student.getByText('Đề thi không xem lại được ở đây.')).toBeVisible();
  await expect(student.getByRole('link', { name: 'Bản đồ' }).first()).toBeVisible();
});

test('chụp 375, 820, 1440 cho màn xem lại', async ({ page, browser }, info) => {
  test.skip(!process.env.E2E_SHOT || info.project.name !== 'desktop', 'chỉ chụp khi đặt E2E_SHOT, một lần ở project desktop');
  test.setTimeout(240_000);
  const { student, home, courseId } = await studentWithCourse(page, browser, 6, false, false, false, false, false, false, false, 'pyramid', 5);
  const lessonId = await (await mockReview(student, home, courseId))();
  for (const [w, h] of [[375, 700], [820, 1180], [1440, 900]] as const) {
    await student.setViewportSize({ width: w, height: h });
    await student.goto(`${home}/courses/${courseId}/lessons/${lessonId}/review`);
    await expect(student.getByRole('list', { name: 'Các bài tập của bài học' }).getByRole('listitem')).toHaveCount(8);
    await expectComfortable(student);
    if (w < 768) {
      await student.getByRole('list', { name: 'Các bài tập của bài học' }).getByRole('button', { name: /Điền từ/ }).click();
      await expect(student.getByRole('dialog')).toBeVisible();
      await student.waitForTimeout(400);
      await expectComfortable(student, 'dialog');
    } else {
      await student.waitForTimeout(400);
    }
    await student.screenshot({ path: `${process.env.E2E_SHOT}-review-${w}.png` });
  }
});
