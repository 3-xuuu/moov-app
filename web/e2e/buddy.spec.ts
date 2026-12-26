import { crc32, deflateSync } from 'node:zlib';
import { expect, test, type Page, type Locator } from '@playwright/test';
import { grantAiCredit, includeBuddy, resetRateLimits, setSetting, settingValue } from './devDb';
import { skipIntro, studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

/** Zip không nén (đủ cho `.aia`): mỗi mục là một "local file header" rồi thư mục trung tâm. */
function zip(entries: Record<string, string>): Buffer {
  const locals: Buffer[] = [];
  const centrals: Buffer[] = [];
  let offset = 0;
  for (const [name, text] of Object.entries(entries)) {
    const nameBytes = Buffer.from(name, 'utf8');
    const data = Buffer.from(text, 'utf8');
    const crc = crc32(data);
    const local = Buffer.alloc(30);
    local.writeUInt32LE(0x04034b50, 0);
    local.writeUInt16LE(20, 4);
    local.writeUInt16LE(0x0800, 6); // tên file UTF-8
    local.writeUInt32LE(crc, 14);
    local.writeUInt32LE(data.length, 18);
    local.writeUInt32LE(data.length, 22);
    local.writeUInt16LE(nameBytes.length, 26);
    const central = Buffer.alloc(46);
    central.writeUInt32LE(0x02014b50, 0);
    central.writeUInt16LE(20, 4);
    central.writeUInt16LE(20, 6);
    central.writeUInt16LE(0x0800, 8);
    central.writeUInt32LE(crc, 16);
    central.writeUInt32LE(data.length, 20);
    central.writeUInt32LE(data.length, 24);
    central.writeUInt16LE(nameBytes.length, 28);
    central.writeUInt32LE(offset, 42);
    locals.push(local, nameBytes, data);
    centrals.push(central, nameBytes);
    offset += local.length + nameBytes.length + data.length;
  }
  const directory = Buffer.concat(centrals);
  const end = Buffer.alloc(22);
  end.writeUInt32LE(0x06054b50, 0);
  end.writeUInt16LE(Object.keys(entries).length, 8);
  end.writeUInt16LE(Object.keys(entries).length, 10);
  end.writeUInt32LE(directory.length, 12);
  end.writeUInt32LE(offset, 16);
  return Buffer.concat([...locals, directory, end]);
}

/** App Inventor tối thiểu: một nút có sự kiện bấm, như file em xuất từ appinventor.mit.edu. */
const AIA = zip({
  'youngandroidproject/project.properties': 'name=BiMat\n',
  'src/appinventor/ai_em/BiMat/Screen1.scm': '#|\n$JSON\n{"authURL":["ai2.appinventor.mit.edu"],"YaVersion":"208","Source":"Form","Properties":{"$Name":"Screen1","$Type":"Form","$Version":"27","Title":"Bi mat","$Components":[{"$Name":"NutCuaEm","$Type":"Button","$Version":"6","Text":"Bam"}]}}\n|#',
  'src/appinventor/ai_em/BiMat/Screen1.bky': '<xml xmlns="http://www.w3.org/1999/xhtml"><block type="component_event" id="a" x="10" y="10"><mutation component_type="Button" is_generic="false" instance_name="NutCuaEm" event_name="Click"></mutation><field name="COMPONENT_SELECTOR">NutCuaEm</field></block></xml>',
});

/** PNG thật 48x32 (nền xanh có sọc), dựng bằng zlib: đủ lớn để api nhận là ảnh chụp. */
function png(): Buffer {
  const width = 48;
  const height = 32;
  const raw = Buffer.alloc((width * 3 + 1) * height);
  for (let y = 0; y < height; y++) {
    const row = y * (width * 3 + 1);
    for (let x = 0; x < width; x++) {
      const stripe = (x + y) % 8 < 4;
      raw[row + 1 + x * 3] = stripe ? 40 : 220;
      raw[row + 2 + x * 3] = stripe ? 120 : 230;
      raw[row + 3 + x * 3] = 200;
    }
  }
  const chunk = (type: string, data: Buffer) => {
    const body = Buffer.concat([Buffer.from(type, 'ascii'), data]);
    const length = Buffer.alloc(4);
    length.writeUInt32BE(data.length, 0);
    const check = Buffer.alloc(4);
    check.writeUInt32BE(crc32(body), 0);
    return Buffer.concat([length, body, check]);
  };
  const header = Buffer.alloc(13);
  header.writeUInt32BE(width, 0);
  header.writeUInt32BE(height, 4);
  header[8] = 8; // 8 bit
  header[9] = 2; // RGB
  return Buffer.concat([Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]), chunk('IHDR', header), chunk('IDAT', deflateSync(raw)), chunk('IEND', Buffer.alloc(0))]);
}

/** Bật AI và Buddy cho lần chạy, trả lại như cũ sau đó (dev DB dùng chung với các spec khác). */
async function withBuddy(run: () => Promise<void>) {
  const saved = { ai: settingValue('ai.enabled'), buddy: settingValue('ai.buddy_enabled'), cooldown: settingValue('ai.cooldown_seconds'), daily: settingValue('ai.free_daily') };
  setSetting('ai.enabled', 'true');
  setSetting('ai.buddy_enabled', 'true');
  setSetting('ai.cooldown_seconds', '0');
  try {
    await run();
  } finally {
    setSetting('ai.enabled', saved.ai);
    setSetting('ai.buddy_enabled', saved.buddy);
    setSetting('ai.cooldown_seconds', saved.cooldown);
    setSetting('ai.free_daily', saved.daily);
  }
}

/** Dòng "Còn n lượt" dưới nút gửi. */
const turnsLeft = (sheet: Locator, n: number) => sheet.getByRole('status').filter({ hasText: `Còn ${n} lượt` });
const ASK = { name: 'Hỏi Buddy', exact: true } as const;

async function openApp(student: Page, home: string) {
  // Màn giới thiệu khoá (truyện mở đầu) che bản đồ ở lần mở đầu tiên.
  const intro = student.getByRole('dialog', { name: 'Truyện mở đầu của khoá học' });
  await student.addLocatorHandler(intro, () => intro.getByRole('button', { name: 'Bỏ qua' }).click());
  await student.goto(`${home}/map`);
  await skipIntro(student);
  await student.getByRole('link', { name: 'Bắt đầu học' }).click();
  await expect(student.getByRole('tab', { name: 'Thiết kế' })).toBeVisible({ timeout: 30_000 });
}

test('Hỏi Buddy: còn lượt thì không ghi giá, câu trả lời hiện trong tờ hỏi đáp (K12)', async ({ page, browser }, testInfo) => {
  test.setTimeout(180_000);
  await withBuddy(async () => {
    const { center, student, home } = await studentWithCourse(page, browser, 0, false, false, false, false, false, false, true);
    grantAiCredit(center.slug, 10);
    await openApp(student, home);

    await student.getByRole('button', { name: 'Hỏi Buddy' }).click();
    const sheet = student.getByRole('dialog', { name: 'Hỏi Buddy' });
    await expect(turnsLeft(sheet, 10)).toBeVisible();
    // Xưởng App nhận file .aia, chưa bật ảnh chụp: file sai loại bị báo ngay, không gửi gì.
    await sheet.getByLabel(/Chọn file \.aia/).setInputFiles({ name: 'nhap.txt', mimeType: 'text/plain', buffer: Buffer.from('xin chào') });
    await expect(sheet.getByRole('alert')).toContainText('file .aia');

    // Câu hỏi có số điện thoại bị api từ chối, không tốn gì.
    await sheet.getByLabel('Câu hỏi của em').fill('Gọi em số 0912 345 678 nhé');
    await sheet.getByRole('button', ASK).click();
    await expect(sheet.getByRole('alert')).toHaveText(/đừng ghi số điện thoại, email hay đường link/);
    await expect(sheet.getByRole('alert')).toHaveCount(1);
    await expect(turnsLeft(sheet, 10)).toBeVisible();

    await sheet.getByLabel('Câu hỏi của em').fill('Làm sao cho nút đổi chữ?');
    await sheet.getByRole('button', ASK).click();
    await expect(sheet.getByText('Buddy trả lời')).toBeVisible();
    await expect(sheet.getByText('Làm sao cho nút đổi chữ?')).toBeVisible();
    await expect(turnsLeft(sheet, 9)).toBeVisible();
    await expect(sheet.getByText(/Kim cương/)).toHaveCount(0);
    await expect(sheet.getByLabel('Câu hỏi của em')).toHaveValue('');
    await student.screenshot({ path: `${testInfo.outputPath('buddy-sheet')}.png` });
    expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  });
});

test('Hỏi Buddy: khoá từng kèm AI Buddy, hết lượt thì hỏi rồi vẫn dùng Kim cương (K12)', async ({ page, browser }) => {
  test.setTimeout(180_000);
  await withBuddy(async () => {
    const { center, student, home } = await studentWithCourse(page, browser, 0, false, false, false, false, false, false, true);
    grantAiCredit(center.slug, 10);
    includeBuddy(center.slug, 3);
    setSetting('ai.free_daily', '0');
    await openApp(student, home);

    await student.getByRole('button', { name: 'Hỏi Buddy' }).click();
    const sheet = student.getByRole('dialog', { name: 'Hỏi Buddy' });
    await sheet.getByLabel('Câu hỏi của em').fill('Em nên thêm khối nào?');
    await sheet.getByRole('button', { name: 'Hỏi Buddy · 2 Kim cương' }).click();
    // Hộp hỏi nằm trên tờ hỏi đáp.
    await student.getByRole('dialog', { name: 'Hôm nay em đã dùng hết lượt miễn phí' }).getByRole('button', { name: 'Dùng Kim cương' }).click();
    await expect(sheet.getByText('Buddy trả lời')).toBeVisible();
    await expect(sheet.getByText('Đã dùng 2 Kim cương, còn 8')).toBeVisible();
    // Esc đóng tờ, mở lại vẫn còn lượt hỏi đáp trong lần làm bài này.
    await student.keyboard.press('Escape');
    await expect(sheet).toBeHidden();
    await student.getByRole('button', { name: 'Hỏi Buddy' }).click();
    await expect(student.getByRole('dialog', { name: 'Hỏi Buddy' }).getByText('Em nên thêm khối nào?')).toBeVisible();
  });
});

test('Hỏi Buddy: ẩn khi nền tảng chưa bật Buddy (K12)', async ({ page, browser }) => {
  test.setTimeout(180_000);
  const saved = { ai: settingValue('ai.enabled'), buddy: settingValue('ai.buddy_enabled') };
  setSetting('ai.enabled', 'true');
  setSetting('ai.buddy_enabled', 'false');
  try {
    const { student, home } = await studentWithCourse(page, browser, 0, false, false, false, false, false, false, true);
    await openApp(student, home);
    await expect(student.getByRole('button', { name: 'Hỏi Buddy' })).toHaveCount(0);
  } finally {
    setSetting('ai.enabled', saved.ai);
    setSetting('ai.buddy_enabled', saved.buddy);
  }
});

test('Hỏi Buddy: gửi file .aia hợp lệ làm ngoài app, Buddy trả lời và file không còn đính kèm (K12)', async ({ page, browser }) => {
  test.setTimeout(180_000);
  await withBuddy(async () => {
    const { center, student, home } = await studentWithCourse(page, browser, 0, false, false, false, false, false, false, true);
    grantAiCredit(center.slug, 10);
    await openApp(student, home);

    await student.getByRole('button', { name: 'Hỏi Buddy' }).click();
    const sheet = student.getByRole('dialog', { name: 'Hỏi Buddy' });
    await sheet.getByLabel(/Chọn file \.aia/).setInputFiles({ name: 'bimat.aia', mimeType: 'application/octet-stream', buffer: AIA });
    await expect(sheet.getByText('bimat.aia')).toBeVisible();
    await sheet.getByLabel('Câu hỏi của em').fill('Sao bấm nút mà không thấy gì?');
    await sheet.getByRole('button', ASK).click();
    await expect(sheet.getByText('Buddy trả lời')).toBeVisible();
    await expect(turnsLeft(sheet, 9)).toBeVisible();
    // Gửi xong thì bỏ file đính kèm: câu hỏi sau không tự gửi lại file cũ.
    await expect(sheet.getByText('bimat.aia')).toHaveCount(0);
  });
});

test('Hỏi Buddy: ảnh chụp màn hình tính 3 lượt, có nhắc không chụp mặt, và chỉ hiện khi nền tảng bật (K12)', async ({ page, browser }) => {
  test.setTimeout(180_000);
  const image = settingValue('ai.buddy_image_enabled');
  setSetting('ai.buddy_image_enabled', 'true');
  try {
    await withBuddy(async () => {
      const { center, student, home } = await studentWithCourse(page, browser, 0, false, false, false, false, false, false, true);
      grantAiCredit(center.slug, 10);
      await openApp(student, home);

      await student.getByRole('button', { name: 'Hỏi Buddy' }).click();
      const sheet = student.getByRole('dialog', { name: 'Hỏi Buddy' });
      await sheet.getByLabel(/Chọn file \.aia hoặc ảnh chụp/).setInputFiles({ name: 'man-hinh.png', mimeType: 'image/png', buffer: png() });
      await expect(sheet.getByText('Ảnh chụp tính 3 lượt. Em đừng chụp mặt hay tên mình nhé.')).toBeVisible();
      await sheet.getByLabel('Câu hỏi của em').fill('Màn hình của em sao rồi?');
      await sheet.getByRole('button', ASK).click();
      await expect(sheet.getByText('Buddy trả lời')).toBeVisible();
      await expect(sheet.getByText('Buddy đã xem ảnh.')).toBeVisible();
      await expect(turnsLeft(sheet, 7)).toBeVisible();
    });
  } finally {
    setSetting('ai.buddy_image_enabled', image);
  }
});
