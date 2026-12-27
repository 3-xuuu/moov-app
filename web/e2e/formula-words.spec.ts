import { expect, test } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { skipIntro, studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN', actionTimeout: 10_000 });
test.beforeEach(() => resetRateLimits());

test('công thức ở đáp án và lời giải, đáp án khác nhau ở chữ hoa, dấu nháy cong của iPhone, số từ tối thiểu', async ({ page, browser, isMobile }, info) => {
  test.setTimeout(120_000);
  const { student, home, courseId } = await studentWithCourse(page, browser, 1);
  const origin = home.replace(/\/$/, '');
  const post = async (path: string, data: unknown) => {
    const res = await page.request.post(`${origin}/api/admin/courses/${courseId}${path}`, { headers: { Origin: origin }, data });
    expect(res.ok(), `${path} ${res.status()} ${await res.text()}`).toBeTruthy();
    return res.status() === 204 ? null : res.json();
  };
  const tree = await (await page.request.get(`${origin}/api/admin/courses/${courseId}`)).json();
  const lesson = async (title: string, activity: unknown) => {
    const next = await post(`/modules/${tree.modules[0].id}/lessons`, { title, kind: 'STANDARD' });
    const id: string = next.modules[0].lessons.at(-1).id;
    await post(`/lessons/${id}/activities`, activity);
    return id;
  };
  const math = await lesson('Toán', {
    type: 'MCQ',
    title: 'Thể tích',
    content: {
      prompt: [{ type: 'TEXT', markdown: 'Chọn đáp án đúng.' }],
      options: [
        { id: 'a', text: 'V = $$\\frac{\\sqrt{3}}{6}a^3$$', correct: true },
        { id: 'b', text: '2 * a_b * c #1, giá $5' },
        { id: 'c', text: 'AABB' },
        { id: 'd', text: 'AaBb' },
      ],
      multiple: false,
      explanation: 'Vì $$\\int_0^{\\pi/2} \\sin x\\,dx = 1$$ nên *giữ* nguyên dấu_sao.',
    },
  });
  const plain = await lesson('Thường', { type: 'MCQ', title: 'Không công thức', content: { prompt: [{ type: 'TEXT', markdown: 'Chọn.' }], options: [{ id: 'a', text: 'CO', correct: true }, { id: 'b', text: 'Co' }], multiple: false } });
  const fill = await lesson('Điền', { type: 'FILL_BLANK', title: 'Phủ định', content: { text: 'She {{1}} tea.', blanks: [{ answers: ["doesn't like"], caseSensitive: false }] } });
  const writing = await lesson('Viết', { type: 'WRITING', title: 'My city', content: { prompt: [{ type: 'TEXT', markdown: 'Describe your city.' }], minWords: 100, maxWords: 150 } });
  await post('/publish', {});
  await student.goto(`${home}/map`);
  await skipIntro(student);

  // Bài không có công thức thì không tải KaTeX.
  const loaded: string[] = [];
  student.on('response', (res) => {
    if (/katex|KaTeX/i.test(res.url())) loaded.push(res.url());
  });
  await student.goto(`${home}/courses/${courseId}/lessons/${plain}`);
  await expect(student.getByRole('radio', { name: 'Co', exact: true })).toBeVisible();
  expect(loaded).toEqual([]);

  await student.goto(`${home}/courses/${courseId}/lessons/${math}`);
  const formula = student.locator('label .katex');
  await expect(formula).toHaveCount(1);
  await expect(student.getByText('$$')).toHaveCount(0);
  await expect(student.getByText('2 * a_b * c #1, giá $5', { exact: true })).toBeVisible();
  await expect(student.getByText('AaBb', { exact: true })).toBeVisible();
  // Phân số không bị khung cuộn cắt.
  expect(await formula.evaluate((el) => { const box = el.parentElement!; return box.scrollHeight - box.clientHeight; })).toBeLessThanOrEqual(1);
  await student.screenshot({ path: info.outputPath('options.png'), fullPage: true });
  await student.getByRole('radio').first().check({ force: true });
  await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
  const why = student.locator('p', { hasText: 'Giải thích' }).filter({ has: student.locator('.katex') });
  await expect(why).toContainText('nên *giữ* nguyên dấu_sao.');
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  await student.screenshot({ path: info.outputPath('explanation.png'), fullPage: true });

  // Xem lại bài: lời giải do robot đọc dần từng từ, công thức vẫn là một từ.
  await student.goto(`${home}/courses/${courseId}/lessons/${math}/review`);
  await student.getByRole('button', { name: /Thể tích/ }).or(student.getByRole('link', { name: /Thể tích/ })).first().click();
  const bubble = student.getByRole('region', { name: 'Lời giải' }).or(student.locator('section', { has: student.getByRole('group') })).last();
  await expect(bubble.locator('.katex')).toHaveCount(1);
  await expect(bubble).toContainText('nên *giữ* nguyên dấu_sao.');
  // Cả lựa chọn lẫn lời giải đều vẽ xong, không còn ô chờ.
  await expect(student.locator('.katex').filter({ visible: true })).toHaveCount(2);
  await student.screenshot({ path: info.outputPath('review.png'), fullPage: true });

  await student.goto(`${home}/courses/${courseId}/lessons/${fill}`);
  await student.getByRole('textbox').first().fill('doesn\u2019t like');
  await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
  await expect(student.locator('[data-correct-answer]')).toHaveCount(0);
  await expect(student.getByText(/Chính xác|Đúng rồi|Tuyệt/).first()).toBeVisible();

  await student.goto(`${home}/courses/${courseId}/lessons/${writing}`);
  if (isMobile) await student.getByRole('tab', { name: 'Bài viết' }).click();
  await student.getByRole('textbox').first().fill(Array.from({ length: 60 }, (_, i) => `word${i}`).join(' '));
  await expect(student.getByText(/thiếu 40 (chữ|từ)/).first()).toBeVisible();
  await student.screenshot({ path: info.outputPath('words.png'), fullPage: true });
});

test('phòng viết: hai bài đòi 150 và 250 chữ chỉ được coi là cặp IELTS khi đề chấm theo band', async ({ page, browser }, info) => {
  test.setTimeout(90_000);
  const { student, home, courseId } = await studentWithCourse(page, browser, 1);
  const origin = home.replace(/\/$/, '');
  const base = `${origin}/api/admin/courses/${courseId}`;
  const headers = { Origin: origin };
  const send = async (method: 'post' | 'put', path: string, data: unknown) => {
    const res = await page.request[method](`${base}${path}`, { headers, data });
    expect(res.ok(), `${path} ${res.status()} ${await res.text()}`).toBeTruthy();
    return res.status() === 204 ? null : res.json();
  };
  const tree = await (await page.request.get(base)).json();
  const exam = async (title: string, scoreScale: 'NONE' | 'IELTS_BAND') => {
    const next = await send('post', `/modules/${tree.modules[0].id}/lessons`, { title, kind: 'EXAM' });
    const id: string = next.modules[0].lessons.at(-1).id;
    for (const [name, minWords] of [['Bài một', 150], ['Bài hai', 250]] as const) {
      await send('post', `/lessons/${id}/activities`, { type: 'WRITING', title: name, section: 'Writing', content: { prompt: [{ type: 'TEXT', markdown: `Write ${name}.` }], minWords } });
    }
    await send('put', `/lessons/${id}/exam-config`, { sections: [{ name: 'Writing', minutes: 60 }], scoreScale, scoreTable: {} });
    return id;
  };
  const plain = await exam('Đề thường', 'NONE');
  const ielts = await exam('Đề IELTS', 'IELTS_BAND');
  await send('post', '/publish', {});
  await student.goto(`${home}/map`);
  await skipIntro(student);
  for (const [id, pair] of [[plain, false], [ielts, true]] as const) {
    await student.goto(`${home}/courses/${courseId}/exams/${id}`);
    await student.getByRole('button', { name: 'Bắt đầu thi' }).click();
    await expect(student.getByText('Write Bài một.')).toBeVisible();
    await expect(student.getByText('Em nên dành khoảng 20 phút cho bài này.')).toHaveCount(pair ? 1 : 0);
    await student.screenshot({ path: info.outputPath(`${pair ? 'ielts' : 'thuong'}.png`) });
  }
});
