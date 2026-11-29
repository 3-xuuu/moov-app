import { expect, type Browser, type Page } from '@playwright/test';
import { availableCodes, grantCredits, latestOtp } from './devDb';
import { ownerOfNewCenter, unique } from './helpers';

/**
 * Trung tâm mới, một khoá 1 chặng 1 bài `questions` câu trắc nghiệm (đáp án đúng luôn là "Blue"), một học sinh đã kích hoạt mã và
 * đăng nhập. Dùng chung cho các e2e của app học sinh cần "một em đã có khoá".
 */
export async function studentWithCourse(page: Page, browser: Browser, questions = 5, withFlashcards = false, withHints = false, withSpeaking = false, withCodeGrid = false) {
  const center = await ownerOfNewCenter(page);
  grantCredits(center.slug, 10);
  const origin = new URL(page.url()).origin;
  const post = async (path: string, data: unknown) => {
    const res = await page.request.post(`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
    expect(res.ok(), `${path}: ${res.status()} ${await res.text()}`).toBeTruthy();
    return res.json();
  };
  const course = await post('/courses', { title: 'Cambridge Movers' });
  let tree = await post(`/courses/${course.id}/modules`, { title: 'Unit 1' });
  tree = await post(`/courses/${course.id}/modules/${tree.modules[0].id}/lessons`, { title: 'Colours', kind: 'STANDARD' });
  if (withFlashcards) {
    await post(`/courses/${course.id}/lessons/${tree.modules[0].lessons[0].id}/activities`, {
      type: 'FLASHCARD',
      title: 'Animals',
      content: { cards: [{ front: 'giraffe', back: 'hươu cao cổ' }, { front: 'zebra', back: 'ngựa vằn' }] },
    });
  }
  if (withCodeGrid) {
    // Bài lập trình Robot (B24): đi tới, nhặt xu, đi tới đích; lời giải mẫu 3 khối, mốc 3 sao là 3 khối.
    await post(`/courses/${course.id}/lessons/${tree.modules[0].lessons[0].id}/activities`, {
      type: 'CODE_GRID',
      title: 'Robot nhặt xu',
      content: {
        prompt: [{ type: 'TEXT', markdown: 'Giúp Robot nhặt xu rồi về đích.' }],
        rows: ['>o*'],
        allowedBlocks: ['FORWARD', 'PICK', 'REPEAT'],
        maxBlocks: 6,
        starBlocks: 3,
        sampleSolution: [{ id: 'a', type: 'FORWARD' }, { id: 'b', type: 'PICK' }, { id: 'c', type: 'FORWARD' }],
        explanation: 'Đi tới ô có xu, nhặt, rồi đi tiếp tới đích.',
      },
    });
  }
  if (withSpeaking) {
    await post(`/courses/${course.id}/lessons/${tree.modules[0].lessons[0].id}/activities`, {
      type: 'SPEAKING',
      title: 'Read aloud',
      content: { sentences: [{ id: 's1', text: 'The giraffe is tall' }] },
    });
  }
  for (let i = 1; i <= questions; i++) {
    await post(`/courses/${course.id}/lessons/${tree.modules[0].lessons[0].id}/activities`, {
      type: 'MCQ',
      title: `Question ${i}`,
      hintEnabled: withHints,
      content: { prompt: [{ type: 'TEXT', markdown: `Pick blue (${i})` }], options: [{ id: 'a', text: 'Blue', correct: true }, { id: 'b', text: 'Green' }] },
    });
  }
  await post(`/courses/${course.id}/publish`, {});
  const batch = await page.request.post(`${origin}/api/admin/code-batches`, {
    headers: { Origin: origin },
    data: { courseId: course.id, quantity: 1, durationMonths: 3, validityFrom: 'ACTIVATION', requestId: crypto.randomUUID() },
  });
  expect(batch.ok()).toBeTruthy();
  const [code] = availableCodes(center.slug);

  const email = `${unique('hs')}@example.com`;
  const student = await (await browser.newContext({ locale: 'vi-VN', permissions: ['microphone'], viewport: page.viewportSize() ?? { width: 390, height: 844 } })).newPage();
  const home = `http://${center.slug}.app.localhost:3000`;
  await student.goto(`${home}/activate?code=${code}`);
  await student.getByLabel('Email', { exact: true }).fill(email);
  await student.getByRole('button', { name: 'Gửi mã' }).click();
  await student.getByLabel('Mã 6 số').fill(latestOtp(email));
  await student.getByRole('button', { name: 'Đăng nhập' }).click();
  await student.getByLabel(/Tôi đồng ý/).check();
  await student.getByRole('button', { name: 'Kích hoạt', exact: true }).click();
  return { center, student, home, email };
}

/** Làm đúng hết các câu của bài đầu (khoá của `studentWithCourse`) tới màn hoàn thành. */
export async function finishLesson(student: Page, home: string, questions = 5) {
  await student.goto(`${home}/map`);
  await student.getByRole('link', { name: 'Bắt đầu học' }).click();
  for (let i = 1; i <= questions; i++) {
    await student.getByRole('radio', { name: 'Blue' }).check();
    await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
    await expect(student.getByRole('status').filter({ hasText: 'Chính xác' })).toBeVisible();
    await student.getByRole('button', { name: i === questions ? 'Hoàn thành bài học' : 'Tiếp tục' }).click();
  }
  await expect(student.getByRole('heading', { name: 'Hoàn thành bài học!' })).toBeVisible();
}
