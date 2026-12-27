import { expect, test, type Browser, type Page, type Request } from '@playwright/test';
import { availableCodes, grantAiCredit, grantCredits, latestOtp, resetRateLimits, setSetting, settingValue } from './devDb';
import { ownerOfNewCenter, unique } from './helpers';
import { skipIntro } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

const PLACEHOLDER = '[Chưa soạn: viết đề ở đây]';

type Block = { type: string; markdown?: string };
type Content = { prompt: Block[]; cues?: string[] };
type Post = (path: string, data: unknown) => Promise<ReturnType<typeof JSON.parse>>;

/** Trung tâm mới, một khoá một chặng; `build` soạn bài, rồi xuất bản, phát mã và cho một em kích hoạt. */
async function studentWithSpeakingCourse(page: Page, browser: Browser, build: (post: Post, courseId: string, moduleId: string, origin: string) => Promise<void>) {
  const center = await ownerOfNewCenter(page);
  grantCredits(center.slug, 10);
  const origin = new URL(page.url()).origin;
  const post: Post = async (path, data) => {
    const res = await page.request.post(`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
    expect(res.ok(), `${path}: ${res.status()} ${await res.text()}`).toBeTruthy();
    return res.json();
  };
  const course = await post('/courses', { title: 'Luyện nói' });
  const tree = await post(`/courses/${course.id}/modules`, { title: 'Unit 1' });
  await build(post, course.id, tree.modules[0].id, origin);
  await post(`/courses/${course.id}/publish`, {});
  await post('/code-batches', { courseId: course.id, quantity: 1, durationMonths: 3, validityFrom: 'ACTIVATION', requestId: crypto.randomUUID() });
  const [code] = availableCodes(center.slug);

  const email = `${unique('hs')}@example.com`;
  const context = await browser.newContext({ locale: 'vi-VN', permissions: ['microphone'], viewport: page.viewportSize() ?? { width: 390, height: 844 } });
  const student = await context.newPage();
  // Theo dõi mọi đường tiếng đã mở: rời màn thu âm thì không đường nào được còn sống (đèn micro tắt).
  await student.addInitScript(() => {
    const tracks: MediaStreamTrack[] = [];
    Object.assign(window, { micTracks: tracks });
    const open = navigator.mediaDevices.getUserMedia.bind(navigator.mediaDevices);
    navigator.mediaDevices.getUserMedia = async (constraints) => {
      const stream = await open(constraints);
      tracks.push(...stream.getTracks());
      return stream;
    };
  });
  // Chủ trung tâm đang đứng ở đúng host của trung tâm, nên app học sinh cùng origin.
  const home = origin;
  await student.goto(`${home}/activate?code=${code}`);
  await student.getByLabel('Email', { exact: true }).fill(email);
  await student.getByRole('button', { name: 'Gửi mã' }).click();
  await student.getByLabel('Mã 6 số').fill(latestOtp(email));
  await student.getByRole('button', { name: 'Đăng nhập' }).click();
  await student.getByLabel(/Tôi đồng ý/).check();
  await student.getByRole('button', { name: 'Kích hoạt', exact: true }).click();
  await student.getByRole('link', { name: 'Vào thế giới' }).click();
  await student.getByRole('button', { name: 'Vào bản đồ học' }).click();
  await skipIntro(student);
  return { center, student, home };
}

async function openFirstLesson(student: Page, home: string) {
  await student.goto(`${home}/map`);
  await student.getByRole('link', { name: 'Bắt đầu học' }).click();
}

/** `readAloud`: đề có câu đọc to (gửi đi chấm) thì không được treo nhãn "Bản ghi chỉ ở máy em". */
async function passMicCheck(student: Page, readAloud = false) {
  await expect(student.getByRole('heading', { name: 'Thử micro trước nhé' })).toBeVisible();
  await expect(student.getByText('Bản ghi chỉ ở máy em', { exact: true })).toHaveCount(readAloud ? 0 : 1);
  if (readAloud) await expect(student.getByText('Câu đọc to được gửi đi chấm, không lưu lại.', { exact: false })).toBeVisible();
  const begin = student.getByRole('button', { name: 'Bắt đầu', exact: true });
  await expect(begin).toBeDisabled();
  await student.getByRole('button', { name: 'Thử micro (3 giây)' }).click();
  // Máy tự dừng sau 3 giây, rồi em nghe lại được.
  await expect(student.getByRole('button', { name: 'Nghe lại bản ghi' })).toBeVisible({ timeout: 10_000 });
  await begin.click();
}

const fits = async (student: Page) => expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
const liveMics = (student: Page) => student.evaluate(() => (window as unknown as { micTracks: MediaStreamTrack[] }).micTracks.filter((track) => track.readyState === 'live').length);
const recordingNow = (student: Page) => student.getByRole('status').filter({ hasText: 'Đang ghi âm' });

test('đề IELTS từ mẫu: thử micro, chuẩn bị, nói, nghe lại, tự kiểm, nộp, màn kết thúc; không có âm thanh nào rời máy', async ({ page, browser }) => {
  test.setTimeout(180_000);
  const { student, home } = await studentWithSpeakingCourse(page, browser, async (post, courseId, moduleId, origin) => {
    const lesson = await post(`/courses/${courseId}/modules/${moduleId}/lessons/from-practice-template`, { template: 'IELTS_SPEAKING', title: 'IELTS Nói, đề 1' });
    for (const [index, item] of (lesson.activities as { id: string }[]).entries()) {
      const url = `${origin}/api/admin/courses/${courseId}/activities/${item.id}`;
      const activity = await (await page.request.get(url)).json();
      const content = activity.content as Content;
      content.prompt = content.prompt.map((block) => (block.markdown === PLACEHOLDER ? { ...block, markdown: `What do you like about question ${index + 1}?` } : block));
      if (content.cues) content.cues = content.cues.map((_, cue) => `point number ${cue + 1}`);
      const res = await page.request.put(url, { headers: { Origin: origin }, data: { type: 'TALK', title: activity.title, content } });
      expect(res.ok(), await res.text()).toBeTruthy();
    }
  });

  // Mọi request gửi đi có thân đều phải là JSON nhỏ: bản ghi nói tự do không đi đâu cả.
  const suspicious: string[] = [];
  const attempts: string[] = [];
  const watch = (request: Request) => {
    const body = request.postDataBuffer();
    if (!body) return;
    const type = request.headers()['content-type'] ?? '';
    if (request.url().includes('/attempts')) attempts.push(body.toString());
    if (body.length > 2_000 || /audio|multipart|octet-stream/.test(type) || /pronunciation/.test(request.url())) suspicious.push(`${request.method()} ${request.url()} ${type} ${body.length}`);
  };

  await openFirstLesson(student, home);
  student.on('request', watch);
  await passMicCheck(student);

  const next = ['Câu tiếp', 'Câu tiếp', 'Câu tiếp', 'Sang phần 2', 'Sang phần 3', 'Câu tiếp', 'Câu tiếp', 'Câu tiếp', 'Xong đề'];
  for (const [index, label] of next.entries()) {
    const speakNow = student.getByRole('button', { name: 'Nói luôn' });
    await expect(speakNow).toBeVisible();
    if (index === 4) {
      // Phần 2: thẻ đề bốn ý, một phút chuẩn bị, có ô ghi nháp.
      await expect(student.getByText('Thẻ đề', { exact: true })).toBeVisible();
      await expect(student.getByText('point number 4')).toBeVisible();
      await expect(student.getByRole('timer')).toHaveText(/^(1:00|0:5\d)$/);
      await student.getByLabel(/Ghi nháp của em/).fill('small park, every Sunday');
    }
    await fits(student);
    await speakNow.click();
    await expect(recordingNow(student)).toHaveCount(1);
    await student.waitForTimeout(1200);
    await fits(student);
    await student.getByRole('button', { name: 'Xong', exact: true }).click();
    await expect(student.getByText('Phần nói tự do chưa có điểm.')).toBeVisible();
    await expect(student.getByText('Bản ghi chỉ ở máy em, rời trang là mất.')).toBeVisible();
    expect(await liveMics(student)).toBe(0);
    if (index === 0) {
      await student.getByRole('button', { name: 'Nghe lại bản ghi' }).click();
      const check = student.getByRole('group', { name: 'Em đã trả lời đúng câu hỏi chưa?' });
      await check.getByRole('button', { name: 'Chưa' }).click();
      await expect(check.getByRole('button', { name: 'Chưa' })).toHaveAttribute('aria-pressed', 'true');
      await expect(student.getByText(/Câu nào em chọn Chưa/)).toBeVisible();
      // Ghi lại thì thu ngay, bản cũ bỏ.
      await student.getByRole('button', { name: 'Ghi lại' }).click();
      await expect(recordingNow(student)).toHaveCount(1);
      await student.waitForTimeout(1200);
      await student.getByRole('button', { name: 'Xong', exact: true }).click();
    }
    await fits(student);
    await student.getByRole('button', { name: label, exact: true }).click();
  }

  await expect(student.getByRole('heading', { name: 'Em đã nói xong 9 câu' })).toBeVisible();
  await expect(student.getByText('Bản ghi mất khi em rời trang.')).toBeVisible();
  await expect(student.getByText(/Thầy cô không nhận được bản ghi/)).toBeVisible();
  await expect(student.getByRole('button', { name: /^Nghe lại · \d+:\d\d$/ })).toHaveCount(9);
  await expect(student.getByRole('link', { name: 'Về trang luyện nói' })).toBeVisible();
  await fits(student);
  expect(suspicious).toEqual([]);
  expect(attempts).toHaveLength(9);
  for (const body of attempts) expect(JSON.parse(body).answer).toEqual({ done: true, seconds: expect.any(Number) });
  expect(await liveMics(student)).toBe(0);
});

test('hết giờ chuẩn bị không tự ghi âm; hết giờ nói thì tự dừng; rời màn giữa chừng thì tắt micro', async ({ page, browser }) => {
  const { student, home } = await studentWithSpeakingCourse(page, browser, async (post, courseId, moduleId) => {
    const tree = await post(`/courses/${courseId}/modules/${moduleId}/lessons`, { title: 'Nói ngắn', kind: 'STANDARD' });
    await post(`/courses/${courseId}/lessons/${tree.modules[0].lessons[0].id}/activities`, {
      type: 'TALK',
      title: 'Short talk',
      content: { rubric: 'IELTS_ACADEMIC', taskType: 'IELTS_PART_1', prompt: [{ type: 'TEXT', markdown: 'Do you like your town?' }], prepSeconds: 3, talkSeconds: 5 },
    });
  });
  await openFirstLesson(student, home);
  await passMicCheck(student);

  await expect(student.getByRole('paragraph').filter({ hasText: 'Hết giờ chuẩn bị' }).last()).toBeVisible({ timeout: 8_000 });
  await student.waitForTimeout(1500);
  await expect(recordingNow(student)).toHaveCount(0);
  expect(await liveMics(student)).toBe(0);

  await student.getByRole('button', { name: 'Nói luôn' }).click();
  await expect(recordingNow(student)).toHaveCount(1);
  expect(await liveMics(student)).toBe(1);
  // Không bấm gì: tới 5 giây máy tự dừng và giữ lại phần đã nói.
  await expect(student.getByRole('button', { name: 'Nghe lại bản ghi' })).toBeVisible({ timeout: 10_000 });
  expect(await liveMics(student)).toBe(0);

  await student.getByRole('button', { name: 'Ghi lại' }).click();
  await expect(recordingNow(student)).toHaveCount(1);
  await student.getByRole('link', { name: 'Thoát' }).click();
  await expect(student.getByRole('button', { name: 'Xong', exact: true })).toHaveCount(0);
  await expect.poll(() => liveMics(student)).toBe(0);
});

test('micro bị chặn: hướng dẫn mở quyền, vẫn xem được đề và bỏ qua câu', async ({ page, browser }) => {
  const { student, home } = await studentWithSpeakingCourse(page, browser, async (post, courseId, moduleId) => {
    const tree = await post(`/courses/${courseId}/modules/${moduleId}/lessons`, { title: 'Nói ngắn', kind: 'STANDARD' });
    await post(`/courses/${courseId}/lessons/${tree.modules[0].lessons[0].id}/activities`, {
      type: 'TALK',
      title: 'Blocked talk',
      content: { rubric: 'IELTS_ACADEMIC', taskType: 'IELTS_PART_1', prompt: [{ type: 'TEXT', markdown: 'Do you like your town?' }], prepSeconds: 0, talkSeconds: 30 },
    });
  });
  await student.addInitScript(() => {
    navigator.mediaDevices.getUserMedia = () => Promise.reject(new DOMException('blocked', 'NotAllowedError'));
  });
  await openFirstLesson(student, home);

  await student.getByRole('button', { name: 'Thử micro (3 giây)' }).click();
  await expect(student.getByRole('heading', { name: 'Trình duyệt đang chặn micro' })).toBeVisible();
  await expect(student.getByRole('listitem')).toHaveCount(3);
  await fits(student);
  await student.getByRole('button', { name: 'Xem đề trước' }).click();
  await expect(student.getByText('Do you like your town?')).toBeVisible();
  await student.getByRole('button', { name: 'Nói luôn' }).click();
  await expect(student.getByRole('button', { name: 'Thử lại micro' })).toBeVisible();
  await expect(student.getByText('Do you like your town?')).toBeVisible();
  await fits(student);
  await student.getByRole('button', { name: 'Bỏ qua câu này' }).click();
  await expect(student.getByRole('heading', { name: 'Em đã xem hết đề' })).toBeVisible();
});

test('câu đọc to trong phòng nói: chấm như cũ, điểm ghi là ước lượng và hiện ở màn kết thúc', async ({ page, browser }) => {
  const enabled = settingValue('ai.enabled');
  const pronunciation = settingValue('ai.pronunciation_enabled');
  setSetting('ai.enabled', 'true');
  setSetting('ai.pronunciation_enabled', 'true');
  try {
    const { center, student, home } = await studentWithSpeakingCourse(page, browser, async (post, courseId, moduleId) => {
      const tree = await post(`/courses/${courseId}/modules/${moduleId}/lessons`, { title: 'TOEIC ngắn', kind: 'STANDARD' });
      const lessonId = tree.modules[0].lessons[0].id;
      await post(`/courses/${courseId}/lessons/${lessonId}/activities`, {
        type: 'SPEAKING',
        title: 'Question 1',
        content: { sentences: [{ id: 's1', text: 'The giraffe is tall' }, { id: 's2', text: 'The zebra is fast' }] },
      });
      await post(`/courses/${courseId}/lessons/${lessonId}/activities`, {
        type: 'TALK',
        title: 'Question 2',
        content: { rubric: 'TOEIC_SW', taskType: 'TOEIC_S_OPINION', prompt: [{ type: 'TEXT', markdown: 'Is working from home a good idea?' }], prepSeconds: 0, talkSeconds: 30 },
      });
    });
    grantAiCredit(center.slug, 5);
    await openFirstLesson(student, home);
    await passMicCheck(student, true);

    await expect(student.getByRole('heading', { name: 'Câu 1: đọc to 2 câu ngắn' })).toBeVisible();
    await student.getByRole('button', { name: /Đọc câu 1\.1/ }).click();
    const stop = student.getByRole('button', { name: /^Dừng/ });
    await expect(stop).toBeVisible();
    await student.waitForTimeout(1500);
    await stop.click();
    await expect(student.getByRole('heading', { name: 'Chi tiết câu 1.1' })).toBeVisible();
    await expect(student.getByText('Ước lượng', { exact: true })).toBeVisible();
    await expect(student.getByText(/^Điểm: \d+\/100$/)).toBeVisible();
    // Nút ghi âm chuyển sang câu chưa đọc kế tiếp.
    await expect(student.getByRole('button', { name: /Đọc câu 1\.2/ })).toBeVisible();
    await fits(student);
    // Còn câu 1.2 chưa đọc: hỏi lại trước khi nộp.
    await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
    await student.getByRole('alertdialog', { name: 'Còn 1 câu em chưa đọc' }).getByRole('button', { name: 'Nộp luôn' }).click();
    await student.getByRole('button', { name: 'Tiếp tục' }).click();

    await student.getByRole('button', { name: 'Nói luôn' }).click();
    await student.waitForTimeout(1200);
    await student.getByRole('button', { name: 'Xong', exact: true }).click();
    await student.getByRole('button', { name: 'Xong đề' }).click();

    await expect(student.getByRole('heading', { name: 'Em đã nói xong 2 câu' })).toBeVisible();
    await expect(student.getByRole('heading', { name: 'Đọc to: có điểm' })).toBeVisible();
    await expect(student.getByText(/^1\.1: \d+$/)).toBeVisible();
    await expect(student.getByText('1.2: Chưa đọc')).toBeVisible();
    await expect(student.getByText('Ước lượng', { exact: true })).toBeVisible();
    await fits(student);
    // Điểm chưa cao thì có nút đọc lại đúng câu đó; quay lại thì điểm đã đọc còn, và có nút về thẳng màn kết quả.
    const again = student.getByRole('button', { name: 'Đọc lại câu 1.1' });
    if (await again.count()) {
      await again.click();
      await expect(student.getByRole('heading', { name: 'Chi tiết câu 1.1' })).toBeVisible();
      await student.getByRole('button', { name: 'Kết quả' }).click();
      await expect(student.getByRole('heading', { name: 'Em đã nói xong 2 câu' })).toBeVisible();
    }
  } finally {
    setSetting('ai.enabled', enabled);
    setSetting('ai.pronunciation_enabled', pronunciation);
  }
});
