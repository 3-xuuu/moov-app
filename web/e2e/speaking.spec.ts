import { expect, test, type Page } from '@playwright/test';
import { grantAiCredit, grantCredits, resetRateLimits, setSetting, settingValue } from './devDb';
import { skipIntro, studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

/** Chủ trung tâm bật Giọng đọc AI cho tiếng Anh và trả code, qua api; chờ worker (10 giây một lượt) tạo xong. */
async function buySentenceVoice(page: Page, origin: string, slug: string, courseId: string) {
  grantCredits(slug, 3);
  const path = `${origin}/api/admin/ai/read-aloud/courses/${courseId}`;
  const settings = await page.request.put(`${path}/settings`, { headers: { Origin: origin }, data: { enabled: true, languages: ['en'] } });
  expect(settings.ok(), `${settings.status()} ${await settings.text()}`).toBeTruthy();
  const { missing } = await settings.json();
  const order = await page.request.post(`${path}/orders`, { headers: { Origin: origin }, data: { requestId: crypto.randomUUID(), credits: missing.credits, renew: false } });
  expect(order.ok(), `${order.status()} ${await order.text()}`).toBeTruthy();
  await expect.poll(async () => (await (await page.request.get(path)).json()).missing ?? null, { timeout: 60_000 }).toBeNull();
}

test('luyện nói: thu âm một câu, có điểm từng từ, nộp bài, lần đầu không mất Kim cương', async ({ page, browser }) => {
  test.setTimeout(150_000);
  const enabled = settingValue('ai.enabled');
  const pronunciation = settingValue('ai.pronunciation_enabled');
  setSetting('ai.enabled', 'true');
  setSetting('ai.pronunciation_enabled', 'true');
  try {
    const { center, student, home, courseId } = await studentWithCourse(page, browser, 0, false, false, true);
    grantAiCredit(center.slug, 5);
    await student.goto(`${home}/map`);
    // Màn giới thiệu khoá (truyện mở đầu) che nút ở lần mở bản đồ đầu tiên.
    const intro = student.getByRole('dialog', { name: 'Truyện mở đầu của khoá học' });
    await student.addLocatorHandler(intro, () => intro.getByRole('button', { name: 'Bỏ qua' }).click());
    await skipIntro(student);
    await student.getByRole('link', { name: 'Bắt đầu học' }).click();

    await expect(student.getByText('The giraffe is tall')).toBeVisible();
    await expect(student.getByRole('status').filter({ hasText: /Còn \d+ lượt AI miễn phí hôm nay/ })).toBeVisible();
    await expect(student.getByText('Lần đầu miễn phí')).toBeVisible();
    // Giọng mẫu: câu chưa có file giáo viên và chưa có giọng AI thì không có nút nghe (không đọc thay bằng giọng của máy).
    const voiceCalls: string[] = [];
    student.on('request', (request) => {
      if (request.url().includes('/api/public/read-aloud/')) voiceCalls.push(new URL(request.url()).pathname);
    });
    const listen = student.getByRole('button', { name: 'Nghe mẫu câu 1' });
    await expect(listen).toHaveCount(0);

    // Chủ trung tâm mua giọng: em mở lại bài thì nghe giọng AI, không phải xuất bản lại; bấm lại không tải lần hai.
    await buySentenceVoice(page, home, center.slug, courseId);
    await student.goto(`${home}/map`);
    await student.getByRole('link', { name: 'Bắt đầu học' }).click();
    const audio = student.waitForResponse((response) => response.url().includes('/api/public/read-aloud/'));
    await listen.click();
    expect((await audio).status()).toBe(200);
    await expect(listen).toHaveAttribute('aria-pressed', 'false');
    await listen.click();
    await expect(listen).toHaveAttribute('aria-pressed', 'false');
    expect(voiceCalls).toHaveLength(1);
    await expect(student.getByText('Chưa nghe được câu mẫu')).toHaveCount(0);

    // Chưa đọc câu nào mà bấm nộp: hỏi lại, không nộp thẳng để nhận 0 điểm.
    await expect(student.getByText('Đã đọc 0/1 câu')).toBeVisible();
    await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
    const unread = student.getByRole('alertdialog', { name: 'Còn 1 câu em chưa đọc' });
    await unread.getByRole('button', { name: 'Đọc tiếp' }).click();
    await expect(unread).toHaveCount(0);

    await student.getByRole('button', { name: 'Đọc câu này' }).click();
    const stop = student.getByRole('button', { name: /^Dừng/ });
    await expect(stop).toBeVisible();
    await student.waitForTimeout(1500);
    await stop.click();
    await expect(student.getByText(/^Điểm: \d+\/100$/)).toBeVisible();
    await expect(student.getByText(/^Cao nhất: \d+\/100$/)).toBeVisible();
    for (const part of ['Đúng âm', 'Trôi chảy', 'Đủ từ']) await expect(student.getByText(new RegExp(`^${part}: \\d+/100$`))).toBeVisible();
    // Mọi từ đều có điểm từng âm, kể cả khi đọc tốt hết.
    const words = student.getByRole('list', { name: 'Điểm từng từ và từng âm' }).getByRole('listitem');
    await expect(words).toHaveCount(4);
    for (const word of ['the', 'giraffe', 'is', 'tall']) await expect(words.filter({ hasText: `/${word}/` })).toHaveCount(1);
    await expect(student.getByRole('button', { name: 'Đọc lại' })).toBeVisible();
    // Nghe lại giọng mình ngay dưới câu, từ bản ghi còn trong máy.
    await student.getByRole('button', { name: 'Nghe lại giọng em' }).click();
    await expect(student.getByRole('button', { name: 'Tạm dừng' })).toBeVisible();
    await expect(student.getByRole('button', { name: 'Nghe lại giọng em' })).toBeVisible({ timeout: 10_000 });
    await expect(student.getByText(/^Đã đọc/)).toHaveCount(0);

    // Nộp bài: điểm đọc từ điểm đã lưu, không do app gửi.
    await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
    await expect(student.getByRole('status').filter({ hasText: /Chính xác|Gần đúng|Chưa đúng/ })).toBeVisible();
    expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);

    // Chip Kim cương ở thanh trên vẫn 5: lần đọc đầu của câu miễn phí. Điện thoại (Figma V3-07) không có chip này ở thanh trên.
    await student.goto(home);
    if ((student.viewportSize()?.width ?? 1280) >= 640) {
      await expect(student.getByRole('link', { name: '5 Kim cương' }).first()).toBeVisible();
    }
    expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  } finally {
    setSetting('ai.enabled', enabled);
    setSetting('ai.pronunciation_enabled', pronunciation);
  }
});

test('khi AI chưa bật: vẫn nộp được, không có nút thu âm; chưa có giọng thì không có nút nghe mẫu', async ({ page, browser }) => {
  const { student, home } = await studentWithCourse(page, browser, 0, false, false, true);
  await student.goto(`${home}/map`);
  // Màn giới thiệu khoá (truyện mở đầu) che nút ở lần mở bản đồ đầu tiên.
  const intro = student.getByRole('dialog', { name: 'Truyện mở đầu của khoá học' });
  await student.addLocatorHandler(intro, () => intro.getByRole('button', { name: 'Bỏ qua' }).click());
  await skipIntro(student);
  await student.getByRole('link', { name: 'Bắt đầu học' }).click();
  await expect(student.getByText('The giraffe is tall')).toBeVisible();
  await expect(student.getByText(/Luyện nói chưa có điểm/)).toBeVisible();
  await expect(student.getByRole('button', { name: /Bấm để nói|Đọc câu này/ })).toHaveCount(0);
  await expect(student.getByRole('button', { name: 'Nghe mẫu câu 1' })).toHaveCount(0);
  await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
  await expect(student.getByRole('status').filter({ hasText: /Chính xác|Gần đúng|Chưa đúng/ })).toBeVisible();
});

test('đoạn dài: ghi quá 15 giây vẫn chấm được; máy chấm bận hay mất mạng thì gửi lại đúng bản ghi cũ', async ({ page, browser }) => {
  test.setTimeout(180_000);
  const passage = 'The town library opens at nine every morning and closes at six in the evening. '.repeat(5).trim();
  const words = 75;
  const enabled = settingValue('ai.enabled');
  const pronunciation = settingValue('ai.pronunciation_enabled');
  setSetting('ai.enabled', 'true');
  setSetting('ai.pronunciation_enabled', 'true');
  try {
    const { student, home } = await studentWithCourse(page, browser, 0, false, false, passage);
    await student.goto(`${home}/map`);
    const intro = student.getByRole('dialog', { name: 'Truyện mở đầu của khoá học' });
    await student.addLocatorHandler(intro, () => intro.getByRole('button', { name: 'Bỏ qua' }).click());
    await skipIntro(student);
    await student.getByRole('link', { name: 'Bắt đầu học' }).click();
    await expect(student.getByText(/^The town library/)).toBeVisible();

    // Lần gửi thứ nhất máy chấm bận, lần thứ hai mất mạng, lần thứ ba tới api thật.
    const sent: string[] = [];
    await student.route('**/api/student/ai/pronunciation?*', async (route) => {
      const url = new URL(route.request().url());
      sent.push(url.searchParams.get('requestId') ?? '');
      expect(Number(url.searchParams.get('durationMs'))).toBeGreaterThan(16_000);
      if (sent.length === 1) await route.fulfill({ status: 503, contentType: 'application/json', body: JSON.stringify({ code: 'SPEECH_BUSY', message: 'busy' }) });
      else if (sent.length === 2) await route.abort();
      else await route.continue();
    });
    await student.getByRole('button', { name: 'Đọc câu này' }).click();
    await expect(student.getByRole('button', { name: /^Dừng \(\d+\/59 giây\)$/ })).toBeVisible();
    await student.waitForTimeout(16_500);
    await student.getByRole('button', { name: /^Dừng/ }).click();

    const resend = student.getByRole('button', { name: 'Gửi lại bản ghi này' });
    await expect(student.getByRole('alert').filter({ hasText: 'Đang có nhiều bạn được chấm cùng lúc' })).toBeVisible();
    await resend.click();
    await expect.poll(() => sent.length).toBe(2);
    await expect(resend).toBeEnabled();
    await resend.click();
    await expect(student.getByText(/^Điểm: \d+\/100$/)).toBeVisible({ timeout: 15_000 });
    await expect(resend).toHaveCount(0);
    // Api báo hỏng thì gửi mã mới; mất mạng thì giữ mã cũ để không bị tính hai lần.
    expect(sent).toHaveLength(3);
    expect(sent[1]).not.toBe(sent[0]);
    expect(sent[2]).toBe(sent[1]);

    // Đoạn dài chỉ bày từ cần luyện, bấm mới bày đủ từng từ.
    expect(await student.getByRole('list', { name: 'Từ cần luyện thêm' }).getByRole('listitem').count()).toBeLessThanOrEqual(12);
    await student.getByRole('button', { name: `Xem điểm cả ${words} từ` }).click();
    await expect(student.getByRole('list', { name: 'Điểm từng từ và từng âm' }).getByRole('listitem')).toHaveCount(words);
    expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
    await student.getByRole('button', { name: 'Chỉ xem từ cần luyện' }).click();
    await expect(student.getByRole('button', { name: `Xem điểm cả ${words} từ` })).toBeVisible();
  } finally {
    setSetting('ai.enabled', enabled);
    setSetting('ai.pronunciation_enabled', pronunciation);
  }
});
