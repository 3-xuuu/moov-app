import { expect, test, type APIRequestContext, type Page } from '@playwright/test';
import { availableCodes, grantCredits, latestOtp, resetRateLimits } from './devDb';
import { adminUrl, ownerOfNewCenter, unique } from './helpers';

test.use({ locale: 'vi-VN', actionTimeout: 45_000 });
test.beforeEach(() => resetRateLimits());

const TEXT = [{ type: 'TEXT', markdown: 'Chọn đáp án đúng.' }];
const MCQ = { prompt: TEXT, options: [{ id: 'a', text: 'Đúng', correct: true }, { id: 'b', text: 'Sai' }] };
const DESIGN = { components: [{ id: 'Button1', type: 'Button', parent: null, props: { Text: 'Bấm' } }] };
const APP = { prompt: TEXT, design: DESIGN, blocks: [], rubric: { requiredComponents: ['Button'], requiredEvents: [], minBlocks: 0 }, imageMediaIds: [], audioMediaIds: [], explanation: 'x' };
const CERT_EXAM = { sections: [], scoreScale: 'NONE', role: 'CERT', rules: { passScore: 70, maxAttempts: 3, waitHours: 0, minLessonsDone: 0, requiresMock: false } };

/** Gọi api bằng phiên của trình duyệt (kèm Origin như trang gửi). */
async function call(request: APIRequestContext, origin: string, method: 'get' | 'post' | 'put', path: string, data?: unknown) {
  const res = await request[method](`${origin}${path}`, { headers: { Origin: origin }, data });
  expect(res.ok(), `${method} ${path}: ${res.status()} ${await res.text()}`).toBeTruthy();
  return res.status() === 204 ? null : res.json();
}

type Built = { id: string; lessons: string[]; project: { lesson: string; activity: string } | null; exam: { lesson: string; questions: string[] } };

/** Khoá có `regular` bài trắc nghiệm, (tuỳ chọn) một dự án tốt nghiệp và một đề chứng chỉ 2 câu. */
async function buildCourse(admin: APIRequestContext, origin: string, title: string, regular: number, withProject: boolean): Promise<Built> {
  const course = await call(admin, origin, 'post', '/api/admin/courses', { title });
  const base = `/api/admin/courses/${course.id}`;
  const moduleId = (await call(admin, origin, 'post', `${base}/modules`, { title: 'Chặng 1' })).modules[0].id as string;
  const addLesson = async (name: string, kind: 'STANDARD' | 'EXAM') => {
    const tree = await call(admin, origin, 'post', `${base}/modules/${moduleId}/lessons`, { title: name, kind });
    const lessons = tree.modules[0].lessons as { id: string }[];
    return lessons[lessons.length - 1].id;
  };
  const addActivity = async (lesson: string, type: string, name: string, content: unknown) => {
    const tree = await call(admin, origin, 'post', `${base}/lessons/${lesson}/activities`, { type, title: name, content });
    const found = (tree.modules[0].lessons as { id: string; activities: { id: string }[] }[]).find((l) => l.id === lesson);
    return found!.activities[found!.activities.length - 1].id;
  };
  const lessons: string[] = [];
  for (let n = 1; n <= regular; n++) {
    const lesson = await addLesson(`Bài ${n}`, 'STANDARD');
    await addActivity(lesson, 'MCQ', `Câu ${n}`, MCQ);
    lessons.push(lesson);
  }
  let project: Built['project'] = null;
  if (withProject) {
    const lesson = await addLesson('Dự án tốt nghiệp', 'STANDARD');
    const activity = await addActivity(lesson, 'APP_BUILDER', 'App của em', APP);
    await call(admin, origin, 'put', `${base}/lessons/${lesson}/capstone`, { capstone: true });
    project = { lesson, activity };
  }
  const exam = await addLesson('Thi chứng chỉ', 'EXAM');
  const questions = [await addActivity(exam, 'MCQ', 'Câu thi 1', MCQ), await addActivity(exam, 'MCQ', 'Câu thi 2', MCQ)];
  await call(admin, origin, 'put', `${base}/lessons/${exam}/exam-config`, CERT_EXAM);
  return { id: course.id as string, lessons, project, exam: { lesson: exam, questions } };
}

async function finishLessonAt(student: Page, home: string, courseId: string, lessonId: string) {
  await student.goto(`${home}/courses/${courseId}/lessons/${lessonId}`);
  await student.getByRole('radio', { name: 'Đúng' }).check();
  await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
  await student.getByRole('button', { name: 'Hoàn thành bài học' }).click();
  await expect(student.getByRole('heading', { name: 'Hoàn thành bài học!' })).toBeVisible();
}

/** Mở bản đồ khoá rồi bảng "Khoá học", nơi có thẻ dự án tốt nghiệp. */
async function openCoursePanel(student: Page, home: string, courseId: string) {
  await student.goto(`${home}/courses/${courseId}`);
  await student.getByRole('button', { name: 'Khoá học', exact: true }).click();
  return student.getByRole('region', { name: 'Dự án tốt nghiệp' });
}

async function passExam(student: Page, home: string, course: Built) {
  const started = await call(student.request, home, 'post', `/api/student/courses/${course.id}/lessons/${course.exam.lesson}/exam/start`);
  for (const question of course.exam.questions) {
    await call(student.request, home, 'put', `/api/student/exams/${started.attemptId}/answers/${question}`, { answer: { optionIds: ['a'] } });
  }
  await call(student.request, home, 'post', `/api/student/exams/${started.attemptId}/submit`);
}

test('từ dự án tới chứng chỉ: khoá lập trình cần dự án và thi, khoá Toán chỉ thi, trung tâm duyệt mới cấp', async ({ page, browser, isMobile }, info) => {
  test.skip(isMobile, 'Đường đi dài, chạy một lần ở khổ máy tính');
  test.setTimeout(300_000);
  const shot = (target: Page, name: string) => target.screenshot({ path: info.outputPath(`${name}.png`), fullPage: true });

  // ── Trung tâm soạn hai khoá ──
  const center = await ownerOfNewCenter(page);
  grantCredits(center.slug, 10);
  const origin = new URL(page.url()).origin;
  const coding = await buildCourse(page.request, origin, 'Lập trình App', 2, true);
  const math = await buildCourse(page.request, origin, 'Toán tư duy', 1, false);
  await call(page.request, origin, 'post', `/api/admin/courses/${coding.id}/publish`, {});
  // Khoá không có dự án và chưa chọn "chỉ cần thi đạt" thì không xuất bản được đề chứng chỉ.
  const refused = await page.request.post(`${origin}/api/admin/courses/${math.id}/publish`, { headers: { Origin: origin }, data: {} });
  expect(refused.status()).toBe(409);
  expect((await refused.json()).code).toBe('CERT_PROJECT_MISSING');
  await call(page.request, origin, 'put', `/api/admin/courses/${math.id}/certificate-rule`, { examOnly: true });
  await call(page.request, origin, 'post', `/api/admin/courses/${math.id}/publish`, {});

  const codes: string[] = [];
  for (const course of [coding, math]) {
    await call(page.request, origin, 'post', '/api/admin/code-batches', { courseId: course.id, quantity: 1, durationMonths: 3, validityFrom: 'ACTIVATION', requestId: crypto.randomUUID() });
    codes.push(availableCodes(center.slug).find((code) => !codes.includes(code))!);
  }

  // ── Em kích hoạt cả hai khoá ──
  const email = `${unique('hs')}@example.com`;
  const student = await (await browser.newContext({ locale: 'vi-VN', viewport: { width: 1366, height: 900 } })).newPage();
  const home = `http://${center.slug}.app.localhost:3000`;
  await student.goto(`${home}/activate?code=${codes[0]}`);
  await student.getByLabel('Email', { exact: true }).fill(email);
  await student.getByRole('button', { name: 'Gửi mã' }).click();
  await student.getByLabel('Mã 6 số').fill(latestOtp(email));
  await student.getByRole('button', { name: 'Đăng nhập' }).click();
  await student.getByLabel(/Tôi đồng ý/).check();
  await student.getByRole('button', { name: 'Kích hoạt', exact: true }).click();
  await expect(student.getByRole('link', { name: 'Vào thế giới' })).toBeVisible();
  await call(student.request, home, 'post', '/api/student/activate', { code: codes[1], acceptTerms: true, confirmRenew: false });

  // ── Dự án: khoá khi chưa đủ bài, rồi hai bước ──
  // Lần đầu vào khoá có màn chào và truyện mở đầu: bỏ qua khi chúng hiện.
  for (const name of ['Vào bản đồ học', 'Bắt đầu làm bài']) {
    await student.addLocatorHandler(student.getByRole('button', { name }).first(), async (button) => button.click());
  }
  await student.addLocatorHandler(student.getByRole('button', { name: 'Bỏ qua', exact: true }), async (button) => button.click());
  let card = await openCoursePanel(student, home, coding.id);
  await expect(card.getByText('Học thêm 1 bài nữa để mở dự án.')).toBeVisible();
  await shot(student, '1-du-an-con-khoa');

  await finishLessonAt(student, home, coding.id, coding.lessons[0]);
  card = await openCoursePanel(student, home, coding.id);
  await expect(card.getByText('Em chưa lưu dự án. Mở dự án, làm rồi bấm Lưu.')).toBeVisible();
  await call(student.request, home, 'put', `/api/student/courses/${coding.id}/activities/${coding.project!.activity}/project`, { version: 0, design: DESIGN, blocks: [] });
  card = await openCoursePanel(student, home, coding.id);
  await expect(card.getByText('Đã lưu dự án.')).toBeVisible();
  await card.getByLabel('Giới thiệu dự án của em').fill('App nhỏ có một nút bấm do em tự làm.');
  await shot(student, '2-du-an-hai-buoc');
  await card.getByRole('button', { name: 'Nộp dự án' }).click();
  await expect(card.getByText('Đã nộp. Giáo viên đang chấm bản em vừa nộp.')).toBeVisible();

  // ── Giáo viên chấm: có số đỏ, mở đúng bản đã nộp ──
  await page.goto(adminUrl(center.slug, '/capstones'));
  await expect(page.getByRole('link', { name: /Dự án tốt nghiệp.*1 việc đang chờ/ })).toBeVisible();
  await page.getByRole('button', { name: 'Xem dự án đã nộp' }).click();
  await expect(page.getByRole('button', { name: 'Đóng dự án' })).toBeVisible();
  await page.getByLabel('Ý tưởng').selectOption('5');
  await page.getByLabel('Kỹ thuật').selectOption('4');
  await page.getByLabel('Sáng tạo').selectOption('5');
  await page.getByLabel('Trình bày').selectOption('5');
  await page.getByLabel('Nhận xét cho em').fill('Làm tốt lắm.');
  await shot(page, '3-giao-vien-cham');
  await page.getByRole('button', { name: 'Duyệt', exact: true }).click();
  await expect(page.getByText('Chưa có dự án nào chờ chấm.')).toBeVisible();

  // ── Thi: khoá lập trình cần xong cả bài còn lại; Toán xong một bài ──
  await finishLessonAt(student, home, coding.id, coding.lessons[1]);
  await passExam(student, home, coding);
  await finishLessonAt(student, home, math.id, math.lessons[0]);

  // ── Phụ huynh: đặt PIN, gửi yêu cầu. Toán chưa thi thì không có ô gửi dù dự án khoá lập trình đã duyệt ──
  await student.goto(`${home}/parent`);
  await student.getByRole('button', { name: 'Gửi mã xác minh' }).click();
  await student.getByLabel('Mã xác minh 6 số').fill(latestOtp(email, 'parent-pin-otp'));
  await student.getByLabel('PIN mới (4 số)').fill('4827');
  await student.getByLabel('Nhập lại PIN').fill('4827');
  await student.getByRole('button', { name: 'Lưu PIN' }).click();
  const certificates = student.getByRole('region', { name: 'Chứng chỉ' });
  await expect(certificates.getByRole('button', { name: 'Gửi yêu cầu cấp chứng chỉ' })).toHaveCount(1);
  await expect(certificates.getByText('Bé chưa thi chứng chỉ.')).toBeVisible();
  await certificates.getByRole('textbox', { name: 'Họ và tên thật của bé' }).fill('Nguyễn Minh An');
  await certificates.getByLabel('Tôi xác nhận đây là họ và tên thật của bé').check();
  await shot(student, '4-phu-huynh-gui');
  await certificates.getByRole('button', { name: 'Gửi yêu cầu cấp chứng chỉ' }).click();
  await expect(certificates.getByText('Chờ trung tâm duyệt')).toBeVisible();

  // ── Chủ trung tâm duyệt ──
  await page.goto(adminUrl(center.slug, '/certificates'));
  await expect(page.getByRole('link', { name: /Chứng chỉ.*1 việc đang chờ/ })).toBeVisible();
  await expect(page.getByText('Nguyễn Minh An')).toBeVisible();
  await expect(page.getByText('19/20', { exact: false })).toBeVisible();
  await shot(page, '5-chu-trung-tam-duyet');
  await page.getByRole('button', { name: 'Cấp chứng chỉ' }).click();
  await expect(page.getByText('Chưa có yêu cầu nào chờ duyệt.')).toBeVisible();

  // ── Phụ huynh tải hai bản ──
  await student.reload();
  for (const lang of ['vi', 'en'] as const) {
    await certificates.getByLabel('Ngôn ngữ chứng chỉ').selectOption(lang);
    const download = student.waitForEvent('download');
    await certificates.getByRole('link', { name: 'Tải PDF' }).click();
    const file = await download;
    expect(file.suggestedFilename()).toContain(`-${lang}.pdf`);
    await file.saveAs(info.outputPath(`chung-chi-${lang}.pdf`));
  }
  await shot(student, '6-phu-huynh-da-co');

  // ── Toán: thi đạt thì đủ điều kiện, không cần dự án; chứng chỉ Toán vẫn chưa tự có ──
  await passExam(student, home, math);
  await student.reload();
  await expect(certificates.getByRole('button', { name: 'Gửi yêu cầu cấp chứng chỉ' })).toHaveCount(1);
  await expect(certificates.getByRole('link', { name: 'Tải PDF' })).toHaveCount(1);

  // ── Chuông của em ──
  await student.goto(`${home}/notifications`);
  for (const title of ['Đã nộp dự án: Lập trình App', 'Dự án được duyệt: Lập trình App', 'Đủ điều kiện nhận chứng chỉ: Lập trình App', 'Đã có chứng chỉ: Lập trình App', 'Đủ điều kiện nhận chứng chỉ: Toán tư duy']) {
    await expect(student.getByText(title)).toBeVisible();
  }
  await shot(student, '7-thong-bao');
});
