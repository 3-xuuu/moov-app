import { expect, test, type Page } from '@playwright/test';
import { resetRateLimits } from './devDb';
import { skipIntro, studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

const putProject = (student: Page, home: string, ids: { course: string; activity: string }, version: number, design: unknown, blocks: unknown) =>
  student.request.put(`${home}/api/student/courses/${ids.course}/activities/${ids.activity}/project`, { headers: { Origin: home }, data: { version, design, blocks } });

/** Id bài Xưởng App lấy từ cây khoá của chủ trung tâm (phiên quản trị ở `page`). */
async function ids(owner: Page, courseId: string): Promise<{ course: string; activity: string }> {
  const origin = new URL(owner.url()).origin;
  const tree = await (await owner.request.get(`${origin}/api/admin/courses/${courseId}`)).json();
  return { course: courseId, activity: tree.modules[0].lessons[0].activities[0].id as string };
}

async function openApp(student: Page, home: string) {
  await student.goto(`${home}/map`);
  await skipIntro(student);
  await student.getByRole('link', { name: 'Bắt đầu học' }).click();
  await expect(student.getByRole('tab', { name: 'Thiết kế' })).toBeVisible({ timeout: 30_000 });
}

test('bộ chạy: hẹn giờ và biến chạy theo khối, vòng lặp vô hạn bị dừng với lời báo dễ hiểu (B28, U20)', async ({ page, browser }) => {
  test.setTimeout(180_000);
  const { student, home, courseId } = await studentWithCourse(page, browser, 0, false, false, false, false, false, false, true);
  const target = await ids(page, courseId);
  const design = {
    components: [
      { id: 'Label1', type: 'Label', parent: null, props: { Text: '-' } },
      { id: 'Button1', type: 'Button', parent: null, props: { Text: 'Kẹt' } },
      { id: 'Timer1', type: 'Timer', parent: null, props: { Interval: 200, Enabled: true } },
      { id: 'Guess', type: 'TextBox', parent: null, props: { Hint: 'Số' } },
      { id: 'Verdict', type: 'Label', parent: null, props: { Text: '?' } },
    ],
  };
  const count = { type: 'get_var', name: 'dem' };
  const blocks = [
    { type: 'declare', name: 'dem', value: { type: 'num', value: 0 } },
    {
      type: 'event',
      component: 'Timer1',
      event: 'Tick',
      body: [
        { type: 'set_var', name: 'dem', value: { type: 'math', op: '+', a: count, b: { type: 'num', value: 1 } } },
        { type: 'set_prop', component: 'Label1', prop: 'Text', value: { type: 'join', parts: [{ type: 'text', value: 'n=' }, count] } },
      ],
    },
    // Chữ em gõ ("100") so với số 50 phải so như số (không theo từ điển: "100" < "50" theo chữ).
    {
      type: 'event',
      component: 'Guess',
      event: 'TextChanged',
      body: [
        {
          type: 'if',
          cond: { type: 'compare', op: '>', a: { type: 'get_prop', component: 'Guess', prop: 'Text' }, b: { type: 'num', value: 50 } },
          then: [{ type: 'set_prop', component: 'Verdict', prop: 'Text', value: { type: 'text', value: 'lớn' } }],
          else: [{ type: 'set_prop', component: 'Verdict', prop: 'Text', value: { type: 'text', value: 'nhỏ' } }],
        },
      ],
    },
    { type: 'event', component: 'Button1', event: 'Click', body: [{ type: 'while', cond: { type: 'bool', value: true }, body: [] }] },
  ];
  expect((await putProject(student, home, target, 0, design, blocks)).ok()).toBeTruthy();
  await openApp(student, home);
  await student.getByRole('tab', { name: 'Chạy' }).click();
  // Hẹn giờ tăng biến mỗi 200 ms.
  await expect(student.getByText(/^n=[3-9]$/)).toBeVisible({ timeout: 15_000 });
  await student.getByPlaceholder('Số').fill('100');
  await expect(student.getByText('lớn', { exact: true })).toBeVisible();
  await student.getByPlaceholder('Số').fill('7');
  await expect(student.getByText('nhỏ', { exact: true })).toBeVisible();
  // Vòng lặp vô hạn: dừng ở trần số bước, báo lỗi, trang vẫn dùng được.
  await student.getByRole('group', { name: 'Màn hình Screen1' }).getByRole('button', { name: 'Kẹt' }).click();
  await expect(student.getByRole('alert').filter({ hasText: 'quá nhiều bước' })).toBeVisible();
  await expect(student.getByRole('button', { name: 'Chạy lại' })).toBeVisible();
  // Dự án sai luật bị api từ chối (khối gọi mạng không tồn tại), không lưu.
  const bad = await putProject(student, home, target, 1, design, [{ type: 'event', component: 'Button1', event: 'Click', body: [{ type: 'http_get', url: 'https://x' }] }]);
  expect(bad.status()).toBe(400);
});

test('chạy thử trên máy thứ hai: mã MV-XXXX, nhận dự án và bản mới qua SSE; hai tab cùng sửa thì báo (B28, U20)', async ({ page, browser }, testInfo) => {
  test.setTimeout(180_000);
  const { student, home } = await studentWithCourse(page, browser, 0, false, false, false, false, false, false, true);
  await openApp(student, home);
  // Trình lập trình toàn màn hình (15/12) xếp hai nút này vào mục thu gọn cuối màn.
  await student.getByText('Chạy trên điện thoại & xuất bản').click();
  await student.getByRole('button', { name: 'Chạy trên điện thoại' }).click();
  const codeText = await student.getByText(/MV-[A-Z0-9]{4}/).first().innerText();
  const code = /MV-[A-Z0-9]{4}/.exec(codeText)![0];

  // Máy thứ hai: cùng tài khoản (cùng context), nhập mã.
  const second = await student.context().newPage();
  await second.goto(`${home}/app-preview`);
  await second.getByLabel('Mã chạy thử').fill('MV-ZZZZ');
  await second.getByRole('button', { name: 'Kết nối' }).click();
  await expect(second.getByText('Mã không đúng hoặc đã hết hạn.')).toBeVisible({ timeout: 15_000 });
  await second.getByLabel('Mã chạy thử').fill(code);
  await second.getByRole('button', { name: 'Kết nối' }).click();
  await expect(second.getByText(/Đang chạy bản mới nhất/)).toBeVisible({ timeout: 15_000 });
  await expect(second.getByRole('group', { name: 'Màn hình Screen1' }).getByRole('button', { name: 'Bấm vào đây' })).toBeVisible();
  await second.getByRole('group', { name: 'Màn hình Screen1' }).getByRole('button', { name: 'Bấm vào đây' }).click();
  await expect(second.getByText('Đã bấm!')).toBeVisible();
  await second.screenshot({ path: `${testInfo.outputPath('app-preview')}.png` });

  // Em sửa chữ của nút ở máy thứ nhất: máy thứ hai tự nhận bản mới.
  await student.getByRole('button', { name: 'Button1 Nút' }).click();
  await student.getByLabel('Chữ').fill('Bản mới');
  await expect(second.getByRole('group', { name: 'Màn hình Screen1' }).getByRole('button', { name: 'Bản mới' })).toBeVisible({ timeout: 15_000 });

  // Tab thứ ba của cùng em sửa dự án: tab thứ nhất (còn giữ version cũ) lưu thì báo, không ghi đè.
  await expect(student.getByText('Đã lưu', { exact: true })).toBeVisible({ timeout: 15_000 });
  const third = await student.context().newPage();
  await openApp(third, home);
  const saved = third.waitForResponse((res) => res.request().method() === 'PUT' && res.ok());
  await third.getByRole('button', { name: 'Button1 Nút' }).click();
  await third.getByLabel('Chữ').fill('Tab ba');
  await saved;
  await student.getByLabel('Chữ').fill('Tab một');
  await expect(student.getByText('Dự án đã được lưu ở nơi khác')).toBeVisible({ timeout: 15_000 });
  await student.getByRole('button', { name: 'Tải bản mới nhất' }).click();
  await expect(student.getByRole('button', { name: 'Tab ba' })).toBeVisible();
  expect(await student.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});
