import { expect, test, type Browser, type Locator, type Page, type TestInfo } from '@playwright/test';
import { grantAiCredit, latestOtp, resetRateLimits, setSetting, settingValue } from './devDb';
import { studentWithCourse } from './studentFlow';

/** "Lượt AI miễn phí trước, Kim cương sau" (mockup docs/design/v10/90-luot-mien-phi.html), chạy với AI giả của api. */
test.use({ locale: 'vi-VN' });

const KEYS = ['ai.enabled', 'ai.pronunciation_enabled', 'ai.cooldown_seconds', 'ai.free_daily', 'ai.free_turns_enabled', 'ai.free_turns_per_code', 'ai.free_writing_per_code', 'ai.writing_practice_enabled', 'ai.writing_practice_ielts_toeic_enabled'];
let before: Record<string, string> = {};
test.beforeEach(() => {
  test.setTimeout(180_000);
  resetRateLimits();
  before = Object.fromEntries(KEYS.map((key) => [key, settingValue(key)]));
  setSetting('ai.enabled', 'true');
  setSetting('ai.pronunciation_enabled', 'true');
  setSetting('ai.cooldown_seconds', '0');
  setSetting('ai.free_turns_enabled', 'true');
  setSetting('ai.free_turns_per_code', '250');
  setSetting('ai.free_daily', '10');
});
test.afterEach(() => {
  for (const key of KEYS) setSetting(key, before[key]!);
});

const SENTENCES = ['My brother waters the plants every evening.', 'We are going to visit the science museum on Friday.', 'There is a small bakery next to our school.', 'Can you help me carry these books, please?'];

/** Chụp cả màn theo khổ mockup (1440 hay 390). `SHOTS` là thư mục giữ ảnh ngoài thư mục kết quả (bị xoá sau mỗi lượt chạy). */
async function shot(page: Page, testInfo: TestInfo, name: string) {
  const file = `${name}-${page.viewportSize()!.width}.png`;
  await page.screenshot({ path: process.env.SHOTS ? `${process.env.SHOTS}/${file}` : testInfo.outputPath(file), animations: 'disabled' });
}

const fits = async (page: Page) => expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
const tallEnough = async (button: Locator) => expect((await button.boundingBox())!.height).toBeGreaterThanOrEqual(44);
const mockupSize = async (page: Page) => {
  if (page.viewportSize()!.width >= 1000) await page.setViewportSize({ width: 1440, height: 900 });
};

/** Không dùng `skipIntro`: bấm vào bài khi truyện mở đầu còn mở làm handler chờ một nút đã biến mất. */
async function openLesson(student: Page, home: string) {
  await student.goto(`${home}/map`);
  await student.getByRole('link', { name: 'Bắt đầu học' }).dispatchEvent('click');
}

/** Khoá có một bài đọc to bốn câu, em đã vào bài; `sent` là các lượt chấm app gửi đi. */
async function readAloud(page: Page, browser: Browser) {
  const made = await studentWithCourse(page, browser, 0, false, false, true);
  const origin = new URL(page.url()).origin;
  const tree = await (await page.request.get(`${origin}/api/admin/courses/${made.courseId}`)).json();
  const activity = tree.modules[0].lessons[0].activities[0] as { id: string };
  const put = await page.request.put(`${origin}/api/admin/courses/${made.courseId}/activities/${activity.id}`, {
    headers: { Origin: origin },
    data: { type: 'SPEAKING', title: 'Read aloud', content: { sentences: SENTENCES.map((text, index) => ({ id: `s${index + 1}`, text })) } },
  });
  expect(put.ok(), await put.text()).toBeTruthy();
  const published = await page.request.post(`${origin}/api/admin/courses/${made.courseId}/publish`, { headers: { Origin: origin }, data: {} });
  expect(published.ok(), await published.text()).toBeTruthy();

  const { student, home } = made;
  const sent: { url: URL; bytes: string | undefined }[] = [];
  student.on('request', (request) => {
    if (request.url().includes('/api/student/ai/pronunciation')) sent.push({ url: new URL(request.url()), bytes: request.headers()['content-length'] });
  });
  await student.addInitScript(() => {
    const media = navigator.mediaDevices;
    const real = media.getUserMedia.bind(media);
    media.getUserMedia = (constraints) => {
      (window as unknown as { mics: number }).mics = ((window as unknown as { mics?: number }).mics ?? 0) + 1;
      return real(constraints);
    };
  });
  await mockupSize(student);
  await openLesson(student, home);
  await expect(student.getByText(SENTENCES[0]!)).toBeVisible();
  const card = (n: number) => student.getByRole('listitem').filter({ hasText: SENTENCES[n - 1]! });
  return { ...made, sent, card };
}

/** Bấm nút đọc rồi dừng sau hơn một giây. */
async function record(student: Page, button: Locator) {
  await button.click();
  await finishRecording(student);
}

async function finishRecording(student: Page) {
  const stop = student.getByRole('button', { name: /^Dừng/ });
  await expect(stop).toBeVisible();
  await student.waitForTimeout(1200);
  await stop.click();
}

test('đọc to: lần đầu miễn phí kể cả khi hết lượt và hết Kim cương; đọc lại thì hỏi một lần rồi thôi', async ({ page, browser }, testInfo) => {
  setSetting('ai.free_daily', '1');
  const { student, center, sent, card } = await readAloud(page, browser);
  const first = (n: number) => card(n).getByRole('button', { name: 'Đọc câu này' });
  const again = (n: number) => card(n).getByRole('button', { name: /^Đọc lại/ });

  await expect(student.getByRole('status').filter({ hasText: 'Còn 1 lượt AI miễn phí hôm nay' })).toBeVisible();
  await expect(student.getByText('Lần đầu miễn phí')).toHaveCount(4);
  await expect(first(1)).toBeVisible();
  await expect(card(1).getByRole('img', { name: 'Kim cương' })).toHaveCount(0);
  await expect(student.getByText(/Mỗi lần đọc/)).toHaveCount(0);
  await tallEnough(first(1));
  await fits(student);
  await shot(student, testInfo, 'doc-to-con-luot');

  // Hai lần đầu không ăn lượt ngày; đọc lại thì ăn lượt cuối.
  await record(student, first(1));
  await expect(card(1).getByText(/^Điểm: \d+\/100$/)).toBeVisible();
  await record(student, first(2));
  await expect(card(2).getByText(/^Điểm: \d+\/100$/)).toBeVisible();
  await expect(student.getByRole('status').filter({ hasText: 'Còn 1 lượt AI miễn phí hôm nay' })).toBeVisible();
  await expect(again(1)).toHaveAccessibleName('Đọc lại');
  await record(student, again(1));
  await expect(student.getByRole('status').filter({ hasText: 'Hết lượt miễn phí hôm nay. Mai có 1 lượt mới.' })).toBeVisible();
  await expect(again(1)).toHaveAccessibleName('Đọc lại · 2 Kim cương');
  await expect(first(3)).toHaveAccessibleName('Đọc câu này');

  // Câu chưa có điểm: hết lượt, không có Kim cương vẫn đọc được.
  await record(student, first(3));
  await expect(card(3).getByText(/^Điểm: \d+\/100$/)).toBeVisible();
  expect(sent.every((turn) => !turn.url.searchParams.has('acceptedCost'))).toBe(true);
  await expect(student.getByText(/Đã dùng \d+ Kim cương/)).toHaveCount(0);
  await student.evaluate(() => window.scrollTo(0, 0));
  await fits(student);
  await shot(student, testInfo, 'doc-to-het-luot');

  // Hết lượt, không đủ Kim cương: không bật micro, hộp nói mai có lượt.
  await again(1).click();
  const broke = student.getByRole('dialog', { name: 'Mai em có 1 lượt mới' });
  await expect(broke).toBeVisible();
  await expect(broke.getByText('Bài vẫn làm tiếp được bình thường.')).toBeVisible();
  await expect(broke.getByRole('button', { name: 'Làm tiếp bài' })).toBeFocused();
  await expect(student.getByRole('button', { name: /^Dừng/ })).toHaveCount(0);
  await shot(student, testInfo, 'het-kim-cuong');
  await broke.getByRole('button', { name: 'Nhờ bố mẹ' }).click();
  expect(await broke.getByLabel('Link gửi bố mẹ').inputValue()).toContain('/pay/ai/');
  await fits(student);
  await student.keyboard.press('Escape');
  await expect(broke).toHaveCount(0);
  await expect(again(1)).toBeFocused();

  // Bố mẹ nạp rồi; mở lại bài: câu đã có điểm (server nhớ) vẫn là "Đọc lại".
  grantAiCredit(center.slug, 10);
  await student.reload();
  await expect(again(3)).toHaveAccessibleName('Đọc lại · 2 Kim cương');
  await expect(student.getByText('Lần đầu miễn phí')).toHaveCount(1);
  const asked = sent.length;

  await again(1).click();
  const ask = student.getByRole('dialog', { name: 'Hôm nay em đã dùng hết lượt miễn phí' });
  await expect(ask).toContainText('Đọc lại câu này dùng 2 Kim cương. Em đang có 10.');
  await expect(ask.getByRole('button', { name: 'Để mai' })).toBeFocused();
  await expect(student.getByRole('button', { name: /^Dừng/ })).toHaveCount(0);
  await tallEnough(ask.getByRole('button', { name: 'Để mai' }));
  await fits(student);
  await shot(student, testInfo, 'hop-hoi');
  await ask.getByRole('button', { name: 'Để mai' }).click();
  await expect(ask).toHaveCount(0);
  await expect(student.getByRole('button', { name: /^Dừng/ })).toHaveCount(0);
  expect(sent).toHaveLength(asked);

  // "Để mai" không nhớ: bấm lại vẫn hỏi.
  await again(1).click();
  await ask.getByRole('button', { name: 'Dùng Kim cương' }).click();
  await finishRecording(student);
  await expect(card(1).getByText('Đã dùng 2 Kim cương, còn 8')).toBeVisible();
  expect(sent.at(-1)!.url.searchParams.get('acceptedCost')).toBe('2');
  await shot(student, testInfo, 'doc-to-da-dung');

  // Đã đồng ý trong ngày: không hỏi lại.
  await again(2).click();
  await finishRecording(student);
  await expect(ask).toHaveCount(0);
  await expect(card(2).getByText('Đã dùng 2 Kim cương, còn 6')).toBeVisible();
});

test('đọc to: api đòi trả giữa chừng thì hỏi rồi gửi lại cùng bản ghi; lượt miễn phí hỏng thì nói không tính', async ({ page, browser }, testInfo) => {
  const { student, center, sent, card } = await readAloud(page, browser);
  grantAiCredit(center.slug, 10);
  await student.reload();

  await student.route('**/api/student/ai/pronunciation**', (route) => route.fulfill({ status: 422, contentType: 'application/problem+json', body: JSON.stringify({ code: 'SPEECH_NOT_HEARD' }) }));
  await record(student, card(1).getByRole('button', { name: 'Đọc câu này' }));
  await expect(card(1).getByRole('alert')).toHaveText('Moov AI chưa nghe thấy tiếng em đọc. Em đọc to hơn nhé. Lượt này không tính.');
  await student.unroute('**/api/student/ai/pronunciation**');

  await record(student, card(1).getByRole('button', { name: 'Đọc câu này' }));
  await expect(card(1).getByText(/^Điểm: \d+\/100$/)).toBeVisible();
  const mics = () => student.evaluate(() => (window as unknown as { mics: number }).mics);
  const opened = await mics();
  const asked = sent.length;

  // Em đang đọc thì lượt miễn phí hết (đã dùng ở máy khác): app vẫn tưởng còn.
  await card(1).getByRole('button', { name: 'Đọc lại', exact: true }).click();
  await expect(student.getByRole('button', { name: /^Dừng/ })).toBeVisible();
  setSetting('ai.free_daily', '0');
  await finishRecording(student);
  const ask = student.getByRole('dialog', { name: 'Hôm nay em đã dùng hết lượt miễn phí' });
  await expect(ask).toContainText('Đọc lại câu này dùng 2 Kim cương. Em đang có 10.');
  await shot(student, testInfo, 'giua-chung');
  await ask.getByRole('button', { name: 'Dùng Kim cương' }).click();
  await expect(card(1).getByText('Đã dùng 2 Kim cương, còn 8')).toBeVisible();

  const [refused, paid] = sent.slice(asked);
  expect(sent).toHaveLength(asked + 2);
  expect(refused!.url.searchParams.has('acceptedCost')).toBe(false);
  expect(paid!.url.searchParams.get('acceptedCost')).toBe('2');
  expect(paid!.url.searchParams.get('requestId')).toBe(refused!.url.searchParams.get('requestId'));
  expect(paid!.bytes).toBe(refused!.bytes);
  expect(await mics()).toBe(opened + 1);
});

/** Trả lời sai câu trắc nghiệm rồi mở khung gợi ý (cột phải ở máy tính, tờ trượt ở điện thoại). */
async function wrongThenHints(student: Page) {
  await student.getByRole('radio', { name: 'Green' }).check();
  await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
  await student.getByRole('button', { name: /^(Gợi ý|Cần gợi ý\?)/ }).click();
  const panel = student.getByRole('region', { name: 'Gợi ý từ Moov AI' });
  await expect(panel).toBeVisible();
  return panel;
}

test('gợi ý: còn lượt không ghi giá; hết lượt của mã thì không hứa mai có lượt', async ({ page, browser }, testInfo) => {
  const { student, home, center, email } = await studentWithCourse(page, browser, 1, false, true);
  await mockupSize(student);
  await openLesson(student, home);
  let panel = await wrongThenHints(student);
  const button = () => panel.getByRole('button', { name: /^Gợi ý (cho em|tiếp)/ });

  await expect(button()).toHaveAccessibleName('Gợi ý cho em');
  await expect(panel.getByRole('status').filter({ hasText: 'Còn 10 lượt' })).toBeVisible();
  await expect(panel.getByText(/Kim cương/)).toHaveCount(0);
  await tallEnough(button());
  await fits(student);
  await shot(student, testInfo, 'goi-y-con-luot');
  await button().click();
  await expect(panel.getByText('Gợi ý 1', { exact: true })).toBeVisible();
  await expect(panel.getByRole('status').filter({ hasText: 'Còn 9 lượt' })).toBeVisible();

  // Tổng theo mã cạn: ghi giá, không có Kim cương thì hộp không nhắc ngày mai.
  setSetting('ai.free_turns_per_code', '0');
  await student.reload();
  panel = await wrongThenHints(student);
  await expect(button()).toHaveAccessibleName('Gợi ý tiếp · 1 Kim cương');
  await button().click();
  const title = 'Em đã dùng hết lượt AI miễn phí của khoá';
  const broke = student.getByRole('dialog', { name: title });
  await expect(broke).toBeVisible();
  await expect(broke).not.toContainText(/lượt mới|Mai em/);
  await shot(student, testInfo, 'pool-het-kim-cuong');
  // Esc chỉ đóng hộp hỏi, khung gợi ý (tờ trượt ở điện thoại) còn nguyên.
  await student.keyboard.press('Escape');
  await expect(broke).toHaveCount(0);
  await expect(panel).toBeVisible();
  await expect(button()).toBeFocused();

  grantAiCredit(center.slug, 5);
  await student.reload();
  panel = await wrongThenHints(student);
  await button().click();
  const ask = student.getByRole('dialog', { name: title });
  await expect(ask).toContainText('Gợi ý này dùng 1 Kim cương. Em đang có 5.');
  await expect(ask).not.toContainText(/lượt mới|Để mai/);
  await expect(ask.getByRole('button', { name: 'Để sau' })).toBeFocused();
  await shot(student, testInfo, 'pool-hop-hoi');
  await ask.getByRole('button', { name: 'Dùng Kim cương' }).click();
  await expect(panel.getByText('Gợi ý 2', { exact: true })).toBeVisible();
  await expect(panel.getByText('Đã dùng 1 Kim cương, còn 4')).toBeVisible();
  await fits(student);
  await shot(student, testInfo, 'goi-y-da-dung');

  // Nhật ký của phụ huynh: lượt miễn phí ghi "Miễn phí", lượt dùng Kim cương ghi số.
  await student.goto(`${home}/parent`);
  await student.getByRole('button', { name: 'Gửi mã xác minh' }).click();
  await student.getByLabel('Mã xác minh 6 số').fill(latestOtp(email, 'parent-pin-otp'));
  await student.getByLabel('PIN mới (4 số)').fill('4827');
  await student.getByLabel('Nhập lại PIN').fill('4827');
  await student.getByRole('button', { name: 'Lưu PIN' }).click();
  const log = student.getByRole('region', { name: 'Nhật ký dùng AI' });
  await expect(log.getByRole('listitem')).toHaveCount(2);
  await expect(log.getByRole('listitem').first()).toContainText('−1');
  await expect(log.getByRole('listitem').last()).toContainText('Miễn phí');
  await log.scrollIntoViewIfNeeded();
  await shot(student, testInfo, 'nhat-ky-phu-huynh');
});

test('AI chấm bài: bài miễn phí không ghi giá; hết bài thì ghi giá, hỏi rồi mới dùng Kim cương', async ({ page, browser }, testInfo) => {
  setSetting('ai.free_writing_per_code', '1');
  setSetting('ai.writing_practice_enabled', 'true');
  setSetting('ai.writing_practice_ielts_toeic_enabled', 'true');
  const { student, home, center, courseId } = await studentWithCourse(page, browser, 1);
  const origin = new URL(page.url()).origin;
  const post = async (path: string, data: unknown) => {
    const response = await page.request.post(`${origin}/api/admin/courses/${courseId}${path}`, { headers: { Origin: origin }, data });
    expect(response.ok(), await response.text()).toBeTruthy();
    return response.json();
  };
  const first = await (await page.request.get(`${origin}/api/admin/courses/${courseId}`)).json();
  // Bài viết đứng sau câu trắc nghiệm của bài học đầu: bài học sau còn khoá với em mới.
  await post(`/lessons/${first.modules[0].lessons[0].id}/activities`, {
    type: 'WRITING',
    title: 'Task 2',
    content: { prompt: [{ type: 'TEXT', markdown: 'Some people prefer to study alone. Discuss.' }], aiGuide: { rubric: 'IELTS_GENERAL', taskType: 'IELTS_TASK_2' } },
  });
  await post('/publish', {});
  grantAiCredit(center.slug, 40);

  await mockupSize(student);
  await openLesson(student, home);
  await student.getByRole('radio', { name: 'Blue' }).check();
  await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
  await student.getByRole('button', { name: /Tiếp tục/ }).click();
  const tab = student.getByRole('tab', { name: 'Bài viết' });
  if (await tab.isVisible()) await tab.click();
  await student.getByRole('textbox', { name: 'Bài viết của em' }).fill(Array.from({ length: 30 }, (_, i) => `word${i + 1}`).join(' '));
  const panel = student.getByRole('region', { name: /chấm/i }).filter({ has: student.getByRole('button', { name: /^AI chấm bài/ }) });
  const button = panel.getByRole('button', { name: /^AI chấm bài/ });

  await expect(button).toHaveAccessibleName('AI chấm bài');
  await expect(panel.getByRole('status').filter({ hasText: 'Còn 1 bài miễn phí' })).toBeVisible();
  await panel.scrollIntoViewIfNeeded();
  await fits(student);
  await shot(student, testInfo, 'cham-bai-con-luot');
  await button.click();
  await expect(student.getByText('AI chấm, điểm ước lượng')).toBeVisible();
  await expect(student.getByText(/Đã dùng \d+ Kim cương/)).toHaveCount(0);

  await expect(button).toHaveAccessibleName(/^AI chấm bài · \d+ Kim cương$/);
  await panel.scrollIntoViewIfNeeded();
  await shot(student, testInfo, 'cham-bai-het-luot');
  await button.click();
  const ask = student.getByRole('dialog', { name: 'Em đã dùng bài chấm miễn phí' });
  await expect(ask).toContainText(/Chấm bài này dùng \d+ Kim cương/);
  await expect(ask).not.toContainText(/lượt mới/);
  await shot(student, testInfo, 'cham-bai-hop-hoi');
  await ask.getByRole('button', { name: 'Dùng Kim cương' }).click();
  await expect(panel.getByText(/Đã dùng \d+ Kim cương, còn \d+/)).toBeVisible();
  await fits(student);
});

test('công tắc tắt thì như cũ: nút ghi giá, không dòng lượt, không hộp hỏi', async ({ page, browser }, testInfo) => {
  setSetting('ai.free_turns_enabled', 'false');
  const { student, center, sent, card } = await readAloud(page, browser);
  grantAiCredit(center.slug, 10);
  await student.reload();

  await expect(student.getByText('Mỗi lần đọc dùng 2 Kim cương. Điểm cao nhất của mỗi câu được giữ lại.')).toBeVisible();
  await expect(student.getByText('Lần đầu miễn phí')).toHaveCount(0);
  await expect(student.locator('[data-turn-line]')).toHaveCount(0);
  const button = card(1).getByRole('button', { name: 'Bấm để nói · 2 Kim cương' });
  await shot(student, testInfo, 'cong-tac-tat');
  await record(student, button);
  await expect(student.getByRole('dialog')).toHaveCount(0);
  await expect(card(1).getByText('Đã dùng 2 Kim cương, còn 8')).toBeVisible();
  expect(sent.at(-1)!.url.searchParams.has('acceptedCost')).toBe(false);
});
