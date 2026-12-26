import { expect, test, type Browser, type Page } from '@playwright/test';
import { availableCodes, grantAiCredit, grantCredits, latestOtp, resetRateLimits, setSetting, settingValue } from './devDb';
import { ownerOfNewCenter, unique } from './helpers';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

const PLACEHOLDER = '[Chưa soạn: viết đề ở đây]';
const IELTS = 'IELTS General Viết 1';
const PET = 'PET Viết 1';
const words = (count: number) => Array.from({ length: count }, (_, i) => `word${i + 1}`).join(' ');

type Queue = { items: { attemptId: string; activityId: string; wordCount: number; criteria: { code: string }[] }[] };

function admin(page: Page) {
  const origin = new URL(page.url()).origin;
  const call = async (method: 'get' | 'post' | 'put', path: string, data?: unknown) => {
    const res = await page.request[method](`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
    expect(res.ok(), `${path}: ${res.status()} ${await res.text()}`).toBeTruthy();
    return res.json();
  };
  return call;
}

/** Khoá có một đề IELTS General Viết (đề thi 60 phút) và một bài PET Viết (bài học), tạo từ mẫu rồi điền đề; một em đã kích hoạt mã. */
async function studentWithWritingCourse(page: Page, browser: Browser, addBeforePublish?: (call: ReturnType<typeof admin>, courseId: string, moduleId: string) => Promise<void>) {
  const center = await ownerOfNewCenter(page);
  grantCredits(center.slug, 10);
  const call = admin(page);
  const course = await call('post', '/courses', { title: 'Luyện thi Viết' });
  const tree = await call('post', `/courses/${course.id}/modules`, { title: 'Unit 1' });
  const moduleId: string = tree.modules[0].id;
  for (const [template, title, tasks] of [
    ['IELTS_WRITING_GENERAL', IELTS, ['Write a letter to your landlord about a box you left behind.', 'Children help to decide what the family buys. Do the advantages outweigh the disadvantages?']],
    ['PET_WRITING', PET, ['Emma is visiting your town. Write your reply.', 'Write an article about a good place to relax.']],
  ] as const) {
    const lesson = await call('post', `/courses/${course.id}/modules/${moduleId}/lessons/from-practice-template`, { template, title });
    for (const [index, node] of (lesson.activities as { id: string }[]).entries()) {
      const activity = await call('get', `/courses/${course.id}/activities/${node.id}`);
      const content = JSON.parse(JSON.stringify(activity.content).replace(PLACEHOLDER, tasks[index]));
      await call('put', `/courses/${course.id}/activities/${node.id}`, { type: activity.type, title: activity.title, section: activity.section, content });
    }
  }
  await addBeforePublish?.(call, course.id, moduleId);
  await call('post', `/courses/${course.id}/publish`, {});
  await call('post', '/code-batches', { courseId: course.id, quantity: 1, durationMonths: 3, validityFrom: 'ACTIVATION', requestId: crypto.randomUUID() });
  const [code] = availableCodes(center.slug);

  const email = `${unique('hs')}@example.com`;
  const context = await browser.newContext({ locale: 'vi-VN', viewport: page.viewportSize() ?? { width: 390, height: 844 } });
  const student = await context.newPage();
  // Khu quản trị và app học sinh cùng một địa chỉ của trung tâm.
  const home = new URL(page.url()).origin;
  await student.goto(`${home}/activate?code=${code}`);
  await student.getByLabel('Email', { exact: true }).fill(email);
  await student.getByRole('button', { name: 'Gửi mã' }).click();
  await student.getByLabel('Mã 6 số').fill(latestOtp(email));
  await student.getByRole('button', { name: 'Đăng nhập' }).click();
  await student.getByLabel(/Tôi đồng ý/).check();
  await student.getByRole('button', { name: 'Kích hoạt', exact: true }).click();
  await student.getByRole('link', { name: 'Vào thế giới' }).click();
  return { student, home, center, courseId: course.id as string };
}

/** Điện thoại có hai tab "Đề bài" và "Bài viết"; máy tính hiện cả hai cột. */
async function openPane(student: Page, name: 'Đề bài' | 'Bài viết') {
  const tab = student.getByRole('tab', { name });
  if (await tab.isVisible()) await tab.click();
}

const noSideScroll = (student: Page) => student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth);

test('đề viết: chọn theo hệ, viết hai Task, nộp thiếu thì hỏi lại, chờ chấm, giáo viên chấm theo tiêu chí, em thấy chuông và điểm', async ({ page, browser }) => {
  test.setTimeout(150_000);
  const { student, home } = await studentWithWritingCourse(page, browser);
  const phone = (student.viewportSize()?.width ?? 0) < 1024;

  // ── Chọn đề theo hệ, hệ đang chọn nằm trên địa chỉ ──
  await student.goto(`${home}/practice/writing`);
  await expect(student.getByRole('heading', { level: 1, name: 'Luyện viết' })).toBeVisible();
  const list = student.getByRole('list', { name: 'Luyện viết' });
  await expect(list.getByRole('listitem')).toHaveCount(1);
  await expect(list.getByText(PET)).toBeVisible();
  await student.getByRole('button', { name: /IELTS.*1 đề/ }).click();
  await expect(student).toHaveURL(/system=IELTS/);
  await expect(list.getByRole('listitem')).toHaveCount(1);
  await expect(list.getByText(IELTS)).toBeVisible();
  await expect(list.getByText('Chưa làm', { exact: true }).filter({ visible: true })).toBeVisible();
  expect(await noSideScroll(student)).toBe(true);
  await list.getByRole('link', { name: new RegExp(IELTS) }).filter({ visible: true }).first().click();

  // ── Phòng viết ──
  await student.getByRole('button', { name: 'Bắt đầu thi' }).click();
  await expect(student.getByRole('timer')).toBeVisible();
  const essay = student.getByLabel('Bài viết của em', { exact: true }).and(student.getByRole('textbox'));
  if (phone) await expect(essay).toBeHidden();
  else await expect(student.getByText('a box you left behind')).toBeVisible();
  await openPane(student, 'Bài viết');
  await essay.fill(words(160));
  await expect(student.getByText('đủ chữ rồi').first()).toBeVisible();
  // Đổi tab ở điện thoại không mất chữ.
  await openPane(student, 'Đề bài');
  await expect(student.getByText('a box you left behind')).toBeVisible();
  await openPane(student, 'Bài viết');
  await expect(essay).toHaveValue(words(160));

  await student.getByRole('button', { name: 'Sang Task 2' }).click();
  await openPane(student, 'Bài viết');
  await essay.fill(words(147));
  await expect(student.getByText('thiếu 103 chữ')).toBeVisible();
  await expect(student.getByText(/Đã lưu lúc/)).toBeVisible();
  await expect(student.getByRole('navigation', { name: 'Các câu viết' }).getByRole('button', { name: 'Task 1 · Đủ chữ' })).toBeVisible();
  await expect(student.getByRole('navigation', { name: 'Các câu viết' }).getByRole('button', { name: 'Task 2 · Đang viết' })).toHaveAttribute('aria-current', 'step');
  expect(await noSideScroll(student)).toBe(true);

  // Thiếu chữ: hỏi lại, "Viết tiếp" đưa con trỏ về ô viết.
  const submit = student.getByRole('button', { name: 'Nộp bài' }).filter({ visible: true });
  await submit.click();
  const dialog = student.getByRole('alertdialog', { name: 'Task 2 còn thiếu 103 chữ' });
  await expect(dialog.getByText('147 / 250')).toBeVisible();
  await expect(dialog.getByRole('button', { name: 'Viết tiếp' })).toBeFocused();
  await dialog.getByRole('button', { name: 'Viết tiếp' }).click();
  await expect(dialog).toBeHidden();
  await expect(essay).toBeFocused();
  await submit.click();
  await dialog.getByRole('button', { name: 'Vẫn nộp' }).click();

  // ── Chờ giáo viên chấm: em xem lại được bài vừa nộp ──
  await expect(student.getByRole('heading', { name: `Kết quả ${IELTS}` })).toBeVisible();
  await expect(student.getByRole('heading', { name: 'Em đã nộp bài rồi!' })).toBeVisible();
  await expect(student.getByText('Chờ giáo viên chấm')).toBeVisible();
  await expect(student.getByText('147 chữ')).toBeVisible();
  await student.getByRole('button', { name: 'Xem bài đã nộp' }).click();
  await expect(student.getByText(words(147), { exact: true })).toBeVisible();
  await expect(student.getByText(/AI/)).toHaveCount(0);
  expect(await noSideScroll(student)).toBe(true);

  await student.goto(`${home}/practice/writing?system=IELTS`);
  await expect(list.getByText('Chờ giáo viên chấm').filter({ visible: true })).toBeVisible();

  // ── Giáo viên chấm theo tiêu chí (qua API) ──
  const call = admin(page);
  const queue: Queue = await call('get', '/reports/exam-writings');
  expect(queue.items).toHaveLength(2);
  for (const item of queue.items) {
    const marks = item.wordCount === 160 ? [6, 6, 5, 6] : [7, 6, 6, 6];
    await call('put', `/reports/exam-writings/${item.attemptId}/${item.activityId}`, {
      criteria: Object.fromEntries(item.criteria.map((criterion, index) => [criterion.code, marks[index]])),
      comment: item.wordCount === 160 ? 'Thư rõ ba ý.' : 'Bài cần dài hơn.',
    });
  }

  // ── Chuông rồi điểm từng tiêu chí ──
  await student.goto(`${home}/notifications`);
  await student.getByRole('link', { name: new RegExp(`Đã chấm bài viết: ${IELTS}`) }).click();
  await student.waitForURL(/\/exams\/[^/]+\?result=[0-9a-f-]{36}$/);
  await expect(student.getByRole('heading', { name: 'Band Writing' })).toBeVisible();
  await expect(student.getByText('Giáo viên đã chấm')).toBeVisible();
  const table = student.getByRole('table');
  await expect(table.getByRole('columnheader', { name: 'Task 2' })).toBeVisible();
  await expect(table.getByRole('row', { name: /Task Achievement \/ Task Response.*6\/9.*7\/9/ })).toBeVisible();
  await expect(table.getByRole('row', { name: /Lexical Resource.*vốn từ.*5\/9.*6\/9/ })).toBeVisible();
  await expect(student.getByText('Bài cần dài hơn.')).toBeVisible();
  expect(await noSideScroll(student)).toBe(true);

  await student.goto(`${home}/practice/writing?system=IELTS`);
  await expect(list.getByText('Đã chấm', { exact: true }).filter({ visible: true })).toBeVisible();
  await expect(list.getByText(/Band \d\.\d/).filter({ visible: true })).toBeVisible();
  await list.getByRole('link', { name: new RegExp(IELTS) }).filter({ visible: true }).first().click();
  await expect(student.getByRole('heading', { name: 'Band Writing' })).toBeVisible();
  await student.context().close();
});

test('bài viết trong bài học: phòng viết có hai tab ở điện thoại, thiếu chữ thì nút không nổi và hỏi lại, AI chấm ghi điểm ước lượng', async ({ page, browser }) => {
  // Công tắc AI của nền tảng: bật trong lúc chạy rồi trả lại.
  const before = ['ai.enabled', 'ai.writing_practice_enabled'].map((key) => [key, settingValue(key)] as const);
  for (const [key] of before) setSetting(key, 'true');
  try {
    const { student, home, center } = await studentWithWritingCourse(page, browser);
    grantAiCredit(center.slug, 10);
    const phone = (student.viewportSize()?.width ?? 0) < 1024;

    await student.goto(`${home}/practice/writing?system=PET`);
    await student.getByRole('list', { name: 'Luyện viết' }).getByRole('link', { name: new RegExp(PET) }).filter({ visible: true }).first().click();
    await student.waitForURL(/\/courses\/[^/]+\/lessons\/[^/]+$/);
    // Em chưa học khoá này lần nào: app giới thiệu khoá trước, bấm mới vào bài.
    await student.getByRole('button', { name: 'Bắt đầu làm bài' }).click();
    const essay = student.getByRole('textbox', { name: 'Bài viết của em' });
    if (phone) await expect(essay).toBeHidden();
    else await expect(student.getByText('Emma is visiting your town')).toBeVisible();
    await openPane(student, 'Bài viết');
    await essay.fill(words(20));
    await expect(student.getByText('thiếu 80 chữ')).toBeVisible();
    await openPane(student, 'Đề bài');
    await expect(student.getByText('Emma is visiting your town')).toBeVisible();
    await openPane(student, 'Bài viết');
    await expect(essay).toHaveValue(words(20));
    expect(await noSideScroll(student)).toBe(true);

    // AI chấm bài (cổng giả): luôn ghi là điểm ước lượng.
    await student.getByRole('button', { name: /AI chấm bài/ }).click();
    await expect(student.getByText('AI chấm, điểm ước lượng')).toBeVisible();
    await expect(student.getByText('Tổng ước lượng')).toBeVisible();
    expect(await noSideScroll(student)).toBe(true);

    await student.getByRole('button', { name: 'Đã xong, tiếp tục' }).click();
    const dialog = student.getByRole('alertdialog', { name: 'Bài viết của em còn thiếu 80 chữ' });
    await dialog.getByRole('button', { name: 'Viết tiếp' }).click();
    await expect(dialog).toBeHidden();
    await essay.fill(words(100));
    await expect(student.getByText('đủ chữ rồi').first()).toBeVisible();
    await student.getByRole('button', { name: 'Đã xong, tiếp tục' }).click();
    await expect(student.getByRole('alertdialog')).toHaveCount(0);
    await expect(student.getByRole('button', { name: 'Đã xong, tiếp tục' })).toHaveCount(0);
    await student.context().close();
  } finally {
    for (const [key, value] of before) setSetting(key, value);
  }
});

test('bài viết trong bài học không mất: rời trang khi đang viết, mở lại bài đã nộp, sửa rồi nộp bài mới', async ({ page, browser }) => {
  test.setTimeout(120_000);
  const { student, home } = await studentWithWritingCourse(page, browser);
  await student.goto(`${home}/practice/writing?system=PET`);
  await student.getByRole('list', { name: 'Luyện viết' }).getByRole('link', { name: new RegExp(PET) }).filter({ visible: true }).first().click();
  await student.waitForURL(/\/courses\/[^/]+\/lessons\/[^/]+$/);
  await student.getByRole('button', { name: 'Bắt đầu làm bài' }).click();
  const essay = student.getByRole('textbox', { name: 'Bài viết của em' });
  const done = student.getByRole('button', { name: 'Đã xong, tiếp tục' });
  const lesson = student.url();

  // ── Đang viết dở mà tải lại trang: chữ còn nguyên, nút dùng được ngay ──
  await openPane(student, 'Bài viết');
  await essay.fill(words(20));
  await expect(student.getByText('Bài đã lưu trên máy này.')).toBeVisible();
  await student.reload();
  await expect(essay).toHaveValue(words(20));
  await expect(student.getByText('Bài em đang viết dở đây, em viết tiếp nhé.')).toBeVisible();
  await expect(done).toBeEnabled();
  expect(await noSideScroll(student)).toBe(true);

  // Xoá trắng thì lần sau không hiện lại bản cũ.
  await essay.fill('');
  await expect(done).toBeDisabled();
  await student.reload();
  await expect(essay.or(student.getByRole('tab', { name: 'Bài viết' })).first()).toBeVisible();
  await openPane(student, 'Bài viết');
  await expect(essay).toHaveValue('');

  // ── Nộp rồi mở lại: hiện bài đã nộp, lấy từ máy chủ ──
  await essay.fill(words(100));
  await done.click();
  await expect(student.getByRole('button', { name: 'Bài tiếp theo' }).or(student.getByRole('button', { name: 'Tiếp tục' })).first()).toBeVisible();
  const first = (await (await student.request.get(`${home}/api/student/courses/${lesson.split('/courses/')[1]}/review`)).json()).activities[0];
  expect(first.answer.text).toBe(words(100));
  await student.goto(`${lesson}?activity=${first.activityId}`);
  await expect(essay).toHaveValue(words(100));
  await expect(student.getByText(/Đây là bài em nộp lần trước/)).toBeVisible();
  if (process.env.SHOTS) await student.screenshot({ path: `${process.env.SHOTS}/viet-mo-lai-${student.viewportSize()!.width}.png`, animations: 'disabled' });

  // ── Sửa rồi nộp lại: lần sau hiện bài mới ──
  await essay.fill(words(120));
  await done.click();
  await expect(done).toHaveCount(0);
  await student.goto(`${lesson}?activity=${first.activityId}`);
  await expect(essay).toHaveValue(words(120));

  // ── Không đọc được bài đã nộp: nói thật và cho thử lại, không hiện ô trống như chưa từng viết ──
  await student.route('**/lessons/*/review', (route) => route.fulfill({ status: 500, json: { code: 'INTERNAL', message: 'Lỗi' } }));
  await student.reload();
  await expect(student.getByText('Chưa mở được bài em đã nộp.')).toBeVisible();
  await student.unroute('**/lessons/*/review');
  await student.getByRole('button', { name: 'Thử lại' }).click();
  await expect(essay).toHaveValue(words(120));
  await student.context().close();
});

test('bài viết IELTS trong bài học: bật công tắc IELTS, TOEIC thì có nút AI chấm, kết quả ghi band ước lượng và đang thử nghiệm', async ({ page, browser }) => {
  test.setTimeout(120_000);
  const before = ['ai.enabled', 'ai.writing_practice_enabled', 'ai.writing_practice_ielts_toeic_enabled'].map((key) => [key, settingValue(key)] as const);
  for (const [key] of before) setSetting(key, 'true');
  try {
    let lessonId = '';
    const { student, home, center, courseId } = await studentWithWritingCourse(page, browser, async (call, course, moduleId) => {
      const tree = await call('post', `/courses/${course}/modules/${moduleId}/lessons`, { title: 'IELTS luyện tập', kind: 'STANDARD' });
      lessonId = tree.modules[0].lessons.at(-1).id;
      await call('post', `/courses/${course}/lessons/${lessonId}/activities`, {
        type: 'WRITING',
        title: 'Task 2',
        content: { prompt: [{ type: 'TEXT', markdown: 'Some people prefer to study alone. Discuss.' }], aiGuide: { rubric: 'IELTS_GENERAL', taskType: 'IELTS_TASK_2' } },
      });
    });
    grantAiCredit(center.slug, 10);

    await student.goto(`${home}/courses/${courseId}/lessons/${lessonId}`);
    await student.getByRole('button', { name: 'Bắt đầu làm bài' }).click();
    await openPane(student, 'Bài viết');
    await student.getByRole('textbox', { name: 'Bài viết của em' }).fill(words(30));
    await student.getByRole('button', { name: /AI chấm bài/ }).click();
    await expect(student.getByText('AI chấm, điểm ước lượng')).toBeVisible();
    await expect(student.getByText(/Máy chấm hệ này còn đang thử nghiệm/)).toBeVisible();
    await expect(student.getByText('Band ước lượng')).toBeVisible();
    expect(await noSideScroll(student)).toBe(true);
    await student.context().close();
  } finally {
    for (const [key, value] of before) setSetting(key, value);
  }
});
