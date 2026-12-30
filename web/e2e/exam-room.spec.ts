import { expect, test } from '@playwright/test';
import { studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });

const id = (n: number) => `00000000-0000-4000-8000-${String(n).padStart(12, '0')}`;
const exam = (n: number, course: number, courseTitle: string, title: string, role: string | null, more: object = {}, rules: object = {}) => ({
  courseId: id(course), courseTitle, lessonId: id(100 + n), title, timeLimitMinutes: 15, scoreScale: 'NONE', sections: [], last: null,
  rules: role ? { role, passMode: 'PERCENT', passScore: 70, maxAttempts: null, attemptsUsed: 0, waitHours: 0, requiresMock: false, passed: false, ...rules } : null, ...more,
});
const done = { last: { status: 'SUBMITTED', submittedAt: '2026-12-20T03:00:00Z', pointsEarned: 9, pointsPossible: 10 } };

test('phòng thi: đề làm dở ở trên cùng, đề chia ba nhóm và gom theo khoá, quay lại vẫn đúng nhóm', async ({ page, browser }, testInfo) => {
  const { student, home } = await studentWithCourse(page, browser, 1);
  const [a, b, c] = ['Moov Little Coders: Story & Motion', 'Moov Global Game & Animation Creator', 'MOOV ENGLISH – DISCOVERY PRE-A1'];
  await student.route('**/api/student/exams', (route) =>
    route.fulfill({
      json: [
        exam(1, 1, a, 'Thử thách chặng 1: Nhân vật biết đi', 'CHECKPOINT', { last: { status: 'IN_PROGRESS' } }, { bestPercent: 30 }),
        exam(2, 1, a, 'Thử thách chặng 2: Nhân vật biểu diễn', 'CHECKPOINT', done, { bestPercent: 90, passed: true }),
        exam(3, 1, a, 'Thử thách chặng 3: Kể chuyện nhiều cảnh', 'CHECKPOINT'),
        exam(4, 1, a, 'Thi thử 1', 'MOCK'),
        exam(5, 1, a, 'Thi chứng chỉ', 'CERT', {}, { maxAttempts: 3, lockedCode: 'EXAM_LOCKED', lockedReason: 'Em cần đạt một đề thi thử trước.' }),
        exam(6, 2, b, 'Thử thách chặng 1: Nhân vật, tọa độ và hình ảnh', 'CHECKPOINT'),
        exam(7, 3, c, 'Chapter check: Vocabulary Foundation', 'CHECKPOINT'),
        exam(8, 3, c, 'Đề thi thử Pre-A1', null),
      ],
    }),
  );
  await student.goto(`${home}/exams`);

  const resume = student.getByRole('region', { name: 'Đang làm dở' });
  await expect(resume.getByRole('link', { name: 'Làm tiếp: Thử thách chặng 1: Nhân vật biết đi' })).toBeVisible();

  // Nhóm đầu mở sẵn, chỉ khoá đầu mở; đề của nhóm khác không hiện.
  const types = student.getByRole('group', { name: 'Lọc theo loại đề' });
  await expect(types.getByRole('button', { name: 'Thử thách chặng (4)' })).toHaveAttribute('aria-pressed', 'true');
  const first = student.getByRole('list', { name: a });
  await expect(first.getByRole('listitem')).toHaveCount(2);
  await expect(first.getByText('Đã đạt', { exact: true })).toBeVisible();
  await expect(student.getByText('Thi thử 1')).toHaveCount(0);
  await expect(student.getByText('Chapter check: Vocabulary Foundation')).toBeHidden();
  await student.screenshot({ path: testInfo.outputPath('phong-thi.png') });
  await student.getByRole('heading', { level: 2, name: c }).click();
  await expect(student.getByText('Chapter check: Vocabulary Foundation')).toBeVisible();

  // Đề không đặt vai trò nằm chung nhóm Thi thử; đề khoá thì có lý do, không có nút.
  await types.getByRole('button', { name: 'Thi thử (2)' }).click();
  await expect(student.getByText('Đề thi thử Pre-A1')).toBeVisible();
  await types.getByRole('button', { name: 'Thi chứng chỉ (1)' }).click();
  await expect(student.getByText('Em cần đạt một đề thi thử trước.')).toBeVisible();
  await expect(student.getByRole('link', { name: /Thi chứng chỉ/ })).toHaveCount(0);
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);

  await student.reload();
  await expect(types.getByRole('button', { name: 'Thi chứng chỉ (1)' })).toHaveAttribute('aria-pressed', 'true');
});
