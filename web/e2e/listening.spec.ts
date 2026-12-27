import { expect, test, type Browser, type Page } from '@playwright/test';
import { availableCodes, grantCredits, latestOtp, resetRateLimits, setSetting, settingValue } from './devDb';
import { adminUrl, ownerOfNewCenter, unique, type Center } from './helpers';
import { skipIntro } from './studentFlow';

test.use({ locale: 'vi-VN' });
let aiEnabled = 'false';
test.beforeEach(() => {
  resetRateLimits();
  // Giọng đọc AI cần AI bật (api dev dùng cổng AI giả: trả một file MP3 im lặng vài giây).
  aiEnabled = settingValue('ai.enabled');
  setSetting('ai.enabled', 'true');
});
test.afterEach(() => setSetting('ai.enabled', aiEnabled));

const FIRST = 'Hi Nam, are you free on Saturday?';
const SECOND = 'Yes, I am going to the zoo.';
const QUESTION = { id: 'q1', kind: 'MCQ', prompt: 'Where is Nam going?', options: [{ id: 'a', text: 'The zoo', correct: true }, { id: 'b', text: 'The park' }] };

/** Trung tâm mới (đủ code để tạo âm thanh), một khoá có một chặng và một bài học loại `kind`. */
async function newCourse(page: Page, kind: 'STANDARD' | 'EXAM') {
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
  tree = await post(`/courses/${course.id}/modules/${tree.modules[0].id}/lessons`, { title: 'A phone call', kind, ...(kind === 'EXAM' ? { timeLimitMinutes: 10 } : {}) });
  return { center, origin, post, courseId: course.id as string, lessonId: tree.modules[0].lessons[0].id as string };
}

/** Cấp một mã, em kích hoạt và đăng nhập, dừng ở bản đồ học. */
async function newStudent(page: Page, browser: Browser, center: Center, courseId: string) {
  const origin = new URL(page.url()).origin;
  const batch = await page.request.post(`${origin}/api/admin/code-batches`, {
    headers: { Origin: origin },
    data: { courseId, quantity: 1, durationMonths: 3, validityFrom: 'ACTIVATION', requestId: crypto.randomUUID() },
  });
  expect(batch.ok()).toBeTruthy();
  const [code] = availableCodes(center.slug);
  const email = `${unique('hs')}@example.com`;
  const student = await (await browser.newContext({ locale: 'vi-VN', viewport: page.viewportSize() ?? { width: 390, height: 844 } })).newPage();
  await student.goto(`http://${center.slug}.app.localhost:3000/activate?code=${code}`);
  await student.getByLabel('Email', { exact: true }).fill(email);
  await student.getByRole('button', { name: 'Gửi mã' }).click();
  await student.getByLabel('Mã 6 số').fill(latestOtp(email));
  await student.getByRole('button', { name: 'Đăng nhập' }).click();
  await student.getByLabel(/Tôi đồng ý/).check();
  await student.getByRole('button', { name: 'Kích hoạt', exact: true }).click();
  await skipIntro(student);
  await student.getByRole('link', { name: 'Vào thế giới' }).click();
  await student.getByRole('button', { name: 'Vào bản đồ học' }).click();
  return student;
}

const shot = async (page: Page, name: string) => {
  if (process.env.SHOTS) await page.screenshot({ path: `${process.env.SHOTS}/${name}-${page.viewportSize()!.width}.png`, fullPage: true, animations: 'disabled' });
};

/** Bấm nghe và chờ hết đoạn (file giả dài khoảng 2 giây). */
async function listenOnce(student: Page, button: 'Bấm để nghe' | 'Nghe lần nữa', after: string) {
  await student.getByRole('button', { name: button }).click();
  await expect(student.getByText('Đang phát')).toBeVisible();
  await expect(student.getByText(after)).toBeVisible();
}

test('giáo viên soạn bài nghe và tạo âm thanh; học sinh nghe hết lượt, nộp rồi mới xem lời băng', async ({ page, browser, isMobile }) => {
  test.setTimeout(120_000);
  const { center, origin, courseId, lessonId } = await newCourse(page, 'STANDARD');
  const show = async (tab: 'Bài tập' | 'Thuộc tính') => {
    if (isMobile) await page.getByRole('tab', { name: tab }).click();
  };
  const activity = async () => {
    const tree = await (await page.request.get(`${origin}/api/admin/courses/${courseId}`)).json();
    const id = tree.modules[0].lessons[0].activities[0]?.id;
    return id ? (await page.request.get(`${origin}/api/admin/courses/${courseId}/activities/${id}`)).json() : null;
  };

  // ── Studio: lời băng hội thoại và một câu hỏi ──
  await page.goto(adminUrl(center.slug, `/courses/${courseId}/lessons/${lessonId}`));
  await show('Bài tập');
  await page.getByRole('button', { name: 'Bài nghe', exact: true }).click();
  await show('Thuộc tính');
  await page.getByLabel('Tên bài tập').fill('A phone call');
  await page.getByRole('radio', { name: 'Hội thoại 2 người' }).click();
  await page.getByLabel('Người nói 1', { exact: true }).fill('Lan');
  await page.getByLabel('Người nói 2', { exact: true }).fill('Nam');
  await page.getByLabel('Lời của dòng 1').fill(FIRST);
  await page.getByRole('button', { name: 'Thêm dòng' }).click();
  await page.getByLabel('Lời của dòng 2').fill(SECOND);
  await page.getByLabel('Nội dung câu hỏi').fill(QUESTION.prompt);
  await page.getByLabel('Đáp án A', { exact: true }).fill('The zoo');
  await page.getByLabel('Đáp án B', { exact: true }).fill('The park');
  await page.getByRole('checkbox', { name: 'Đúng', exact: true }).first().check();
  await expect.poll(async () => (await activity())?.content.script.length).toBe(2);

  // Chưa có âm thanh thì không xuất bản được.
  const refused = await page.request.post(`${origin}/api/admin/courses/${courseId}/publish`, { headers: { Origin: origin }, data: {} });
  expect(refused.status()).toBe(409);
  expect((await refused.json()).code).toBe('LISTENING_AUDIO_MISSING');

  // ── Tạo âm thanh: xem giá, đồng ý trả code ──
  await page.getByRole('button', { name: 'Tạo âm thanh', exact: true }).click();
  await expect(page.getByText('Gói Giọng đọc AI không đủ')).toBeVisible();
  await page.getByRole('button', { name: 'Dùng 1 code và tạo' }).click();
  await expect(page.getByText('Đã có âm thanh')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Nghe thử' })).toBeVisible();
  await shot(page, 'giao-vien');
  await expect.poll(async () => (await activity())?.content.audioMediaId).toBeTruthy();
  // Sửa lời băng thì nhắc tạo lại; sửa về đúng chữ cũ thì hết (web và api băm giống nhau).
  await page.getByLabel('Lời của dòng 2').fill('Yes, I am.');
  await expect(page.getByText('Âm thanh cũ')).toBeVisible();
  await page.getByLabel('Lời của dòng 2').fill(SECOND);
  await expect(page.getByText('Đã có âm thanh')).toBeVisible();
  await expect.poll(async () => (await activity())?.content.script[1].text).toBe(SECOND);
  const published = await page.request.post(`${origin}/api/admin/courses/${courseId}/publish`, { headers: { Origin: origin }, data: {} });
  expect(published.ok(), await published.text()).toBeTruthy();

  // ── Học sinh: trước khi nộp không có lời băng, nghe hết hai lượt thì hết ──
  const student = await newStudent(page, browser, center, courseId);
  const lesson = student.waitForResponse((res) => /\/lessons\/[0-9a-f-]+$/.test(res.url()) && res.request().method() === 'GET');
  await student.getByRole('link', { name: 'Bắt đầu học' }).click();
  expect(await (await lesson).text()).not.toContain(SECOND);
  await expect(student.getByText('Được nghe 2 lần')).toBeVisible();
  await shot(student, 'hoc-sinh-truoc');
  // Bài học thường tua được ngay lúc làm bài; một lượt chỉ tính khi nghe tới hết.
  await expect(student.getByRole('slider', { name: 'Tua đoạn nghe' })).toBeEnabled();
  await student.getByRole('button', { name: 'Bấm để nghe' }).click();
  await expect(student.getByText('Còn 1 lần nghe')).toBeVisible();
  await student.getByRole('button', { name: 'Nghe lần nữa' }).click();
  await expect(student.getByText('Em vẫn trả lời và nộp bài được.')).toBeVisible();
  await expect(student.getByRole('status').filter({ hasText: 'Đã hết lượt nghe' })).toBeVisible();

  // ── Nộp: lời băng hiện, nghe lại và tua được ──
  await student.getByRole('radio', { name: 'The zoo' }).check();
  await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
  await expect(student.getByRole('heading', { name: 'Lời băng' })).toBeVisible();
  await expect(student.getByText(SECOND)).toBeVisible();
  await expect(student.getByRole('button', { name: 'Nghe lại', exact: true })).toBeVisible();
  await expect(student.getByRole('slider', { name: 'Tua đoạn nghe' })).toBeEnabled();
  await shot(student, 'hoc-sinh-sau');
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  await student.context().close();
});

/** WAV im lặng: đủ dài để thử lùi, tới và kéo. */
function silentWav(seconds: number): Buffer {
  const rate = 8000;
  const head = Buffer.alloc(44);
  head.write('RIFF', 0);
  head.writeUInt32LE(36 + rate * seconds, 4);
  head.write('WAVEfmt ', 8);
  head.writeUInt32LE(16, 16);
  head.writeUInt16LE(1, 20);
  head.writeUInt16LE(1, 22);
  head.writeUInt32LE(rate, 24);
  head.writeUInt32LE(rate, 28);
  head.writeUInt16LE(1, 32);
  head.writeUInt16LE(8, 34);
  head.write('data', 36);
  head.writeUInt32LE(rate * seconds, 40);
  return Buffer.concat([head, Buffer.alloc(rate * seconds, 128)]);
}

test('bài học thường: dừng, lùi, tới, kéo thanh tua và nghe chậm lúc đang làm bài', async ({ page, browser }) => {
  test.setTimeout(90_000);
  const { center, origin, post, courseId, lessonId } = await newCourse(page, 'STANDARD');
  const upload = await page.request.post(`${origin}/api/admin/media`, { headers: { Origin: origin }, multipart: { file: { name: 'dai.wav', mimeType: 'audio/wav', buffer: silentWav(60) } } });
  expect(upload.ok(), `${upload.status()} ${await upload.text()}`).toBeTruthy();
  const content = { script: [], audioMediaId: (await upload.json()).id, maxPlays: 1, questions: [QUESTION, { ...QUESTION, id: 'q2' }, { ...QUESTION, id: 'q3' }, { ...QUESTION, id: 'q4' }] };
  await post(`/courses/${courseId}/lessons/${lessonId}/activities`, { type: 'LISTENING', title: 'Long talk', content });
  await post(`/courses/${courseId}/publish`, {});
  const student = await newStudent(page, browser, center, courseId);
  await student.getByRole('link', { name: 'Bắt đầu học' }).click();

  const slider = student.getByRole('slider', { name: 'Tua đoạn nghe' });
  const at = async () => Number(await slider.inputValue());
  await expect(slider).toHaveAttribute('max', '60');
  await shot(student, 'tua');
  // Kéo bằng chuột (chạm dùng cùng đường): thả ở giữa thanh thì tiếng nhảy tới giữa đoạn.
  const box = (await slider.boundingBox())!;
  await student.mouse.move(box.x + 14, box.y + box.height / 2);
  await student.mouse.down();
  await student.mouse.move(box.x + box.width / 2, box.y + box.height / 2, { steps: 6 });
  await student.mouse.up();
  await expect.poll(() => student.locator('audio').evaluate((node: HTMLAudioElement) => Math.round(node.currentTime / 5))).toBe(6);
  const middle = await at();
  await student.getByRole('button', { name: 'Lùi 5 giây' }).click();
  await expect.poll(at).toBeCloseTo(middle - 5, 0);
  await student.getByRole('button', { name: 'Tới 5 giây' }).click();
  await student.getByRole('button', { name: 'Tới 5 giây' }).click();
  await expect.poll(at).toBeCloseTo(middle + 5, 0);
  await slider.press('ArrowLeft');
  await expect.poll(at).toBeCloseTo(middle, 0);

  await student.getByRole('button', { name: 'Bấm để nghe' }).click();
  await student.getByRole('button', { name: 'Nghe chậm' }).click();
  expect(await student.locator('audio').evaluate((node: HTMLAudioElement) => node.playbackRate)).toBe(0.75);
  await expect.poll(at).toBeGreaterThan(middle + 0.5);
  await student.getByRole('button', { name: 'Tạm dừng' }).click();
  // Nhịp cuối của trình duyệt tới sau khi dừng một chút: đợi nút đổi rồi mới đọc số giờ.
  await expect(student.getByRole('button', { name: 'Bấm để nghe' })).toBeVisible();
  await student.waitForTimeout(300);
  const paused = await at();
  await student.waitForTimeout(600);
  expect(await at()).toBe(paused);

  // Kéo thẳng tới cuối chưa phải là đã nghe: không mất lượt duy nhất.
  await slider.fill('59.5');
  await student.getByRole('button', { name: 'Bấm để nghe' }).click();
  await expect.poll(at).toBe(0);
  await expect(student.getByText('Được nghe 1 lần')).toBeVisible();

  // Cuộn xuống câu cuối vẫn thấy nút nghe, không phải cuộn ngược lên để tua.
  await student.getByRole('radio', { name: 'The park' }).last().scrollIntoViewIfNeeded();
  await expect(student.getByRole('button', { name: 'Bấm để nghe' })).toBeInViewport();
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  await shot(student, 'tua-cuon');
  await student.context().close();
});

test('đề thi: máy chủ đếm lượt nghe, tải lại trang không được thêm lượt', async ({ page, browser }) => {
  test.setTimeout(120_000);
  const { center, post, courseId, lessonId } = await newCourse(page, 'EXAM');
  const lines = [{ voice: 'female', text: FIRST }, { voice: 'male', text: SECOND }];
  const audio = await post('/ai/listening-audio', { requestId: crypto.randomUUID(), language: 'en', lines, acceptedCredits: 1 });
  await post(`/courses/${courseId}/lessons/${lessonId}/activities`, {
    type: 'LISTENING',
    title: 'A phone call',
    content: {
      script: [{ id: 'l1', speaker: 'Lan', ...lines[0] }, { id: 'l2', speaker: 'Nam', ...lines[1] }],
      audioMediaId: audio.mediaId,
      audioScriptHash: audio.scriptHash,
      maxPlays: 2,
      questions: [QUESTION],
    },
  });
  await post(`/courses/${courseId}/publish`, {});

  const student = await newStudent(page, browser, center, courseId);
  await student.goto(`${new URL(student.url()).origin}/exams`);
  await student.getByRole('link', { name: 'Xem đề' }).click();
  await student.getByRole('button', { name: 'Bắt đầu thi' }).click();
  await expect(student.getByRole('timer')).toBeVisible();
  const finished = () => student.waitForResponse((res) => res.url().includes('/plays/') && !res.request().postDataJSON()?.started);
  const reload = async () => {
    const warning = student.waitForEvent('dialog').then((dialog) => dialog.accept());
    await student.reload();
    await warning;
    await student.getByRole('button', { name: 'Làm tiếp' }).click();
  };

  const first = finished();
  await listenOnce(student, 'Bấm để nghe', 'Còn 1 lần nghe');
  expect((await first).ok()).toBeTruthy();
  await reload();
  await expect(student.getByText('Còn 1 lần nghe')).toBeVisible();

  const second = finished();
  await listenOnce(student, 'Nghe lần nữa', 'Em vẫn trả lời và nộp bài được.');
  expect((await second).ok()).toBeTruthy();
  await reload();
  await expect(student.getByRole('button', { name: 'Đã hết lượt nghe' })).toBeDisabled();
  await expect(student.getByText(SECOND)).toHaveCount(0);
  await shot(student, 'de-het-luot');

  // Kết quả: đề cho xem đáp án ngay sau khi nộp nên có lời băng.
  await student.getByRole('radio', { name: 'The zoo' }).check();
  await expect(student.getByRole('link', { name: 'Câu 1, đã lưu' })).toBeVisible();
  await student.getByRole('button', { name: 'Nộp bài' }).click();
  await student.getByText('Nghe lại và xem lời băng').click();
  await expect(student.getByText(SECOND)).toBeVisible();
  await shot(student, 'de-ket-qua');
  await student.context().close();
});
