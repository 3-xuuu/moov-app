import { expect, test, type Browser, type Page } from '@playwright/test';
import { writeFileSync } from 'node:fs';
import { availableCodes, grantCredits, latestEmailLink, latestOtp, resetRateLimits } from './e2e/devDb';
import { login, PASSWORD } from './e2e/helpers';

// Dữ liệu giả cho ảnh marketing: trung tâm, học sinh, email đều là bịa (example.com).
const CENTER_NAME = 'Bé Vui Học';
const OWNER = `owner.bevuihoc.${Date.now().toString(36)}@example.com`;

test.setTimeout(600_000);
test.use({ locale: 'vi-VN', viewport: { width: 1366, height: 860 } });

const UNITS = [
  { title: 'Unit 1 · Animals', lessons: ['Pets at home', 'Farm friends', 'Wild animals'] },
  { title: 'Unit 2 · Colours', lessons: ['Rainbow colours', 'My favourite toy', 'Colour the garden'] },
  { title: 'Unit 3 · My family', lessons: ['Hello, family!', 'At the park', 'Birthday party'] },
];

const QUESTIONS: Array<[string, string, string[]]> = [
  ['Con mèo tiếng Anh là gì?', 'cat', ['dog', 'cat', 'bird']],
  ['Chọn từ đúng: "I have a ___." (con chó)', 'dog', ['dog', 'fish', 'duck']],
  ['Màu đỏ tiếng Anh là gì?', 'red', ['blue', 'green', 'red']],
];

async function api(page: Page, method: 'post' | 'patch' | 'put', path: string, data: unknown) {
  const origin = new URL(page.url()).origin;
  const res = await page.request[method](`${origin}${path}`, { headers: { Origin: origin }, data });
  expect(res.ok(), `${path}: ${res.status()} ${await res.text()}`).toBeTruthy();
  return res.status() === 204 ? null : res.json();
}

async function student(browser: Browser, slug: string, code: string, email: string, nickname: string, lessonsToDo: number, lessons: Array<{ id: string; acts: Array<{ id: string; correct: string }> }>, courseId: string) {
  const context = await browser.newContext({ locale: 'vi-VN', viewport: { width: 390, height: 844 } });
  const p = await context.newPage();
  await p.goto(`http://${slug}.app.localhost:3000/activate?code=${code}`);
  await p.getByLabel('Email', { exact: true }).fill(email);
  await p.getByRole('button', { name: 'Gửi mã' }).click();
  await p.getByLabel('Mã 6 số').fill(latestOtp(email));
  await p.getByRole('button', { name: 'Đăng nhập' }).click();
  await p.getByLabel(/Tôi đồng ý/).check();
  await p.getByRole('button', { name: 'Kích hoạt', exact: true }).click();
  await expect(p.getByRole('heading', { name: 'Mở khoá thành công!' })).toBeVisible();
  await api(p, 'put', '/api/student/nickname', { nickname });
  for (const lesson of lessons.slice(0, Math.min(lessonsToDo, 4))) {
    for (const act of lesson.acts) {
      await api(p, 'post', `/api/student/courses/${courseId}/activities/${act.id}/attempts`, {
        clientAttemptId: crypto.randomUUID(),
        answer: { optionIds: [act.correct] },
        activeMs: 40_000,
      });
    }
  }
  await context.storageState({ path: `${__dirname}/state-${nickname.replace(/\s/g, '')}.json` });
  await context.close();
}

test('seed demo', async ({ page, browser }) => {
  resetRateLimits();
  await page.goto('/register');
  await page.getByLabel('Tên trung tâm').fill(CENTER_NAME);
  await page.getByLabel('Họ tên người phụ trách').fill('Nguyễn Minh An');
  await page.getByLabel('Email đăng nhập').fill(OWNER);
  await page.getByLabel('Quốc gia của trung tâm').selectOption('VN');
  await page.getByLabel(/Tôi đồng ý/).check();
  const registered = page.waitForResponse((r) => r.url().includes('/api/public/centers/register') && r.request().method() === 'POST');
  await page.getByRole('button', { name: 'Tạo trung tâm' }).click();
  const { slug } = (await (await registered).json()) as { slug: string };
  await expect(page.getByRole('heading', { name: 'Kiểm tra email của bạn' })).toBeVisible();
  await page.goto(latestEmailLink(OWNER, 'setPasswordUrl'));
  await page.getByLabel('Mật khẩu mới').fill(PASSWORD);
  await page.getByLabel('Nhập lại mật khẩu').fill(PASSWORD);
  await page.getByRole('button', { name: 'Lưu mật khẩu' }).click();
  await expect(page.getByText('Đã lưu mật khẩu')).toBeVisible();
  await page.goto('/login');
  await login(page, OWNER);
  await page.waitForURL(`http://${slug}.app.localhost:3000/admin`);
  grantCredits(slug, 200);

  const course = await api(page, 'post', '/api/admin/courses', { title: 'Cambridge Starters', subject: 'LANGUAGE', teachingLanguage: 'en' });
  await api(page, 'patch', `/api/admin/courses/${course.id}`, {
    title: 'Cambridge Starters',
    description: 'Tiếng Anh cho bé 6 đến 8 tuổi, theo chuẩn Cambridge Starters.',
    world: 'sky',
  });
  const lessons: Array<{ id: string; acts: Array<{ id: string; correct: string }> }> = [];
  for (const unit of UNITS) {
    let tree = await api(page, 'post', `/api/admin/courses/${course.id}/modules`, { title: unit.title });
    const moduleId = tree.modules[tree.modules.length - 1].id;
    for (const title of unit.lessons) {
      tree = await api(page, 'post', `/api/admin/courses/${course.id}/modules/${moduleId}/lessons`, { title, kind: 'STANDARD' });
      const mod = tree.modules.find((m: { id: string }) => m.id === moduleId);
      const lessonId = mod.lessons[mod.lessons.length - 1].id;
      const acts: Array<{ id: string; correct: string }> = [];
      if (title === 'My favourite toy') {
        await api(page, 'post', `/api/admin/courses/${course.id}/lessons/${lessonId}/activities`, {
          type: 'MATCH',
          title: 'Nối từ với nghĩa',
          content: { pairs: [
            { id: 'a', left: 'ball', right: 'quả bóng' },
            { id: 'b', left: 'teddy bear', right: 'gấu bông' },
            { id: 'c', left: 'kite', right: 'cái diều' },
            { id: 'd', left: 'robot', right: 'người máy' },
          ], explanation: 'Giỏi lắm!' },
        });
      }
      for (const [prompt, right, options] of QUESTIONS) {
        const opts = options.map((text, i) => ({ id: `o${i}`, text, correct: text === right }));
        const created = await api(page, 'post', `/api/admin/courses/${course.id}/lessons/${lessonId}/activities`, {
          type: 'MCQ',
          title: 'Chọn đáp án đúng',
          content: { prompt: [{ type: 'TEXT', markdown: prompt }], options: opts, multiple: false, explanation: 'Giỏi lắm!' },
        });
        const node = created.modules.flatMap((m: { lessons: Array<{ id: string; activities: Array<{ id: string }> }> }) => m.lessons).find((l: { id: string }) => l.id === lessonId);
        acts.push({ id: node.activities[node.activities.length - 1].id, correct: opts.find((o) => o.correct)!.id });
      }
      lessons.push({ id: lessonId, acts });
    }
  }
  await api(page, 'post', `/api/admin/courses/${course.id}/publish`, {});
  await api(page, 'post', '/api/admin/code-batches', { courseId: course.id, quantity: 8, durationMonths: 6, validityFrom: 'ACTIVATION', requestId: crypto.randomUUID() });
  const codes = availableCodes(slug);

  const kids: Array<[string, number]> = [['Sóc Nhí', 4], ['Mèo Mướp', 6], ['Cá Heo Xanh', 5], ['Thỏ Ngọc', 3], ['Gấu Bông', 2]];
  for (const [i, [nick, n]] of kids.entries()) {
    await student(browser, slug, codes[i], `demo.kid${i}.${Date.now().toString(36)}@example.com`, nick, n, lessons, course.id);
  }
  writeFileSync(`${__dirname}/demo.json`, JSON.stringify({ slug, owner: OWNER, password: PASSWORD, courseId: course.id, lessons, freeCode: codes[6] }, null, 2));
});
