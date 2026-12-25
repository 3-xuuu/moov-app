import { expect, test } from '@playwright/test';
import { grantAiCredit, resetRateLimits, setSetting, settingValue } from './devDb';
import { skipIntro, studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

test('luyện nói: thu âm một câu, có điểm từng từ, nộp bài, Kim cương bị trừ', async ({ page, browser }) => {
  const enabled = settingValue('ai.enabled');
  const pronunciation = settingValue('ai.pronunciation_enabled');
  setSetting('ai.enabled', 'true');
  setSetting('ai.pronunciation_enabled', 'true');
  try {
    const { center, student, home } = await studentWithCourse(page, browser, 0, false, false, true);
    grantAiCredit(center.slug, 5);
    await student.goto(`${home}/map`);
    // Màn giới thiệu khoá (truyện mở đầu) che nút ở lần mở bản đồ đầu tiên.
    const intro = student.getByRole('dialog', { name: 'Truyện mở đầu của khoá học' });
    await student.addLocatorHandler(intro, () => intro.getByRole('button', { name: 'Bỏ qua' }).click());
    await skipIntro(student);
    await student.getByRole('link', { name: 'Bắt đầu học' }).click();

    await expect(student.getByText('The giraffe is tall')).toBeVisible();
    await expect(student.getByText(/Mỗi lần đọc trừ \d+ Kim cương/)).toBeVisible();
    // Giọng mẫu: lần bấm đầu api dựng audio rồi lưu, web tải file theo đường ổn định; bấm lại không gọi api lần hai.
    const sampleCalls: string[] = [];
    student.on('request', (request) => {
      if (/\/api\/(student\/ai\/speaking\/sample|public\/read-aloud\/)/.test(request.url())) sampleCalls.push(new URL(request.url()).pathname);
    });
    const listen = student.getByRole('button', { name: 'Nghe mẫu câu 1' });
    const audio = student.waitForResponse((response) => response.url().includes('/api/public/read-aloud/'));
    await listen.click();
    expect((await audio).status()).toBe(200);
    await expect(listen).toHaveAttribute('aria-pressed', 'false');
    await listen.click();
    await expect(listen).toHaveAttribute('aria-pressed', 'false');
    expect(sampleCalls).toHaveLength(2);
    await expect(student.getByText('Chưa nghe được câu mẫu')).toHaveCount(0);

    await student.getByRole('button', { name: 'Bấm để nói' }).click();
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

    // Nộp bài: điểm đọc từ điểm đã lưu, không do app gửi.
    await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
    await expect(student.getByRole('status').filter({ hasText: /Chính xác|Gần đúng|Chưa đúng/ })).toBeVisible();
    expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);

    // Chip Kim cương ở thanh trên: 5 trừ giá một lượt chấm. Điện thoại (Figma V3-07) không có chip này ở thanh trên.
    await student.goto(home);
    const cost = Number(settingValue('ai.cost_pronunciation'));
    if ((student.viewportSize()?.width ?? 1280) >= 640) {
      await expect(student.getByRole('link', { name: `${5 - cost} Kim cương` }).first()).toBeVisible();
    }
    expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  } finally {
    setSetting('ai.enabled', enabled);
    setSetting('ai.pronunciation_enabled', pronunciation);
  }
});

test('khi AI chưa bật: vẫn nghe mẫu và nộp được, không có nút thu âm', async ({ page, browser }) => {
  const { student, home } = await studentWithCourse(page, browser, 0, false, false, true);
  await student.goto(`${home}/map`);
  // Màn giới thiệu khoá (truyện mở đầu) che nút ở lần mở bản đồ đầu tiên.
  const intro = student.getByRole('dialog', { name: 'Truyện mở đầu của khoá học' });
  await student.addLocatorHandler(intro, () => intro.getByRole('button', { name: 'Bỏ qua' }).click());
  await skipIntro(student);
  await student.getByRole('link', { name: 'Bắt đầu học' }).click();
  await expect(student.getByText('The giraffe is tall')).toBeVisible();
  await expect(student.getByText(/Luyện nói chưa có điểm/)).toBeVisible();
  await expect(student.getByRole('button', { name: 'Bấm để nói' })).toHaveCount(0);
  await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
  await expect(student.getByRole('status').filter({ hasText: /Chính xác|Gần đúng|Chưa đúng/ })).toBeVisible();
});
