import { expect, test, type Page } from '@playwright/test';
import { grantCredits, resetRateLimits, setSetting, settingValue } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';

test.use({ locale: 'vi-VN' });
let aiEnabled = 'false';
test.beforeEach(() => {
  resetRateLimits();
  aiEnabled = settingValue('ai.enabled');
  setSetting('ai.enabled', 'true');
});
test.afterEach(() => setSetting('ai.enabled', aiEnabled));

const line = (text: string, voice = 'female') => ({ voice, text });
const LONG = 'The children walked to the zoo and looked at every animal. '.repeat(24).trim();

type Audio = { mediaId: string; scriptHash: string };
const content = (script: { voice: string; text: string }[], audio?: { mediaId: string; scriptHash: string | null }) => ({
  script: script.map((entry, index) => ({ id: `l${index + 1}`, speaker: entry.voice === 'male' ? 'Nam' : 'Lan', ...entry })),
  audioMediaId: audio?.mediaId ?? null,
  audioScriptHash: audio?.scriptHash ?? null,
  maxPlays: 2,
  questions: [{ id: 'q1', kind: 'MCQ', prompt: 'Where?', options: [{ id: 'a', text: 'The zoo', correct: true }, { id: 'b', text: 'The park' }] }],
});

const shot = async (page: Page, name: string) => {
  if (process.env.SHOTS) await page.screenshot({ path: `${process.env.SHOTS}/${name}-${page.viewportSize()!.width}.png`, animations: 'disabled' });
};

/** Khoá có hai bài học: bài một có ba bài nghe (chưa có, chưa có, đã có), bài hai có ba (lời băng đã sửa, dùng file riêng, chưa có lời băng). */
async function setup(page: Page, credits: number) {
  const center = await ownerOfNewCenter(page);
  if (credits > 0) grantCredits(center.slug, credits);
  const origin = new URL(page.url()).origin;
  const send = async (method: 'POST' | 'GET' | 'PUT', path: string, data?: unknown) => {
    const res = await page.request.fetch(`${origin}/api/admin${path}`, { method, headers: { Origin: origin }, data });
    expect(res.ok(), `${path}: ${res.status()} ${await res.text()}`).toBeTruthy();
    return res.json();
  };
  const course = await send('POST', '/courses', { title: 'Cambridge Movers' });
  let tree = await send('POST', `/courses/${course.id}/modules`, { title: 'Unit 1' });
  const moduleId = tree.modules[0].id;
  for (const title of ['At the zoo', 'On the phone']) tree = await send('POST', `/courses/${course.id}/modules/${moduleId}/lessons`, { title, kind: 'STANDARD' });
  const [first, second] = tree.modules[0].lessons.map((lesson: { id: string }) => lesson.id) as string[];
  const add = (lessonId: string, title: string, body: unknown) => send('POST', `/courses/${course.id}/lessons/${lessonId}/activities`, { type: 'LISTENING', title, points: 10, content: body });
  const contents = async () => {
    const now = await send('GET', `/courses/${course.id}`);
    const all = now.modules[0].lessons.flatMap((lesson: { activities: { id: string }[] }) => lesson.activities);
    const views = await Promise.all(all.map((activity: { id: string }) => send('GET', `/courses/${course.id}/activities/${activity.id}`)));
    return Object.fromEntries(views.map((view) => [view.title, view.content])) as Record<string, { audioMediaId: string | null; audioScriptHash: string | null; script: { text: string }[] }>;
  };
  return { center, origin, send, add, contents, courseId: course.id as string, first, second };
}

test('chủ trung tâm tạo âm thanh nhiều bài nghe một lần: chọn bài, một giá, không đụng file riêng', async ({ page }) => {
  test.setTimeout(120_000);
  const { center, send, add, contents, courseId, first, second } = await setup(page, 10);
  const ready = [line('This one is ready.')];
  const audio: Audio = await send('POST', '/ai/listening-audio', { requestId: crypto.randomUUID(), language: 'en', lines: ready, acceptedCredits: 1 });
  await add(first, 'Lions', content([line(LONG)]));
  await add(first, 'Monkeys', content([line(`${LONG} Bye.`), line('See you.', 'male')]));
  await add(first, 'Birds', content(ready, audio));
  await add(second, 'Hello', content([line('A new script.')], audio));
  await add(second, 'My voice', content([line('My own file.')], { mediaId: audio.mediaId, scriptHash: null }));

  // ── Từ trang khoá: chọn sẵn đúng ba bài cần tạo ──
  await page.goto(adminUrl(center.slug, `/courses/${courseId}`));
  await expect(page.getByRole('button', { name: 'Tạo âm thanh bài nghe (5)' })).toBeVisible();
  await shot(page, 'bulk-0-trang-khoa');
  await page.getByRole('button', { name: 'Tạo âm thanh bài nghe (5)' }).click();
  const dialog = page.getByRole('dialog', { name: 'Tạo âm thanh cho bài nghe' });
  const all = dialog.getByRole('checkbox', { name: 'Chọn tất cả (3 bài cần tạo)' });
  await expect(all).toBeChecked();
  await expect(dialog.getByRole('checkbox', { name: /Birds/ })).toBeDisabled();
  await expect(dialog.getByRole('checkbox', { name: /My voice/ })).toBeDisabled();
  await expect(dialog.getByText('Đang dùng file của thầy cô')).toBeVisible();
  await expect(dialog.getByText('Đã chọn 3 bài')).toBeVisible();
  await shot(page, 'bulk-1-chon');

  // Bỏ chọn hết rồi chọn lại từng bài.
  await all.uncheck();
  await expect(dialog.getByRole('button', { name: 'Tạo 0 bài' })).toBeDisabled();
  await dialog.getByRole('checkbox', { name: /Hello/ }).check();
  await expect(dialog.getByText('Đã chọn 1 bài')).toBeVisible();
  await expect(dialog.getByRole('button', { name: 'Tạo 1 bài' })).toBeEnabled();
  await dialog.getByRole('checkbox', { name: 'At the zoo' }).check();
  await expect(all).toBeChecked();

  // Gói còn 2.982 ký tự, ba bài cần hơn 2.800: tạo xong không trả thêm hoặc trả đúng số đã báo.
  const before = await contents();
  const wallet = async () => (await send('GET', '/ai/listening-audio/quote?chars=0')) as { centerCredits: number; leftoverChars: number };
  const start = await wallet();
  const button = dialog.getByRole('button', { name: /^(Tạo 3 bài|Dùng \d+ code và tạo 3 bài)$/ });
  const promised = Number((await button.textContent())!.match(/Dùng (\d+) code/)?.[1] ?? 0);
  await button.click();
  await expect(dialog.getByText('Đã xong 3/3 bài')).toBeVisible({ timeout: 60_000 });
  await shot(page, 'bulk-2-xong');
  expect(start.centerCredits - (await wallet()).centerCredits).toBe(promised);

  const after = await contents();
  for (const title of ['Lions', 'Monkeys', 'Hello']) {
    expect(after[title].audioMediaId, title).toBeTruthy();
    expect(after[title].audioScriptHash, title).toBeTruthy();
    expect(after[title].script).toEqual(before[title].script);
  }
  expect(after.Hello.audioMediaId).not.toBe(audio.mediaId);
  expect(after.Birds).toEqual(before.Birds);
  expect(after['My voice']).toEqual(before['My voice']);

  // Đóng rồi mở lại: không còn gì để tạo.
  await dialog.getByRole('button', { name: 'Đóng' }).click();
  await expect(dialog).toBeHidden();
  await page.getByRole('button', { name: 'Tạo âm thanh bài nghe (5)' }).click();
  await expect(dialog.getByText('Bài nghe nào có lời băng cũng đã có âm thanh.')).toBeVisible();
});

test('từ trình soạn bài và lỗi xuất bản; một bài hỏng thì bài khác vẫn xong, làm tiếp được; thiếu code thì không tạo', async ({ page }) => {
  test.setTimeout(120_000);
  const { center, add, contents, courseId, first, second } = await setup(page, 5);
  await add(first, 'One', content([line('Script number one.')]));
  await add(first, 'Two', content([line('Script number two.')]));
  await add(second, 'Three', content([line('Script number three.')]));

  // Lỗi xuất bản dẫn thẳng vào hộp với cả khoá.
  await page.goto(adminUrl(center.slug, `/courses/${courseId}`));
  await page.getByRole('button', { name: 'Xuất bản', exact: true }).click();
  const confirm = page.getByRole('dialog').getByRole('button', { name: 'Xuất bản' });
  const link = page.getByRole('link', { name: 'Tạo âm thanh cho nhiều bài một lần' });
  await expect(confirm.or(link).first()).toBeVisible();
  if (await confirm.isVisible()) await confirm.click();
  await link.click();
  const dialog = page.getByRole('dialog', { name: 'Tạo âm thanh cho bài nghe' });
  await expect(dialog.getByText('Đã chọn 3 bài')).toBeVisible();

  // Từ một bài học: chỉ chọn sẵn các bài nghe của bài đó.
  await page.goto(adminUrl(center.slug, `/courses/${courseId}/lessons/${first}`));
  await page.getByRole('link', { name: 'Tạo âm thanh nhiều bài' }).click();
  await expect(dialog.getByText('Đã chọn 2 bài')).toBeVisible();
  await expect(dialog.getByRole('checkbox', { name: /Three/ })).not.toBeChecked();
  await dialog.getByRole('checkbox', { name: /Three/ }).check();

  // Bài thứ hai hỏng một lần.
  let calls = 0;
  await page.route('**/api/admin/ai/listening-audio', async (route) => {
    calls += 1;
    if (calls === 2) await route.fulfill({ status: 502, json: { code: 'AI_FAILED', message: 'Máy đọc lỗi' } });
    else await route.continue();
  });
  await dialog.getByRole('button', { name: 'Dùng 1 code và tạo 3 bài' }).click();
  await expect(dialog.getByText('Đã xong 2/3 bài')).toBeVisible({ timeout: 60_000 });
  await expect(dialog.getByText('Chưa được')).toBeVisible();
  await expect(dialog.getByText(/Chưa có âm thanh/)).toHaveCount(0);
  await shot(page, 'bulk-3-hong');
  await dialog.getByRole('button', { name: 'Làm tiếp 1 bài còn lại' }).click();
  await expect(dialog.getByText('Đã chọn 1 bài')).toBeVisible();
  await dialog.getByRole('button', { name: 'Tạo 1 bài' }).click();
  await expect(dialog.getByText('Đã xong 1/1 bài')).toBeVisible({ timeout: 60_000 });
  expect(Object.values(await contents()).every((item) => item.audioMediaId)).toBe(true);
});

test('trung tâm hết code: báo thiếu, có lối nạp, không gọi tạo', async ({ page }) => {
  const { center, add, courseId, first } = await setup(page, 0);
  await add(first, 'One', content([line('Script number one.')]));
  let calls = 0;
  page.on('request', (request) => {
    if (request.method() === 'POST' && request.url().endsWith('/ai/listening-audio')) calls += 1;
  });
  await page.goto(adminUrl(center.slug, `/courses/${courseId}?listening-audio=all`));
  const dialog = page.getByRole('dialog', { name: 'Tạo âm thanh cho bài nghe' });
  await expect(dialog.getByText('Trung tâm còn thiếu 1 code. Nạp thêm, hoặc chọn ít bài hơn.')).toBeVisible();
  await expect(dialog.getByRole('link', { name: 'Nạp code' })).toBeVisible();
  await shot(page, 'bulk-4-thieu');
  expect(calls).toBe(0);
});
