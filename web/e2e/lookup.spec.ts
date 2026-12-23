import { expect, test, type Browser, type Page } from '@playwright/test';
import { grantAiCredit, resetRateLimits, setSetting, settingValue } from './devDb';
import { studentWithCourse } from './studentFlow';

/** Bôi đen để tra từ / dịch (V152), chạy với AI giả của api: từ thì trả mẫu "beautiful", đoạn thì trả "[vi] ...", chữ có "fake-fail" thì lỗi. */
test.use({ locale: 'vi-VN' });

const KEYS = ['ai.enabled', 'ai.lookup_enabled', 'ai.lookup_free_daily', 'ai.lookup_daily_cap', 'ai.lookup_speech_daily_cap'];
let before: Record<string, string> = {};
test.beforeEach(() => {
  resetRateLimits();
  before = Object.fromEntries(KEYS.map((key) => [key, settingValue(key)]));
  setSetting('ai.enabled', 'true');
  setSetting('ai.lookup_enabled', 'true');
});
test.afterEach(() => {
  for (const key of KEYS) setSetting(key, before[key]!);
});

const TEXT = ['She has a beautiful voice.', 'I like cats very much.', 'Birds can fly.', '12345', 'fake-fail'].join('\n\n');

type Sent = { requestId: string; text: string; mode: string; targetLanguage: string; fallbackLanguage: string; context?: string; allowPaid: boolean };

async function openLesson(page: Page, browser: Browser, lesson: Record<string, unknown> = {}) {
  const made = await studentWithCourse(page, browser, 1);
  const { student, home } = made;
  const sent: Sent[] = [];
  student.on('request', (request) => {
    if (request.url().endsWith('/api/student/ai/lookup')) sent.push(request.postDataJSON() as Sent);
  });
  await student.context().grantPermissions(['clipboard-read', 'clipboard-write']);
  await student.route(/\/api\/student\/courses\/[0-9a-f-]{36}\/lessons\/[0-9a-f-]{36}$/, async (route) => {
    const real = (await (await route.fetch()).json()) as { activities: Record<string, unknown>[] };
    const [first] = real.activities;
    const content = { prompt: [{ type: 'TEXT', markdown: TEXT }], options: [{ id: 'a', text: 'Blue' }, { id: 'b', text: 'Green' }] };
    await route.fulfill({ json: { ...real, ...lesson, activities: [{ ...first, content }] } });
  });
  await student.goto(`${home}/map`);
  // Đi thẳng vào bài: khoá mới có thể đang mở truyện mở đầu che bản đồ.
  await student.goto(new URL((await student.getByRole('link', { name: 'Bắt đầu học' }).getAttribute('href'))!, home).href);
  await expect(student.getByText('She has a beautiful voice.')).toBeVisible();
  await expect(student.getByTitle('Kim cương', { exact: false })).toBeVisible();
  return { ...made, sent, popup: student.getByRole('dialog', { name: 'Tra từ' }) };
}

/** Kéo chuột thật qua chữ `text` (`handles`: chỉ đặt vùng chọn, như kéo tay cầm trên điện thoại, không có `pointerup`). */
async function select(page: Page, text: string, handles = false) {
  const box = await page.evaluate(
    ([wanted, set]) => {
      const walker = document.createTreeWalker(document.querySelector('dialog[open]') ?? document.querySelector('main')!, NodeFilter.SHOW_TEXT);
      for (let node = walker.nextNode(); node; node = walker.nextNode()) {
        const at = node.textContent!.indexOf(wanted as string);
        if (at < 0) continue;
        const range = document.createRange();
        range.setStart(node, at);
        range.setEnd(node, at + (wanted as string).length);
        node.parentElement!.scrollIntoView({ block: 'nearest' });
        if (set) document.getSelection()!.setBaseAndExtent(node, at, node, at + (wanted as string).length);
        const rect = range.getBoundingClientRect();
        return { left: rect.left, right: rect.right, y: rect.top + rect.height / 2 };
      }
      throw new Error(`không thấy chữ ${wanted}`);
    },
    [text, handles] as const,
  );
  if (handles) return;
  await page.mouse.move(box.left + 0.5, box.y);
  await page.mouse.down();
  await page.mouse.move((box.left + box.right) / 2, box.y);
  await page.mouse.move(box.right - 0.5, box.y);
  await page.mouse.up();
}

test('một từ ra nghĩa, một câu ra bản dịch; sao chép, đổi ngôn ngữ và nhớ sau khi tải lại, tra lại không gọi api', async ({ page, browser }) => {
  const { student, popup, sent } = await openLesson(page, browser);
  await select(student, 'beautiful');
  await expect(popup.getByText('beautiful', { exact: true })).toBeVisible();
  await expect(popup.getByText('/ˈbjuː.tɪ.fəl/ · Tính từ')).toBeVisible();
  await expect(popup.getByText('Cô ấy có một giọng hát tuyệt đẹp.')).toBeVisible();
  expect(sent).toHaveLength(1);
  if (process.env.SHOTS) await student.screenshot({ path: `${process.env.SHOTS}/lookup-word-${student.viewportSize()!.width}.png` });
  expect(sent[0]).toMatchObject({ text: 'beautiful', mode: 'word', targetLanguage: 'vi', allowPaid: false });
  expect(sent[0]!.context).toContain('She has a beautiful voice.');
  await popup.getByRole('button', { name: 'Sao chép' }).click();
  await expect(popup.getByRole('button', { name: 'Đã sao chép' })).toBeVisible();
  expect(await student.evaluate(() => navigator.clipboard.readText())).toBe('beautiful\nTính từ: xinh đẹp, tuyệt đẹp');

  // Esc đóng; vùng chọn còn đó nhưng phím nhả ra không mở lại.
  await student.keyboard.press('Escape');
  await expect(popup).toBeHidden();
  await student.waitForTimeout(500);
  await expect(popup).toBeHidden();

  await select(student, 'I like cats very much.');
  await expect(popup.getByText('Văn bản gốc · Tiếng Anh')).toBeVisible();
  await expect(popup.getByText('[vi] I like cats very much')).toBeVisible();
  expect(sent[1]).toMatchObject({ mode: 'text' });
  expect(sent[1]!.context).toBeUndefined();

  const language = popup.getByLabel('Dịch sang');
  await language.selectOption('fr');
  await expect(popup.getByText('[fr] I like cats very much')).toBeVisible();
  // Chữ đang tra là tiếng Anh: không mời dịch sang tiếng Anh.
  await expect(language.locator('option')).toHaveCount(9);
  await expect(language.locator('option[value="en"]')).toHaveCount(0);
  if (process.env.SHOTS) await student.screenshot({ path: `${process.env.SHOTS}/lookup-languages-${student.viewportSize()!.width}.png` });

  // Đang tra lại, hay tra hỏng, cũng không mời lại tiếng gốc.
  let release!: () => void;
  const held = new Promise<void>((resolve) => (release = resolve));
  await student.route('**/api/student/ai/lookup', async (route) => {
    await held;
    await route.abort();
  });
  await language.selectOption('ja');
  await expect(popup.getByText('Đang tra…')).toBeVisible();
  await expect(language.locator('option[value="en"]')).toHaveCount(0);
  release();
  await expect(popup.getByRole('button', { name: 'Thử lại' })).toBeVisible();
  await expect(language.locator('option[value="en"]')).toHaveCount(0);
  await student.unroute('**/api/student/ai/lookup');
  await language.selectOption('fr');
  await expect(popup.getByText('[fr] I like cats very much')).toBeVisible();

  // Bấm ra ngoài thì đóng.
  await student.mouse.click(5, 300);
  await expect(popup).toBeHidden();

  // Popup chỉ hoạt động khi đã biết công tắc AI: chờ câu trả lời đó (chip Kim cương hiện ra) rồi mới chọn chữ.
  await student.reload();
  await expect(student.getByText('She has a beautiful voice.')).toBeVisible();
  await expect(student.getByTitle('Kim cương', { exact: false })).toBeVisible();
  await select(student, 'Birds can fly.', true);
  await expect(popup.getByLabel('Dịch sang')).toHaveValue('fr');
  await expect(popup.getByText('[fr] Birds can fly')).toBeVisible();

  // Em đang để English rồi tra chữ tiếng Anh: dịch sang tiếng Việt, ô chọn nói đúng tiếng đó, lựa chọn đã lưu giữ nguyên.
  await student.evaluate(() => localStorage.setItem('moov.lookupLang', 'en'));
  await student.reload();
  await expect(student.getByText('She has a beautiful voice.')).toBeVisible();
  await expect(student.getByTitle('Kim cương', { exact: false })).toBeVisible();
  await select(student, 'I like cats very much.', true);
  await expect(popup.getByText('[vi] I like cats very much')).toBeVisible();
  await expect(popup.getByText('Bản dịch Tiếng Việt')).toBeVisible();
  await expect(language).toHaveValue('vi');
  await expect(language.locator('option[value="en"]')).toHaveCount(0);
  expect(sent.at(-1)).toMatchObject({ targetLanguage: 'en', fallbackLanguage: 'vi' });
  expect(await student.evaluate(() => localStorage.getItem('moov.lookupLang'))).toBe('en');
});

test('không tra ở ô nhập, số, chữ quá dài; chọn nhanh chỉ hiện đoạn cuối; popup không tràn màn hình', async ({ page, browser }) => {
  const { student, popup, sent } = await openLesson(page, browser);
  await student.evaluate(() => {
    const main = document.querySelector('main')!;
    main.insertAdjacentHTML('beforeend', '<input id="pw" type="password" value="secretword"><textarea id="ta">hello world</textarea><p id="long"></p>');
    document.querySelector('#long')!.textContent = 'word '.repeat(401);
  });
  for (const id of ['#pw', '#ta']) {
    await student.locator(id).focus();
    await student.locator(id).selectText();
    await student.waitForTimeout(500);
    await expect(popup).toBeHidden();
  }
  await select(student, '12345');
  await student.waitForTimeout(500);
  await expect(popup).toBeHidden();
  expect(sent).toHaveLength(0);

  await student.evaluate(() => document.getSelection()!.selectAllChildren(document.querySelector('#long')!));
  await expect(popup.getByText('Đoạn chọn dài quá (tối đa 2.000 ký tự).', { exact: false })).toBeVisible();
  expect(sent).toHaveLength(0);
  await student.evaluate(() => document.querySelector('#long')!.remove());

  // Ba lần chọn liên tiếp, câu trả lời của lần đầu về sau cùng.
  let first = true;
  await student.route('**/api/student/ai/lookup', async (route) => {
    const slow = first;
    first = false;
    if (slow) await new Promise((resolve) => setTimeout(resolve, 1_500));
    await route.continue().catch(() => {});
  });
  await select(student, 'Birds can fly.');
  await select(student, 'I like cats');
  await select(student, 'very much');
  await expect(popup.getByText('[vi] very much')).toBeVisible();
  await student.waitForTimeout(1_800);
  await expect(popup.getByText('[vi] very much')).toBeVisible();
  await student.unroute('**/api/student/ai/lookup');

  for (const place of ['top:0;left:0', 'top:0;right:0', 'bottom:0;left:0', 'bottom:0;right:0']) {
    await student.evaluate((css) => {
      document.querySelector('#edge')?.remove();
      document.querySelector('main')!.insertAdjacentHTML('beforeend', `<p id="edge" style="position:fixed;z-index:30;background:#fff;${css}">corner words here</p>`);
      document.getSelection()!.selectAllChildren(document.querySelector('#edge')!);
    }, place);
    await expect(popup.getByText('[vi] corner words here')).toBeVisible();
    const box = (await popup.boundingBox())!;
    const size = student.viewportSize()!;
    expect(box.x, place).toBeGreaterThanOrEqual(7.5);
    expect(box.y, place).toBeGreaterThanOrEqual(7.5);
    expect(box.x + box.width, place).toBeLessThanOrEqual(size.width - 7.5);
    expect(box.y + box.height, place).toBeLessThanOrEqual(size.height - 7.5);
  }
});

test('hết lượt miễn phí thì hỏi trước khi trừ Kim cương; lỗi mạng gửi lại cùng mã; AI lỗi thì mã mới', async ({ page, browser }) => {
  setSetting('ai.lookup_free_daily', '0');
  const { student, popup, sent, center } = await openLesson(page, browser);
  await select(student, 'beautiful');
  await expect(popup.getByText('Em đã dùng hết 0 lượt miễn phí hôm nay.')).toBeVisible();
  await popup.getByRole('button', { name: 'Tra tiếp (1 Kim cương)' }).click();
  await expect(popup.getByText('Em không đủ Kim cương để tra tiếp.')).toBeVisible();

  grantAiCredit(center.slug, 5);
  await student.mouse.click(5, 300);
  await select(student, 'voice');
  await popup.getByRole('button', { name: 'Tra tiếp (1 Kim cương)' }).click();
  await expect(popup.getByText('voice', { exact: true })).toBeVisible();
  expect(sent.at(-1)).toMatchObject({ text: 'voice', allowPaid: true });

  setSetting('ai.lookup_free_daily', '30');
  await student.route('**/api/student/ai/lookup', (route) => route.abort());
  await student.keyboard.press('Escape');
  await select(student, 'Birds');
  await expect(popup.getByText('Chưa tra được. Em thử lại nhé.')).toBeVisible();
  await student.unroute('**/api/student/ai/lookup');
  await popup.getByRole('button', { name: 'Thử lại' }).click();
  await expect(popup.getByText('Birds', { exact: true })).toBeVisible();
  expect(sent.at(-1)!.requestId).toBe(sent.at(-2)!.requestId);

  await student.keyboard.press('Escape'); // popup đang che đoạn dưới
  await select(student, 'fake-fail');
  await popup.getByRole('button', { name: 'Thử lại' }).click();
  await expect.poll(() => sent.filter((body) => body.text === 'fake-fail').length).toBe(2);
  expect(sent.at(-1)!.requestId).not.toBe(sent.at(-2)!.requestId);
});

test('đóng popup giữa lúc tra lượt trả tiền: chọn lại thấy kết quả, chỉ trừ một lần; cổng lỗi thì gửi lại cùng mã', async ({ page, browser }) => {
  setSetting('ai.lookup_free_daily', '0');
  const { student, popup, sent, center } = await openLesson(page, browser);
  grantAiCredit(center.slug, 5);
  let answered = 0;
  await student.route('**/api/student/ai/lookup', async (route) => {
    const response = await route.fetch();
    if (response.ok()) await new Promise((resolve) => setTimeout(resolve, 1_500));
    await route.fulfill({ response });
    if (response.ok()) answered++;
  });
  await select(student, 'beautiful');
  await popup.getByRole('button', { name: 'Tra tiếp (1 Kim cương)' }).click();
  await expect(popup.getByText('Đang tra…')).toBeVisible();
  await student.mouse.click(5, 300);
  await expect(popup).toBeHidden();
  await expect.poll(() => answered).toBe(1);
  await select(student, 'beautiful');
  await expect(popup.getByText('/ˈbjuː.tɪ.fəl/ · Tính từ')).toBeVisible();
  expect(sent.filter((body) => body.allowPaid)).toHaveLength(1);
  await student.unroute('**/api/student/ai/lookup');

  // Api đã tính lượt nhưng cổng trả 502 trần: thử lại dùng cùng mã, số dư chỉ giảm một lần nữa.
  await student.keyboard.press('Escape');
  await select(student, 'voice');
  await expect(popup.getByRole('button', { name: 'Tra tiếp (1 Kim cương)' })).toBeVisible();
  await student.route('**/api/student/ai/lookup', async (route) => {
    await route.fetch();
    await route.fulfill({ status: 502, contentType: 'text/html', body: '<h1>Bad gateway</h1>' });
  });
  await popup.getByRole('button', { name: 'Tra tiếp (1 Kim cương)' }).click();
  await expect(popup.getByText('Chưa tra được. Em thử lại nhé.')).toBeVisible();
  await student.unroute('**/api/student/ai/lookup');
  const answer = student.waitForResponse('**/api/student/ai/lookup');
  await popup.getByRole('button', { name: 'Thử lại' }).click();
  expect(((await (await answer).json()) as { balance: number }).balance).toBe(3);
  expect(sent.at(-1)!.requestId).toBe(sent.at(-2)!.requestId);
});

test('bấm ba lần ngay trên ô nhập vẫn tra; kéo ngang qua chỗ em gõ chữ thì không gửi', async ({ page, browser }) => {
  const { student, popup, sent } = await openLesson(page, browser);
  await student.evaluate(() => {
    document.querySelector('main')!.insertAdjacentHTML('afterbegin', '<p id="p1">Dogs are friendly.</p><div id="typed" contenteditable="true">my phone number</div><p id="p2">After the box.</p>');
    window.scrollTo(0, 0);
  });
  await student.locator('#p1').click({ clickCount: 3, position: { x: 20, y: 10 } });
  await expect(popup.getByText('[vi] Dogs are friendly.')).toBeVisible();
  expect(sent).toHaveLength(1);
  await student.keyboard.press('Escape');
  // Kéo từ giữa đoạn quá mép dưới một chút: điểm cuối rơi vào đầu ô nhập kế tiếp.
  await student.evaluate(() => {
    const from = document.querySelector('#p1')!.firstChild!;
    document.getSelection()!.setBaseAndExtent(from, 5, document.querySelector('#typed')!.firstChild!, 0);
  });
  await expect(popup.getByText('[vi] are friendly.')).toBeVisible();
  expect(sent).toHaveLength(2);
  // Đi qua nhiều ngôn ngữ bằng phím: chỉ ngôn ngữ cuối được tra.
  for (const lang of ['zh', 'ja', 'ko', 'fr']) await popup.getByLabel('Dịch sang').selectOption(lang);
  await expect(popup.getByText('[fr] are friendly.')).toBeVisible();
  expect(sent.map((body) => body.targetLanguage)).toEqual(['vi', 'vi', 'fr']);
  await student.keyboard.press('Escape');
  await student.evaluate(() => {
    const [from, to] = ['#p1', '#p2'].map((id) => document.querySelector(id)!.firstChild!);
    document.getSelection()!.setBaseAndExtent(from!, 0, to!, 5);
  });
  await student.waitForTimeout(700);
  await expect(popup).toBeHidden();
  expect(sent).toHaveLength(3);
});

test('không có ở bài kiểm tra và khi công tắc tắt', async ({ page, browser }) => {
  const { student, popup, sent } = await openLesson(page, browser, { kind: 'EXAM' });
  await select(student, 'beautiful');
  await student.waitForTimeout(600);
  await expect(popup).toBeHidden();
  setSetting('ai.lookup_enabled', 'false');
  await student.unrouteAll();
  await student.reload();
  await expect(student.getByText('Chọn', { exact: false }).or(student.getByRole('radio').first()).first()).toBeVisible();
  await student.waitForTimeout(500);
  await student.evaluate(() => document.getSelection()!.selectAllChildren(document.querySelector('main h2')!));
  await student.waitForTimeout(600);
  await expect(popup).toBeHidden();
  expect(sent).toHaveLength(0);
});

test('xem lại bài: tra được trong khung chi tiết, Esc chỉ đóng popup', async ({ page, browser }) => {
  const { student, popup, home, courseId } = await openLesson(page, browser);
  const lessonId = /lessons\/([0-9a-f-]{36})/.exec(student.url())![1];
  await student.getByRole('radio', { name: 'Blue' }).check();
  await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
  await expect(student.getByRole('button', { name: 'Hoàn thành bài học' })).toBeVisible();
  await student.goto(`${home}/courses/${courseId}/lessons/${lessonId}/review`);
  const phone = student.viewportSize()!.width < 700;
  if (phone) await student.locator('main button').first().click();
  await expect(student.getByText('She has a beautiful voice.')).toBeVisible();
  await select(student, 'beautiful', true);
  await expect(popup.getByText('/ˈbjuː.tɪ.fəl/ · Tính từ')).toBeVisible();
  await popup.getByLabel('Dịch sang').selectOption('fr');
  await expect(popup.getByLabel('Dịch sang')).toHaveValue('fr');
  await student.keyboard.press('Escape');
  await expect(popup).toBeHidden();
  await expect(student.getByText('She has a beautiful voice.')).toBeVisible();
});

/** Ghi lại những gì trang phát: `audio` là số giây của file, `voice` là chữ đọc bằng giọng của máy (`langs`: giọng máy đang có). */
async function spyOnSound(page: Page, langs: string[]) {
  await page.addInitScript((voices) => {
    const heard: string[] = [];
    Object.assign(window, { heard });
    const play = HTMLMediaElement.prototype.play;
    // Một bộ đếm cho mỗi thẻ: thẻ "mồi" được `play()` hai lần (khoảng lặng rồi audio thật), đếm theo lần `ended` chứ không theo lần gọi.
    const watched = new WeakSet<HTMLMediaElement>();
    HTMLMediaElement.prototype.play = function (this: HTMLMediaElement) {
      if (!watched.has(this)) {
        watched.add(this);
        this.addEventListener('ended', () => heard.push(`audio ${this.duration.toFixed(2)}`));
      }
      return play.call(this);
    };
    speechSynthesis.getVoices = () => voices.map((lang) => ({ lang }) as SpeechSynthesisVoice);
    speechSynthesis.speak = (utterance) => {
      heard.push(`voice ${utterance.lang} ${utterance.text}`);
      setTimeout(() => utterance.onend?.(new Event('end') as SpeechSynthesisEvent), 50);
    };
  }, langs);
}
const heard = (page: Page) => page.evaluate(() => (window as unknown as { heard: string[] }).heard.filter((item) => item !== 'audio 0.00'));

test('nút Nghe phát audio của server, bấm lại không gọi api; server lỗi thì giọng của máy, máy không có giọng thì báo', async ({ page, browser }) => {
  setSetting('ai.lookup_speech_daily_cap', '2');
  const { student, popup } = await openLesson(page, browser);
  await spyOnSound(student, []);
  const asked: unknown[] = [];
  student.on('request', (request) => {
    if (request.url().endsWith('/lookup/speak')) asked.push(request.postDataJSON());
  });
  await student.reload();
  await expect(student.getByTitle('Kim cương', { exact: false })).toBeVisible();
  const listen = popup.getByRole('button', { name: 'Nghe', exact: true });

  // Máy không có giọng nào: nút vẫn hiện vì đọc bằng server.
  await select(student, 'beautiful');
  for (const times of [1, 2]) {
    await listen.click();
    await expect.poll(() => heard(student)).toEqual(Array(times).fill('audio 0.10'));
    await expect(listen).toHaveAttribute('aria-pressed', 'false');
  }
  expect(asked).toEqual([{ text: 'beautiful', language: 'en' }]);

  // Bấm nghe, dừng, nghe lại khi audio chưa về: chỉ một lượt.
  await student.keyboard.press('Escape');
  await student.route('**/lookup/speak', async (route) => {
    await new Promise((resolve) => setTimeout(resolve, 800));
    await route.continue();
  });
  await select(student, 'voice');
  for (let i = 0; i < 3; i++) await listen.click();
  await expect.poll(() => heard(student)).toHaveLength(3);
  expect(asked).toHaveLength(2);
  await student.unroute('**/lookup/speak');

  // Hết trần: máy không có giọng tiếng Anh thì báo, có thì đọc bằng giọng đó.
  await student.keyboard.press('Escape');
  await select(student, 'Birds can fly.');
  await listen.click();
  await expect(popup.getByText('Chưa nghe được')).toBeVisible();
  await student.evaluate(() => (speechSynthesis.getVoices = () => [{ lang: 'en-US' } as SpeechSynthesisVoice]));
  await listen.click();
  await expect.poll(() => heard(student)).toContain('voice en-US Birds can fly.');
  await expect(popup.getByText('Chưa nghe được')).toBeHidden();
});
