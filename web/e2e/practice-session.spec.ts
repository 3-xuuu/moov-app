import { expect, test, type Page } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { skipIntro, studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

type Activity = { id: string; type: string };

/** Em nộp thẳng qua api: chuẩn bị dữ liệu, phần cần nhìn trên màn hình là lượt ôn và thử thách. */
async function submit(student: Page, home: string, courseId: string, activityId: string, answer: unknown) {
  const res = await student.request.post(`${home}/api/student/courses/${courseId}/activities/${activityId}/attempts`, {
    headers: { Origin: home },
    data: { clientAttemptId: crypto.randomUUID(), answer },
  });
  expect(res.ok(), await res.text()).toBeTruthy();
}

/** Chọn một đáp án cho câu đang hiện (trắc nghiệm hoặc bài đọc Đúng/Sai) rồi sang câu kế. */
async function answerCurrent(student: Page) {
  const choice = student.getByRole('radio', { name: 'Blue' }).or(student.getByRole('radio', { name: 'Đúng (True)' }));
  await choice.check();
  await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
  await student.getByRole('button', { name: /^(Tiếp tục|Hoàn thành bài học)$/ }).click();
}

test('Ôn câu sai: làm sai, ôn lại đúng thì câu biến khỏi danh sách', async ({ page, browser }) => {
  const { student, home, courseId } = await studentWithCourse(page, browser, 1);
  const tree = await (await page.request.get(`${new URL(page.url()).origin}/api/admin/courses/${courseId}`)).json();
  const [mcq] = tree.modules[0].lessons[0].activities as Activity[];
  await skipIntro(student);
  await submit(student, home, courseId, mcq.id, { optionIds: ['b'] });

  await student.goto(`${home}/practice`);
  await student.getByRole('link', { name: /Ôn câu sai/ }).click();
  await expect(student.getByRole('heading', { level: 1, name: 'Ôn câu sai' })).toBeVisible();
  await answerCurrent(student);
  await expect(student.getByText('Đã hết câu trong lượt ôn này.')).toBeVisible();

  await student.goto(`${home}/practice`);
  await expect(student.getByRole('heading', { level: 1, name: 'Luyện tập' })).toBeVisible();
  await expect(student.getByRole('link', { name: /Sổ tay từ vựng/ })).toBeVisible();
  await expect(student.getByRole('link', { name: /Ôn câu sai/ })).toHaveCount(0);
});

test('Thử thách hôm nay: làm đủ 5 bài thì nhận được thưởng', async ({ page, browser }) => {
  const { student, home, courseId } = await studentWithCourse(page, browser, 3);
  const origin = new URL(page.url()).origin;
  const admin = async (path: string, data: unknown) => {
    const res = await page.request.post(`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
    expect(res.ok(), `${path}: ${res.status()} ${await res.text()}`).toBeTruthy();
  };
  const lessonOf = async () => (await (await page.request.get(`${origin}/api/admin/courses/${courseId}`)).json()).modules[0].lessons[0] as { id: string; activities: Activity[] };
  const { id: lessonId } = await lessonOf();
  for (let i = 1; i <= 3; i++) {
    await admin(`/courses/${courseId}/lessons/${lessonId}/activities`, {
      type: 'PASSAGE',
      title: `Đọc ${i}`,
      content: { blocks: [{ type: 'TEXT', markdown: `The giraffe is tall (${i}).` }], questions: [{ id: 'q1', kind: 'TFNG', prompt: 'The giraffe is tall.', answer: 'TRUE' }] },
    });
  }
  await admin(`/courses/${courseId}/publish`, {});
  const { activities } = await lessonOf();
  await skipIntro(student);
  for (const mcq of activities.filter((a) => a.type === 'MCQ')) await submit(student, home, courseId, mcq.id, { optionIds: ['b'] });
  await submit(student, home, courseId, activities.find((a) => a.type === 'PASSAGE')!.id, { answers: { q1: { value: 'TRUE' } } });

  await student.goto(`${home}/practice`);
  const card = student.getByRole('link', { name: /Thử thách hôm nay/ });
  await expect(card).toContainText('0/5');
  await card.click();
  for (let i = 0; i < 5; i++) {
    await expect(student.locator('progress')).toHaveAttribute('value', String(i + 1));
    await answerCurrent(student);
  }
  await expect(student.getByText('Đã hết câu trong lượt ôn này.')).toBeVisible();

  await student.goto(`${home}/quests`);
  const row = student.getByRole('listitem').filter({ hasText: 'Hoàn thành 5 bài luyện hôm nay' });
  await row.getByRole('button', { name: 'Nhận' }).click();
  await expect(row.getByText('Đã nhận')).toBeVisible();
});
