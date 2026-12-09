import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { expect, test, type Frame, type Page } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { adminUrl, ownerOfNewCenter } from './helpers';
import { jrProject } from './jr';
import { studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

const { version } = JSON.parse(readFileSync(join(__dirname, '..', 'jr.lock.json'), 'utf8')) as { version: string };

type JrSprite = { xcoor: number; ycoor: number; homex: number; homey: number; setPos: (x: number, y: number) => void };
type JrWindow = { ScratchJr?: { stage?: { currentPage?: { sprites?: string }; moveElementBy: (sprite: JrSprite) => void }; getSprite: () => JrSprite; changed: boolean } };

/** Khung Sân khấu Bé đầu tiên trên trang (origin mờ: tìm theo đường dẫn `/jr/`). */
function jrFrame(page: Page): Frame {
  const frame = page.frames().find((f) => f.url().includes(`/jr/${version}/editor.html`));
  if (!frame) throw new Error('không thấy iframe Sân khấu Bé');
  return frame;
}

/** Đợi trình soạn dựng xong trang (nhân vật đã nạp); trả vị trí ngang của nhân vật đang chọn. */
async function spriteX(page: Page): Promise<number> {
  let x = Number.NaN;
  await expect.poll(async () => {
    x = await jrFrame(page).evaluate(() => {
      const jr = (window as unknown as JrWindow).ScratchJr;
      return jr?.stage?.currentPage?.sprites ? jr.getSprite().xcoor : Number.NaN;
    }).catch(() => Number.NaN);
    return Number.isNaN(x);
  }, { timeout: 90_000 }).toBe(false);
  return x;
}

test('giáo viên soạn bài Sân khấu Bé: đề, dự án mẫu soạn ngay trong Studio và mở lại được, tải file lên, tiêu chí; không dùng trong đề thi (J3)', async ({ page, isMobile }, testInfo) => {
  test.setTimeout(240_000);
  const show = async (tab: 'Bài tập' | 'Thuộc tính') => {
    if (isMobile) await page.getByRole('tab', { name: tab }).click();
  };
  const center = await ownerOfNewCenter(page);
  const origin = new URL(page.url()).origin;
  const post = async (path: string, data: unknown) => {
    const res = await page.request.post(`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
    expect(res.ok(), `${path}: ${res.status()}`).toBeTruthy();
    return res.json();
  };
  const course = await post('/courses', { title: 'Lập trình cho bé', subject: 'CODING' });
  const withModule = await post(`/courses/${course.id}/modules`, { title: 'Bài 1' });
  const withLesson = await post(`/courses/${course.id}/modules/${withModule.modules[0].id}/lessons`, { title: 'Mèo đi dạo', kind: 'STANDARD' });
  const lessonId = withLesson.modules[0].lessons[0].id;
  await page.goto(adminUrl(center.slug, `/courses/${course.id}/lessons/${lessonId}`));
  await show('Bài tập');

  // Loại mới có trong bảng Khối (môn Lập trình gợi ý sẵn); điền tên và đề là tự lưu.
  await page.getByRole('button', { name: 'Sân khấu Bé', exact: true }).click();
  await show('Thuộc tính');
  await expect(page.getByRole('heading', { name: 'Thuộc tính · Sân khấu Bé' })).toBeVisible();
  await page.getByLabel('Tên bài tập').fill('Mèo đi dạo');
  await page.getByLabel('Nội dung chữ').fill('Khi bấm cờ xanh, cho mèo đi sang phải.');
  await expect.poll(async () => (await (await page.request.get(`${origin}/api/admin/courses/${course.id}`)).json()).modules[0].lessons[0].activities.length).toBe(1);
  const editor = page.getByRole('region', { name: /^Thuộc tính · Sân khấu Bé/ });
  await expect(editor.getByText('Chưa có học sinh nào lưu dự án.')).toBeVisible();
  const picker = editor.getByLabel('Dự án mẫu');

  if (isMobile) {
    // Màn hẹp: không soạn được (như học sinh), vẫn tải file lên được.
    await expect(editor.getByRole('button', { name: 'Soạn dự án mẫu' })).toBeDisabled();
  } else {
    // Soạn từ trang trống: dời nhân vật mặc định rồi lưu làm dự án mẫu (tải lên thư viện và chọn ngay).
    await editor.getByRole('button', { name: 'Soạn dự án mẫu' }).click();
    const composer = page.getByRole('dialog', { name: 'Soạn dự án mẫu' });
    await expect(composer).toBeVisible();
    const start = await spriteX(page);
    // Như kéo nhân vật bằng tay: dời rồi đặt "nhà" mới (`Stage.moveElementBy`); trình soạn đưa nhân vật về nhà mỗi lần mở dự án.
    await jrFrame(page).evaluate(() => {
      const jr = (window as unknown as JrWindow).ScratchJr!;
      const sprite = jr.getSprite();
      sprite.setPos(sprite.xcoor + 48, sprite.ycoor);
      jr.stage!.moveElementBy(sprite);
      jr.changed = true;
    });
    await page.screenshot({ path: testInfo.outputPath('jr-studio-composer.png') });
    const uploaded = page.waitForResponse((res) => res.request().method() === 'POST' && res.url().endsWith('/api/admin/media/jr-projects') && res.ok());
    await composer.getByRole('button', { name: 'Lưu làm dự án mẫu' }).click();
    const media = await (await uploaded).json();
    await expect(composer).toBeHidden();
    await expect(picker).toHaveValue(media.id);
    // File đã lưu mang đúng chỗ mới của nhân vật (lấy từ khung bằng `jr-flush`, không đợi lần tự lưu 8 giây).
    const saved = JSON.parse((await (await page.request.get(`${origin}/api/admin/media/${media.id}/file`)).body()).toString('utf8')) as { project: Record<string, Record<string, { homex?: number }> & { sprites: string[] }> };
    const firstPage = saved.project[(saved.project as unknown as { currentPage: string }).currentPage];
    expect(firstPage[firstPage.sprites[0]].homex).toBe(start + 48);

    // Mở lại: trình soạn nạp đúng dự án mẫu vừa lưu (qua api tải file của thư viện), Huỷ không lưu gì.
    const fetched = page.waitForResponse((res) => res.url().endsWith(`/api/admin/media/${media.id}/file`) && res.ok());
    await editor.getByRole('button', { name: 'Sửa dự án mẫu' }).click();
    await fetched;
    await spriteX(page);
    await expect.poll(() => jrFrame(page).evaluate(() => (window as unknown as JrWindow).ScratchJr!.getSprite().xcoor).catch(() => Number.NaN), { timeout: 30_000 }).toBe(start + 48);
    // Không sửa gì: "Lưu" chỉ đóng hộp, không thêm bản trùng vào Thư viện.
    let uploads = 0;
    page.on('request', (request) => {
      if (request.method() === 'POST' && request.url().endsWith('/api/admin/media/jr-projects')) uploads += 1;
    });
    await page.getByRole('dialog', { name: 'Soạn dự án mẫu' }).getByRole('button', { name: 'Lưu làm dự án mẫu' }).click();
    await expect(page.getByRole('dialog', { name: 'Soạn dự án mẫu' })).toBeHidden();
    await expect(picker).toHaveValue(media.id);
    expect(uploads).toBe(0);
    expect(media.originalName).toMatch(/^du-an-mau-\d{8}-\d{4}\.json$/);
    // Huỷ cũng đóng hộp, giữ lựa chọn.
    await editor.getByRole('button', { name: 'Sửa dự án mẫu' }).click();
    await page.getByRole('dialog', { name: 'Soạn dự án mẫu' }).getByRole('button', { name: 'Huỷ' }).click();
    await expect(page.getByRole('dialog', { name: 'Soạn dự án mẫu' })).toBeHidden();
    await expect(picker).toHaveValue(media.id);
  }

  // Tải file "moov-jr v1" lên (ví dụ bài làm của một em tải về): api kiểm file, được chọn ngay.
  const uploaded = page.waitForResponse((res) => res.request().method() === 'POST' && res.url().endsWith('/api/admin/media/jr-projects') && res.ok());
  await editor.getByLabel('Tải file dự án lên').setInputFiles({ name: 'meo.json', mimeType: 'application/json', buffer: jrProject() });
  const file = await (await uploaded).json();
  await expect(picker).toHaveValue(file.id);
  // File không phải dự án: câu báo của api, không đổi lựa chọn.
  await editor.getByLabel('Tải file dự án lên').setInputFiles({ name: 'sai.json', mimeType: 'application/json', buffer: Buffer.from('{"v":2}') });
  await expect(editor.getByRole('alert')).toBeVisible();
  await expect(picker).toHaveValue(file.id);

  // Tiêu chí: số trang, khối Nhảy. Mỗi thay đổi tự lưu.
  const savedWith = (match: (rubric: { minSprites: number; minPages: number; requiredOpcodes: string[]; minBlocks: number }) => boolean) =>
    page.waitForResponse((res) => {
      if (res.request().method() !== 'PUT' || !res.ok() || !/\/api\/admin\/courses\/[^/]+\/activities\/[0-9a-f-]{36}$/.test(res.url())) return false;
      const rubric = res.request().postDataJSON()?.content?.rubric;
      return rubric !== undefined && match(rubric);
    });
  const savedPages = savedWith((r) => r.minPages === 2);
  await editor.getByLabel('Số trang tối thiểu').fill('2');
  await savedPages;
  const savedHop = savedWith((r) => r.requiredOpcodes.includes('hop'));
  await editor.getByRole('group', { name: 'Khối bắt buộc' }).getByLabel('Nhảy', { exact: true }).check();
  await savedHop;
  // Ngoài khoảng: báo ngay, không gửi.
  await editor.getByLabel('Số nhân vật tối thiểu').fill('9');
  await expect(page.getByText('Số nhân vật tối thiểu phải từ 0 đến 8.')).toBeVisible();
  await editor.getByLabel('Số nhân vật tối thiểu').fill('1');
  await page.screenshot({ path: testInfo.outputPath('jr-studio.png'), fullPage: true });

  // Dữ liệu ở api đúng hình dạng.
  const tree = await (await page.request.get(`${origin}/api/admin/courses/${course.id}`)).json();
  const id = tree.modules[0].lessons[0].activities[0].id;
  await expect.poll(async () => (await (await page.request.get(`${origin}/api/admin/courses/${course.id}/activities/${id}`)).json()).content.rubric.minSprites).toBe(1);
  const stored = await (await page.request.get(`${origin}/api/admin/courses/${course.id}/activities/${id}`)).json();
  expect(stored.type).toBe('BLOCK_JR');
  expect(stored.content.starterMediaId).toBe(file.id);
  expect(stored.content.rubric).toEqual({ minSprites: 1, minPages: 2, requiredOpcodes: ['onflag', 'forward', 'hop'], minBlocks: 2 });

  // Đề thi không nhận loại này.
  const exam = await post(`/courses/${course.id}/modules/${withModule.modules[0].id}/lessons`, { title: 'Đề thi thử', kind: 'EXAM', timeLimitMinutes: 30 });
  const examLesson = exam.modules[0].lessons.find((l: { kind: string }) => l.kind === 'EXAM').id;
  const refused = await page.request.post(`${origin}/api/admin/courses/${course.id}/lessons/${examLesson}/activities`, {
    headers: { Origin: origin },
    data: { type: 'BLOCK_JR', title: 'x', content: stored.content },
  });
  expect(refused.status()).toBe(400);
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});

test('giáo viên xem bài làm Sân khấu Bé của em ngay trong Studio, tải được file (J3)', async ({ page, browser, isMobile }) => {
  test.skip(isMobile, 'Cùng màn với máy tính; ca trên kiểm khổ điện thoại của Studio');
  test.setTimeout(180_000);
  const made = await studentWithCourse(page, browser, 0, false, false, false, false, false, false, false, null, 0, false, false, true);
  const origin = new URL(page.url()).origin;
  const course = await (await page.request.get(`${origin}/api/admin/courses/${made.courseId}`)).json();
  const lesson = course.modules[0].lessons[0];
  const activityId = lesson.activities[0].id as string;
  const homeOrigin = new URL(made.home).origin;
  const put = await made.student.request.put(`${homeOrigin}/api/student/courses/${made.courseId}/activities/${activityId}/jr/project`, {
    headers: { Origin: homeOrigin, 'Content-Type': 'application/octet-stream', 'X-Project-Version': '0' },
    data: jrProject(),
  });
  expect(put.ok(), `${put.status()} ${await put.text()}`).toBeTruthy();

  await page.goto(adminUrl(made.center.slug, `/courses/${made.courseId}/lessons/${lesson.id}`));
  await page.getByRole('button', { name: /Mèo đi dạo/ }).first().click();
  const works = page.getByRole('region', { name: 'Bài làm của học sinh' });
  await expect(works.getByText('3 khối · 1 nhân vật · 1 trang')).toBeVisible();
  await expect(works.getByRole('link', { name: 'Tải file' })).toHaveAttribute('href', new RegExp(`/api/admin/jr-projects/${activityId}/students/[0-9a-f-]{36}/project\\.json$`));

  // Xem: chơi dự án của em trong khung chỉ xem (không sửa được).
  await works.getByRole('button', { name: /^Xem bài của / }).click();
  await expect.poll(async () => Promise.resolve().then(() => jrFrame(page)).then((frame) => frame.evaluate(() => {
    const jr = (window as unknown as { ScratchJr?: { stage?: { currentPage?: { sprites?: string } }; isEditable?: () => boolean } }).ScratchJr;
    const sprites = jr?.stage?.currentPage?.sprites;
    return sprites ? `${sprites.includes('Mèo 1')}:${jr?.isEditable?.()}` : '';
  })).catch(() => ''), { timeout: 90_000 }).toBe('true:false');
  await works.getByRole('button', { name: /^Ẩn bài của / }).click();
  expect(page.frames().some((f) => f.url().includes('/jr/'))).toBe(false);
});
