import { expect, test } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { skipIntro, studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

const LONG = Array.from({ length: 9 }, (_, i) => `Paragraph ${i + 1}. The giraffe is the tallest land animal and it eats leaves from very high trees in the dry season.`).join('\n\n');
const question = (id: string, prompt: string) => ({ id, kind: 'MCQ', prompt, options: [{ id: 'a', text: `Giraffe ${id}`, correct: true }, { id: 'b', text: `Cat ${id}` }] });

test('đoạn văn dài: điện thoại có hai tab nhớ chỗ đang đọc, máy tính hai cột; bài viết dài không chui xuống dưới thanh nút', async ({ page, browser, isMobile }) => {
  test.setTimeout(90_000);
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
  const reading = await lesson('Reading', { type: 'PASSAGE', title: 'Giraffes', content: { blocks: [{ type: 'TEXT', markdown: LONG }], questions: ['q1', 'q2', 'q3'].map((id) => question(id, `Which animal? (${id})`)) } });
  const short = await lesson('Short', { type: 'PASSAGE', title: 'Short one', content: { blocks: [{ type: 'TEXT', markdown: 'The giraffe is tall.' }], questions: [question('q1', 'Which animal is tall?')] } });
  const writing = await lesson('Writing', { type: 'WRITING', title: 'My city', content: { prompt: [{ type: 'TEXT', markdown: 'Describe your city.' }] } });
  await post('/publish', {});
  await student.goto(`${home}/map`);
  await skipIntro(student);

  await student.goto(`${home}/courses/${courseId}/lessons/${reading}`);
  const text = student.getByText('Paragraph 1.');
  const answer = student.getByRole('radio', { name: 'Giraffe q1' });
  await expect(text).toBeVisible();
  if (isMobile) {
    await expect(answer).toBeHidden();
    await expect(student.getByRole('tab', { name: 'Câu hỏi' })).toContainText('0/3');
    // Đọc tới giữa đoạn, sang câu hỏi, quay lại: vẫn ở chỗ cũ. Tab dính trên cùng nên bấm được từ giữa đoạn.
    await student.evaluate(() => window.scrollTo(0, 420));
    await student.getByRole('tab', { name: 'Câu hỏi' }).click();
    await expect(text).toBeHidden();
    await answer.check({ force: true });
    await expect(student.getByRole('tab', { name: 'Câu hỏi' })).toContainText('1/3');
    await student.getByRole('tab', { name: 'Đoạn văn' }).click();
    await expect.poll(() => student.evaluate(() => Math.round(window.scrollY))).toBe(420);
    await student.getByRole('tab', { name: 'Câu hỏi' }).click();
    await expect(answer).toBeChecked();
  } else {
    // Hai cột: đoạn văn vẫn trước mắt khi em trả lời câu cuối.
    await expect(student.getByRole('tab', { name: 'Câu hỏi' })).toBeHidden();
    await student.getByRole('radio', { name: 'Giraffe q3' }).check({ force: true });
    await expect(text).toBeInViewport();
    const [left, right] = [(await text.boundingBox())!, (await student.getByText('Which animal? (q3)').boundingBox())!];
    expect(right.x).toBeGreaterThan(left.x + 300);
  }
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
  await expect(student.getByText('Đúng 1/3 câu')).toBeVisible();

  // Đoạn ngắn thì không chia tab.
  await student.goto(`${home}/courses/${courseId}/lessons/${short}`);
  await expect(student.getByText('The giraffe is tall.')).toBeVisible();
  await expect(student.getByRole('radio', { name: 'Giraffe q1' })).toBeVisible();
  await expect(student.getByRole('tab')).toHaveCount(0);

  // Bài viết dài: dòng đang gõ luôn nằm trên thanh nút ghim đáy.
  await student.goto(`${home}/courses/${courseId}/lessons/${writing}`);
  if (isMobile) await student.getByRole('tab', { name: 'Bài viết' }).click();
  const box = student.getByRole('textbox');
  await box.click();
  for (let i = 1; i <= 26; i++) {
    await student.keyboard.type(`Line ${i}`);
    await student.keyboard.press('Enter');
  }
  await student.keyboard.type('The end');
  const bar = (await student.getByRole('button', { name: 'Đã xong, tiếp tục' }).boundingBox())!;
  if (isMobile) await expect.poll(async () => { const now = (await box.boundingBox())!; return now.y + now.height; }).toBeLessThanOrEqual(bar.y);
});
