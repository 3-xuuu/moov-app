import { expect, test, type Browser, type BrowserContext, type Locator, type Page, type Route } from '@playwright/test';
import { availableCodes, grantCredits, latestOtp, lockStudent, mustChangePassword, resetRateLimits, setSetting, settingValue, waitingOnLock } from './devDb';
import { ownerOfNewCenter, unique } from './helpers';
import { studentWithCourse } from './studentFlow';

/** Đăng nhập cho bé không có email (Nhóm 19, `docs/MOOV_APP_NHOM_19_DANG_NHAP_CHO_BE.md`). Cỡ màn theo project: điện thoại, và chạy lại ở máy tính. */
test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

const PASSWORD = '482913';

/** Tên chỉ toàn chữ sau tiền tố: không bao giờ dính luật "không chứa số điện thoại". */
const username = () => `be${Array.from({ length: 10 }, () => String.fromCharCode(97 + Math.floor(Math.random() * 26))).join('')}`;

/** Trung tâm mới, một khoá một câu trắc nghiệm đã xuất bản, và `count` mã chưa dùng. `addCourse` thêm một khoá như thế và trả về mã của nó. */
async function centerWithCodes(page: Page, count: number) {
  const center = await ownerOfNewCenter(page);
  grantCredits(center.slug, 10);
  const origin = new URL(page.url()).origin;
  const post = async (path: string, data: unknown) => {
    const res = await page.request.post(`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
    expect(res.ok(), `${path}: ${res.status()} ${await res.text()}`).toBeTruthy();
    return res.json();
  };
  const addCourse = async (title: string, quantity: number) => {
    const before = new Set(availableCodes(center.slug));
    const course = await post('/courses', { title });
    let tree = await post(`/courses/${course.id}/modules`, { title: 'Unit 1' });
    tree = await post(`/courses/${course.id}/modules/${tree.modules[0].id}/lessons`, { title: 'Colours', kind: 'STANDARD' });
    await post(`/courses/${course.id}/lessons/${tree.modules[0].lessons[0].id}/activities`, {
      type: 'MCQ',
      title: 'Sky colour',
      content: { prompt: [{ type: 'TEXT', markdown: 'What colour is the sky?' }], options: [{ id: 'a', text: 'Blue', correct: true }, { id: 'b', text: 'Green' }] },
    });
    await post(`/courses/${course.id}/publish`, {});
    await post('/code-batches', { courseId: course.id, quantity, durationMonths: 6, validityFrom: 'ACTIVATION', requestId: crypto.randomUUID() });
    return availableCodes(center.slug).filter((code) => !before.has(code));
  };
  const codes = await addCourse('Cambridge Movers', count);
  return { center, origin, home: `http://${center.slug}.app.localhost:3000`, codes, addCourse };
}

/** Giữ câu trả lời thật của lần gọi `path` kế tiếp (api đã làm xong) tới khi gọi hàm trả về. */
async function hold(page: Page, path: string): Promise<() => void> {
  let release!: () => void;
  const released = new Promise<void>((resolve) => (release = resolve));
  await page.route(
    `**${path}`,
    async (route) => {
      const response = await route.fetch();
      await released;
      await route.fulfill({ response });
    },
    { times: 1 },
  );
  return release;
}

/** Mở ô đang bị khoá bằng tay rồi gõ số khác, như thể form không khoá: thứ đã gửi đi không được đổi theo. */
async function forceType(page: Page, field: Locator, value: string) {
  await expect(field).toBeDisabled();
  await page.locator('form fieldset').evaluate((fieldset: HTMLFieldSetElement) => (fieldset.disabled = false));
  await field.fill(value);
}

/** Giáo viên đặt lại mật khẩu, trả mật khẩu tạm. */
async function teacherReset(page: Page, origin: string, studentId: string): Promise<string> {
  const res = await page.request.post(`${origin}/api/admin/students/${studentId}/login/reset`, { headers: { Origin: origin } });
  expect(res.ok(), `reset: ${res.status()}`).toBeTruthy();
  return ((await res.json()) as { password: string }).password;
}

/** Khối báo lỗi của app (Next có sẵn một vùng `role="alert"` rỗng để đọc tên trang: không tính). */
const errorBox = (page: Page) => page.locator('[role="alert"]:not(#__next-route-announcer__)');

/** Máy (trình duyệt) khác: cookie và localStorage riêng. */
async function newDevice(browser: Browser): Promise<Page> {
  // Cỡ màn và thiết bị lấy từ project đang chạy.
  const context = await browser.newContext();
  return context.newPage();
}

async function openSignUp(page: Page, home: string, code: string) {
  await page.goto(`${home}/activate?code=${code}`);
  await page.getByRole('button', { name: 'Em chưa có tài khoản' }).click();
  await expect(page.getByRole('heading', { name: 'Tạo tài khoản' })).toBeVisible();
}

async function fillSignUp(page: Page, name: string, password = PASSWORD) {
  await page.getByLabel('Tên đăng nhập').fill(name);
  await page.getByLabel('Mật khẩu (6 số)', { exact: true }).fill(password);
  await page.getByLabel(/Tôi đồng ý/).check();
  await page.getByRole('button', { name: 'Tạo tài khoản', exact: true }).click();
}

/** Tạo tài khoản bằng mã rồi qua màn chép lại, dừng ở màn mở khoá. */
async function signUp(page: Page, home: string, code: string, name = username()) {
  await openSignUp(page, home, code);
  await fillSignUp(page, name);
  await expect(page.getByRole('heading', { name: 'Tài khoản của em' })).toBeVisible();
  await page.getByRole('button', { name: 'Em chép xong rồi' }).click();
  await expect(page.getByRole('heading', { name: 'Mở khoá thành công!' })).toBeVisible();
  return name;
}

async function kidSignIn(page: Page, home: string, name: string, password: string) {
  await page.goto(`${home}/`);
  await page.getByRole('button', { name: 'Bé', exact: true }).click();
  await page.getByLabel('Tên đăng nhập').fill(name);
  await page.getByLabel('Mật khẩu (6 số)', { exact: true }).fill(password);
  await page.getByRole('button', { name: 'Đăng nhập', exact: true }).click();
}

async function me(page: Page, home: string) {
  const res = await page.request.get(`${home}/api/student/auth/me`);
  return res.ok() ? ((await res.json()) as { student: { id: string; username: string | null; mustChangePassword: boolean; hasParentEmail: boolean } }) : null;
}

async function signOut(page: Page, home: string) {
  await page.goto(`${home}/me`);
  await page.getByRole('button', { name: 'Đăng xuất' }).click();
  await expect(page.getByRole('button', { name: 'Bố mẹ', exact: true })).toBeVisible();
}

test('bé tạo tài khoản bằng mã thẻ, đăng nhập lại ở máy khác; tên đã có người dùng thì gợi ý tên khác', async ({ page, browser }) => {
  test.setTimeout(150_000);
  const { center, home, codes } = await centerWithCodes(page, 2);
  const [first, second] = codes;

  const kid = await newDevice(browser);
  // Bé cầm thẻ lần đầu thấy ngay nút tạo tài khoản ở máy nhỏ, không phải cuộn; có mã hay không có mã trên link.
  const usual = kid.viewportSize()!;
  await kid.setViewportSize({ width: 360, height: 740 });
  for (const path of [`/activate?code=${first}`, '/activate']) {
    await kid.goto(`${home}${path}`);
    const create = kid.getByRole('button', { name: 'Em chưa có tài khoản' });
    await expect(create, path).toBeInViewport({ ratio: 1 });
    const form = await kid.getByRole('button', { name: 'Bé', exact: true }).boundingBox();
    expect((await create.boundingBox())!.y, path).toBeLessThan(form!.y);
  }
  await kid.setViewportSize(usual);
  await openSignUp(kid, home, first);
  // Tên gợi ý sẵn là một từ không dấu và 4 số; bấm đổi ra tên khác.
  const field = kid.getByLabel('Tên đăng nhập');
  await expect(field).toHaveValue(/^[a-z]+\d{4}$/);
  const suggested = await field.inputValue();
  await kid.getByRole('button', { name: 'Đổi tên khác' }).click();
  await expect(field).not.toHaveValue(suggested);
  // Mật khẩu dễ đoán bị từ chối, mã chưa bị dùng.
  const name = username();
  await fillSignUp(kid, name, '123456');
  await expect(kid.getByRole('alert').filter({ hasText: 'Số này dễ đoán quá' })).toBeVisible();
  expect(availableCodes(center.slug)).toContain(first);
  await kid.getByLabel('Mật khẩu (6 số)', { exact: true }).fill(PASSWORD);
  await kid.getByRole('button', { name: 'Tạo tài khoản', exact: true }).click();
  // Tên và mật khẩu hiện một lần để chép lại.
  await expect(kid.getByRole('heading', { name: 'Tài khoản của em' })).toBeVisible();
  await expect(kid.getByRole('definition').filter({ hasText: name })).toBeVisible();
  await expect(kid.getByRole('definition').filter({ hasText: PASSWORD })).toBeVisible();
  await kid.getByRole('button', { name: 'Em chép xong rồi' }).click();
  await expect(kid.getByRole('heading', { name: 'Mở khoá thành công!' })).toBeVisible();
  expect(availableCodes(center.slug)).not.toContain(first);
  // Mật khẩu và tên không nằm trên URL hay trong máy.
  const stored = await kid.evaluate(() => JSON.stringify({ ...localStorage, ...sessionStorage }));
  expect(stored).not.toContain(PASSWORD);
  expect(stored).not.toContain(name);
  expect(kid.url()).not.toContain(PASSWORD);
  // "Nhập mã khác" không điền lại mã vừa dùng.
  await kid.getByRole('button', { name: 'Nhập mã khác' }).click();
  await expect(kid.getByLabel('Mã kích hoạt')).toHaveValue('');

  // Máy khác: mở sẵn "Bố mẹ"; chọn "Bé" thì lần sau mở sẵn "Bé" (tên thì không nhớ).
  const other = await newDevice(browser);
  await other.goto(`${home}/`);
  await expect(other.getByRole('button', { name: 'Bố mẹ', exact: true })).toHaveAttribute('aria-pressed', 'true');
  await kidSignIn(other, home, ` ${name.toUpperCase()} `, PASSWORD);
  await expect(other.getByRole('button', { name: 'Đăng nhập', exact: true })).toHaveCount(0);
  expect((await me(other, home))?.student.username).toBe(name);
  await signOut(other, home);
  await other.reload();
  await expect(other.getByRole('button', { name: 'Bé', exact: true })).toHaveAttribute('aria-pressed', 'true');
  await expect(other.getByLabel('Tên đăng nhập')).toHaveValue('');

  // Bé thứ hai chọn trúng tên đó: báo đã có người, giữ nguyên những gì đã nhập, bấm tên gợi ý là xong.
  const sibling = await newDevice(browser);
  await openSignUp(sibling, home, second);
  await fillSignUp(sibling, name);
  const taken = sibling.getByRole('alert').filter({ hasText: 'Tên này có người dùng rồi' });
  await expect(taken).toBeVisible();
  await expect(sibling.getByLabel('Mật khẩu (6 số)', { exact: true })).toHaveValue(PASSWORD);
  await expect(sibling.getByLabel(/Tôi đồng ý/)).toBeChecked();
  expect(availableCodes(center.slug)).toContain(second);
  await taken.getByRole('button', { name: /^Dùng tên / }).click();
  await expect(sibling.getByLabel('Tên đăng nhập')).not.toHaveValue(name);
  await sibling.getByRole('button', { name: 'Tạo tài khoản', exact: true }).click();
  await expect(sibling.getByRole('heading', { name: 'Tài khoản của em' })).toBeVisible();

  // Mã đã dùng: hiện như màn kích hoạt.
  const late = await newDevice(browser);
  await openSignUp(late, home, first);
  await fillSignUp(late, username());
  await expect(late.getByRole('alert').filter({ hasText: 'Mã này đã được dùng' })).toBeVisible();
  await expect(late.getByLabel('Mã kích hoạt')).toBeVisible();
});

test('trang chủ có lối tạo tài khoản cho bé, mở thẳng form', async ({ page, browser }) => {
  test.setTimeout(90_000);
  const { home, codes } = await centerWithCodes(page, 1);
  const kid = await newDevice(browser);
  await kid.goto(home);
  await kid.getByRole('button', { name: 'Bé', exact: true }).click();
  await kid.getByRole('link', { name: 'Em chưa có tài khoản' }).click();
  await expect(kid.getByRole('heading', { name: 'Tạo tài khoản' })).toBeVisible();
  await kid.getByLabel('Mã kích hoạt').fill(codes[0]!);
  const name = username();
  await fillSignUp(kid, name);
  await kid.getByRole('button', { name: 'Em chép xong rồi' }).click();
  expect((await me(kid, home))?.student.username).toBe(name);
  // Đang đăng nhập mà mở lại link đó thì vào màn kích hoạt, không phải form tạo tài khoản.
  await kid.goto(`${home}/activate?signup=1`);
  await kid.getByRole('button', { name: 'Đổi tài khoản' }).click();
  await expect(kid.getByRole('heading', { name: 'Đăng nhập' })).toBeVisible();
  await expect(kid.getByRole('heading', { name: 'Tạo tài khoản' })).toHaveCount(0);
});

test('nhập sai nhiều lần thì khoá; sai quá nhiều trong ngày thì phải đặt mật khẩu mới', async ({ page, browser }) => {
  test.setTimeout(120_000);
  const { home, codes } = await centerWithCodes(page, 1);
  const kid = await newDevice(browser);
  const name = await signUp(kid, home, codes[0]!);
  await signOut(kid, home);

  const locked = kid.getByRole('alert').filter({ hasText: 'Nghỉ ít phút' });
  await kidSignIn(kid, home, name, '000111');
  await expect(kid.getByRole('alert').filter({ hasText: 'Tên đăng nhập hoặc mật khẩu chưa đúng' })).toBeVisible();
  const password = kid.getByLabel('Mật khẩu (6 số)', { exact: true });
  for (let attempt = 0; attempt < 8 && !(await locked.isVisible()); attempt++) {
    // Sai thì ô mật khẩu được xoá trắng: chờ xong lượt trước rồi mới gõ tiếp.
    await expect(password).toHaveValue('');
    await password.fill('000111');
    const answered = kid.waitForResponse((r) => r.url().endsWith('/api/student/auth/login'));
    await kid.getByRole('button', { name: 'Đăng nhập', exact: true }).click();
    await answered;
    await expect(password).toHaveValue('');
  }
  await expect(locked).toBeVisible();
  // Đúng mật khẩu cũng chưa vào được khi đang khoá.
  await password.fill(PASSWORD);
  await kid.getByRole('button', { name: 'Đăng nhập', exact: true }).click();
  await expect(locked).toBeVisible();
  expect(await me(kid, home)).toBeNull();

  const original = settingValue('child_login.max_failures_per_day');
  try {
    resetRateLimits();
    setSetting('child_login.max_failures_per_day', '2');
    for (let attempt = 0; attempt < 4; attempt++) {
      await password.fill('000111');
      await kid.getByRole('button', { name: 'Đăng nhập', exact: true }).click();
      await expect(password).toHaveValue('');
    }
    const reset = kid.getByRole('alert').filter({ hasText: 'Hôm nay thử sai nhiều quá' });
    await expect(reset).toBeVisible();
    await reset.getByRole('button', { name: 'Đặt mật khẩu mới' }).click();
    await expect(kid.getByRole('heading', { name: 'Quên mật khẩu' })).toBeVisible();
    await expect(kid.getByLabel('Tên đăng nhập')).toHaveValue(name);
  } finally {
    setSetting('child_login.max_failures_per_day', original);
  }
});

test('thầy cô đặt lại mật khẩu: mọi màn bị chặn tới khi bé đặt mật khẩu mới', async ({ page, browser }) => {
  test.setTimeout(150_000);
  const { home, origin, codes } = await centerWithCodes(page, 1);
  const kid = await newDevice(browser);
  const name = await signUp(kid, home, codes[0]!);
  const studentId = (await me(kid, home))!.student.id;
  await signOut(kid, home);

  const reset = await page.request.post(`${origin}/api/admin/students/${studentId}/login/reset`, { headers: { Origin: origin } });
  expect(reset.ok(), `reset: ${reset.status()}`).toBeTruthy();
  const temp = (await reset.json()) as { username: string; password: string };
  expect(temp.username).toBe(name);

  const gate = kid.getByRole('heading', { name: 'Đặt mật khẩu mới' });
  await kidSignIn(kid, home, name, temp.password);
  await expect(gate).toBeVisible();
  // Vừa đăng nhập xong: không phải gõ lại mật khẩu tạm.
  await expect(kid.getByLabel('Mật khẩu tạm (6 số)')).toHaveCount(0);
  await kid.getByLabel('Mật khẩu mới (6 số)').fill(temp.password);
  await kid.getByRole('button', { name: 'Lưu mật khẩu' }).click();
  await expect(kid.getByRole('alert').filter({ hasText: 'Mật khẩu mới phải khác' })).toBeVisible();

  // Mở thẳng đường dẫn sâu, cả nhóm (hub) lẫn (focus): vẫn chỉ thấy màn đổi mật khẩu; tải lại trang thì phải gõ mật khẩu tạm.
  for (const path of ['/map', '/me', '/parent', '/arena', '/activate', '/courses/00000000-0000-0000-0000-000000000000']) {
    await kid.goto(`${home}${path}`);
    await expect(gate, path).toBeVisible();
    await expect(kid.getByLabel('Mật khẩu tạm (6 số)'), path).toBeVisible();
    await expect(kid.getByRole('navigation'), path).toHaveCount(0);
  }

  // Đăng xuất được ngay từ màn này.
  await kid.getByRole('button', { name: 'Đăng xuất' }).click();
  await expect(kid.getByRole('button', { name: 'Bố mẹ', exact: true })).toBeVisible();
  expect(await me(kid, home)).toBeNull();

  await kidSignIn(kid, home, name, temp.password);
  await expect(gate).toBeVisible();
  await kid.reload();
  await kid.getByLabel('Mật khẩu tạm (6 số)').fill('000111');
  await kid.getByLabel('Mật khẩu mới (6 số)').fill('730164');
  await kid.getByRole('button', { name: 'Lưu mật khẩu' }).click();
  await expect(kid.getByRole('alert').filter({ hasText: 'Mật khẩu tạm chưa đúng' })).toBeVisible();
  await kid.getByLabel('Mật khẩu tạm (6 số)').fill(temp.password);
  await kid.getByRole('button', { name: 'Lưu mật khẩu' }).click();
  await expect(gate).toHaveCount(0);
  expect((await me(kid, home))?.student.mustChangePassword).toBe(false);

  await signOut(kid, home);
  await kidSignIn(kid, home, name, '730164');
  await expect(kid.getByRole('button', { name: 'Đăng nhập', exact: true })).toHaveCount(0);
  await expect(gate).toHaveCount(0);
});

test('thêm email bố mẹ rồi quên mật khẩu bằng mã trong hộp thư; tên không có thật thì màn y hệt', async ({ page, browser }) => {
  test.setTimeout(150_000);
  const { home, codes } = await centerWithCodes(page, 1);
  const kid = await newDevice(browser);
  const name = await signUp(kid, home, codes[0]!);
  const email = `${unique('ph')}@example.com`;

  // Khu phụ huynh chưa có email để gửi mã đặt PIN: mời thêm email ngay đó.
  await kid.goto(`${home}/parent`);
  await expect(kid.getByRole('heading', { name: 'Thêm email bố mẹ' })).toBeVisible();
  await expect(kid.getByLabel('Email của bố mẹ')).toBeVisible();

  await kid.goto(`${home}/me`);
  await kid.getByRole('button', { name: 'Thêm email bố mẹ' }).click();
  await kid.getByLabel('Email của bố mẹ').fill(email);
  await kid.getByRole('button', { name: 'Gửi mã OTP' }).click();
  await kid.getByLabel('Mã 6 số').fill(latestOtp(email, 'parent-email-otp'));
  await kid.getByLabel('Mật khẩu của em (6 số)').fill('000111');
  await kid.getByRole('button', { name: 'Thêm email', exact: true }).click();
  await expect(kid.getByRole('alert').filter({ hasText: 'Mật khẩu của em chưa đúng' })).toBeVisible();
  await kid.getByLabel('Mật khẩu của em (6 số)').fill(PASSWORD);
  const linked = await hold(kid, '/api/student/parent-email');
  await kid.getByRole('button', { name: 'Thêm email', exact: true }).click();
  await expect(kid.getByLabel('Mật khẩu của em (6 số)')).toBeDisabled();
  await expect(kid.getByLabel('Mã 6 số')).toBeDisabled();
  linked();
  await expect(kid.getByRole('status').filter({ hasText: 'Đã thêm email bố mẹ' })).toBeVisible();
  expect((await me(kid, home))?.student.hasParentEmail).toBe(true);
  await kid.reload();
  await expect(kid.getByRole('button', { name: 'Đăng xuất' })).toBeVisible();
  await expect(kid.getByRole('button', { name: 'Thêm email bố mẹ' })).toHaveCount(0);
  // Khu phụ huynh giờ có nơi gửi mã đặt PIN.
  await kid.goto(`${home}/parent`);
  await expect(kid.getByRole('button', { name: 'Gửi mã xác minh' })).toBeVisible();
  await signOut(kid, home);

  const forgot = async (who: string) => {
    await kid.goto(`${home}/`);
    await kid.getByRole('button', { name: 'Bé', exact: true }).click();
    await kid.getByRole('button', { name: 'Em quên mật khẩu' }).click();
    await kid.getByLabel('Tên đăng nhập').fill(who);
    const answered = await hold(kid, '/api/student/auth/password/forgot');
    await kid.getByRole('button', { name: 'Tiếp tục' }).click();
    await expect(kid.getByLabel('Tên đăng nhập')).toBeDisabled();
    answered();
    await expect(kid.getByLabel('Mã 6 số')).toBeVisible();
    return kid.getByRole('status').innerText();
  };
  const unknown = await forgot(username());
  const known = await forgot(name);
  expect(known).toBe(unknown);
  await kid.getByLabel('Mã 6 số').fill(latestOtp(email, 'child-password-otp'));
  await kid.getByLabel('Mật khẩu mới (6 số)').fill('730164');
  await kid.getByRole('button', { name: 'Đặt mật khẩu và vào học' }).click();
  await expect(kid.getByRole('button', { name: 'Đặt mật khẩu và vào học' })).toHaveCount(0);
  await expect.poll(async () => (await me(kid, home))?.student.username).toBe(name);
  await signOut(kid, home);
  await kidSignIn(kid, home, name, '730164');
  await expect.poll(async () => (await me(kid, home))?.student.username).toBe(name);
});

test('sửa ô mật khẩu lúc đang gửi: màn chép lại và mật khẩu tạm đang nhớ vẫn là số đã gửi', async ({ page, browser }) => {
  test.setTimeout(150_000);
  const { home, origin, codes } = await centerWithCodes(page, 1);
  const kid = await newDevice(browser);
  await openSignUp(kid, home, codes[0]!);
  const name = username();
  const field = kid.getByLabel('Mật khẩu (6 số)', { exact: true });
  const registered = await hold(kid, '/api/student/auth/register');
  await fillSignUp(kid, name);
  await forceType(kid, field, '111999');
  registered();
  await expect(kid.getByRole('definition').filter({ hasText: PASSWORD })).toBeVisible();
  await expect(kid.getByRole('definition').filter({ hasText: '111999' })).toHaveCount(0);
  await kid.getByRole('button', { name: 'Em chép xong rồi' }).click();
  const studentId = (await me(kid, home))!.student.id;
  await signOut(kid, home);

  const temp = await teacherReset(page, origin, studentId);
  await kid.goto(`${home}/`);
  await kid.getByRole('button', { name: 'Bé', exact: true }).click();
  await kid.getByLabel('Tên đăng nhập').fill(name);
  await field.fill(temp);
  const signedIn = await hold(kid, '/api/student/auth/login');
  await kid.getByRole('button', { name: 'Đăng nhập', exact: true }).click();
  await forceType(kid, field, '111999');
  signedIn();
  // Không hỏi lại mật khẩu tạm, và đổi được ngay: số đang nhớ đúng là số đã gửi.
  await kid.getByLabel('Mật khẩu mới (6 số)').fill('730164');
  const changed = await hold(kid, '/api/student/password');
  await kid.getByRole('button', { name: 'Lưu mật khẩu' }).click();
  await expect(kid.getByLabel('Mật khẩu mới (6 số)')).toBeDisabled();
  await expect(kid.getByRole('button', { name: 'Đăng xuất' })).toBeEnabled();
  changed();
  await expect(kid.getByRole('heading', { name: 'Đặt mật khẩu mới' })).toHaveCount(0);
  expect((await me(kid, home))?.student.mustChangePassword).toBe(false);
});

test('tạo tài khoản mà mất câu trả lời thì bấm lại vào được; người khác dùng mã thì vẫn báo lỗi mã', async ({ page, browser }) => {
  test.setTimeout(150_000);
  const { center, home, codes } = await centerWithCodes(page, 2);
  const [first, second] = codes;
  const submit = (kid: Page) => kid.getByRole('button', { name: 'Tạo tài khoản', exact: true });

  const kid = await newDevice(browser);
  await openSignUp(kid, home, first!);
  const name = username();
  await kid.route(
    '**/api/student/auth/register',
    async (route) => {
      await route.fetch();
      // Câu trả lời không tới máy, nên cookie phiên trong đó cũng không.
      await kid.context().clearCookies();
      await route.abort();
    },
    { times: 1 },
  );
  await fillSignUp(kid, name);
  await expect(errorBox(kid)).toBeVisible();
  expect(availableCodes(center.slug)).not.toContain(first);
  // Đang bị khoá tạm (ở lớp: bạn khác nhập sai, chung IP hay chung tên): báo đúng khoá tạm, KHÔNG báo "mã đã được dùng", và nhớ để lần sau thử lại.
  for (let attempt = 0; attempt < 6; attempt++) {
    await page.request.post(`${home}/api/student/auth/login`, { headers: { Origin: home }, data: { username: name, password: '000111' } });
  }
  await submit(kid).click();
  await expect(kid.getByRole('alert').filter({ hasText: 'Nghỉ ít phút' })).toBeVisible();
  await expect(kid.getByRole('alert').filter({ hasText: 'Mã này đã được dùng' })).toHaveCount(0);
  resetRateLimits();
  await submit(kid).click();
  await expect(kid.getByRole('heading', { name: 'Tài khoản của em' })).toBeVisible();
  await expect(kid.getByRole('definition').filter({ hasText: name })).toBeVisible();
  await expect(kid.getByRole('definition').filter({ hasText: PASSWORD })).toBeVisible();
  const stored = await kid.evaluate(() => JSON.stringify({ ...localStorage, ...sessionStorage }));
  expect(stored).not.toContain(PASSWORD);
  await kid.getByRole('button', { name: 'Em chép xong rồi' }).click();
  // Không có kết quả kích hoạt để hiện màn mở khoá: về trang chủ, đã đăng nhập và có khoá.
  await expect(kid).toHaveURL(`${home}/`);
  await expect(kid.getByRole('heading', { name: 'Cambridge Movers' }).first()).toBeVisible();
  expect((await me(kid, home))?.student.username).toBe(name);

  // Lần gửi hỏng KHÔNG tới server (502), rồi bạn khác dùng mã: không có tài khoản của em để vào.
  const unlucky = await newDevice(browser);
  await openSignUp(unlucky, home, second!);
  await unlucky.route('**/api/student/auth/register', (route) => route.fulfill({ status: 502, body: '' }), { times: 1 });
  await fillSignUp(unlucky, username());
  await expect(errorBox(unlucky)).toBeVisible();
  await signUp(await newDevice(browser), home, second!);
  const tried = unlucky.waitForResponse((r) => r.url().endsWith('/api/student/auth/login'));
  await submit(unlucky).click();
  expect((await tried).status()).toBe(400);
  await expect(unlucky.getByRole('alert').filter({ hasText: 'Mã này đã được dùng' })).toBeVisible();
  await expect(unlucky.getByRole('heading', { name: 'Tài khoản của em' })).toHaveCount(0);
});

test('mật khẩu đã đổi ở tab khác, hay đổi xong mà mất câu trả lời: màn chặn tự gỡ', async ({ page, browser }) => {
  test.setTimeout(150_000);
  const { home, origin, codes } = await centerWithCodes(page, 1);
  const tab = await newDevice(browser);
  const name = await signUp(tab, home, codes[0]!);
  const studentId = (await me(tab, home))!.student.id;
  await signOut(tab, home);
  const gate = (on: Page) => on.getByRole('heading', { name: 'Đặt mật khẩu mới' });
  const save = async (on: Page, password: string) => {
    await on.getByLabel('Mật khẩu mới (6 số)').fill(password);
    await on.getByRole('button', { name: 'Lưu mật khẩu' }).click();
  };

  const temp = await teacherReset(page, origin, studentId);
  await kidSignIn(tab, home, name, temp);
  await expect(gate(tab)).toBeVisible();
  const second = await tab.context().newPage();
  await second.goto(`${home}/`);
  await second.getByLabel('Mật khẩu tạm (6 số)').fill(temp);
  await save(second, '730164');
  await expect(gate(second)).toHaveCount(0);
  await save(tab, '615208');
  await expect(gate(tab)).toHaveCount(0);
  await second.close();
  await signOut(tab, home);

  const again = await teacherReset(page, origin, studentId);
  await kidSignIn(tab, home, name, again);
  await tab.route(
    '**/api/student/password',
    async (route) => {
      await route.fetch();
      await route.abort();
    },
    { times: 1 },
  );
  await save(tab, '502917');
  await expect(errorBox(tab)).toBeVisible();
  await expect(gate(tab)).toBeVisible();
  await tab.getByRole('button', { name: 'Lưu mật khẩu' }).click();
  await expect(gate(tab)).toHaveCount(0);
  expect((await me(tab, home))?.student.mustChangePassword).toBe(false);
});

test('trình duyệt không ghi được localStorage: vẫn chọn được "Bé" và đăng nhập', async ({ page, browser }) => {
  test.setTimeout(120_000);
  const { home, codes } = await centerWithCodes(page, 1);
  const first = await newDevice(browser);
  const name = await signUp(first, home, codes[0]!);

  const kid = await newDevice(browser);
  await kid.addInitScript(() => {
    Storage.prototype.setItem = () => {
      throw new DOMException('quota', 'QuotaExceededError');
    };
  });
  await kid.goto(`${home}/`);
  const child = kid.getByRole('button', { name: 'Bé', exact: true });
  await child.click();
  await expect(child).toHaveAttribute('aria-pressed', 'true');
  await kid.getByRole('button', { name: 'Bố mẹ', exact: true }).click();
  await expect(child).toHaveAttribute('aria-pressed', 'false');
  await child.click();
  await kid.getByLabel('Tên đăng nhập').fill(name);
  await kid.getByLabel('Mật khẩu (6 số)', { exact: true }).fill(PASSWORD);
  await kid.getByRole('button', { name: 'Đăng nhập', exact: true }).click();
  await expect(child).toHaveCount(0);
  expect((await me(kid, home))?.student.username).toBe(name);
});

test('mã đã dùng không còn điền sẵn cho bé kế tiếp đăng xuất ngay trên trang đó', async ({ page, browser }) => {
  test.setTimeout(150_000);
  const { home, codes, addCourse } = await centerWithCodes(page, 1);
  const [other] = await addCourse('Cambridge Flyers', 1);
  const kid = await newDevice(browser);
  const leave = async () => {
    await kid.getByRole('button', { name: 'Nhập mã khác' }).click();
    await kid.getByRole('button', { name: 'Đổi tài khoản' }).click();
    await expect(kid.getByRole('button', { name: 'Em chưa có tài khoản' })).toBeVisible();
    await expect(kid.getByText('Mã trên thẻ đã điền sẵn')).toHaveCount(0);
    await kid.getByRole('button', { name: 'Em chưa có tài khoản' }).click();
    await expect(kid.getByLabel('Mã kích hoạt')).toHaveValue('');
  };

  // Vừa tạo tài khoản bằng mã.
  const name = await signUp(kid, home, codes[0]!);
  await leave();

  // Kích hoạt thường: đăng nhập ngay ở trang của thẻ thứ hai.
  await kid.goto(`${home}/activate?code=${other}`);
  await kid.getByRole('button', { name: 'Bé', exact: true }).click();
  await kid.getByLabel('Tên đăng nhập').fill(name);
  await kid.getByLabel('Mật khẩu (6 số)', { exact: true }).fill(PASSWORD);
  await kid.getByRole('button', { name: 'Đăng nhập', exact: true }).click();
  await kid.getByRole('button', { name: 'Kích hoạt', exact: true }).click();
  await expect(kid.getByRole('heading', { name: 'Mở khoá thành công!' })).toBeVisible();
  await leave();
});

/**
 * Làm `me` cũ đi rồi để `trigger` chuyển trang trong app: chỗ mới dùng `me` dựng lên thì TanStack hỏi lại. Câu trả lời (thật, hoặc `body`) bị giữ tới khi gọi hàm trả về
 * (hàm đó chờ máy nhận xong).
 */
async function lateMe(page: Page, trigger: () => Promise<unknown>, body?: unknown): Promise<() => Promise<void>> {
  let release!: () => void;
  const released = new Promise<void>((resolve) => (release = resolve));
  let asked!: () => void;
  const sent = new Promise<void>((resolve) => (asked = resolve));
  let done!: () => void;
  const delivered = new Promise<void>((resolve) => (done = resolve));
  await page.route(
    '**/api/student/auth/me',
    async (route) => {
      const real = body === undefined ? await route.fetch() : null;
      asked();
      await released;
      await route.fulfill(real ? { response: real } : { json: body });
      done();
    },
    { times: 1 },
  );
  await page.clock.fastForward(61_000);
  await trigger();
  await sent;
  return async () => {
    release();
    await delivered;
    // Cho React kịp vẽ nếu câu trả lời (sai) được nhận.
    await page.waitForTimeout(1_000);
  };
}

test('hai bé nối tiếp trên một máy: bé sau không thấy gì của bé trước, kể cả khi `me` cũ trả lời muộn', async ({ page, browser }) => {
  test.setTimeout(170_000);
  const { home, codes, addCourse } = await centerWithCodes(page, 1);
  const [flyers] = await addCourse('Cambridge Flyers', 1);
  const setup = await newDevice(browser);
  const an = await signUp(setup, home, codes[0]!);
  const nickname = 'Cáo Nhỏ';
  const named = await setup.request.put(`${home}/api/student/nickname`, { headers: { Origin: home }, data: { nickname } });
  expect(named.ok(), `nickname: ${named.status()} ${await named.text()}`).toBeTruthy();
  await signOut(setup, home);
  const binh = await signUp(await newDevice(browser), home, flyers!);

  // Một tab, không tải lại lần nào: cache của TanStack Query sống qua cả hai bé.
  const kid = await newDevice(browser);
  await kid.clock.install();
  await kidSignIn(kid, home, an, PASSWORD);
  await expect(kid.getByRole('heading', { name: 'Cambridge Movers' }).first()).toBeVisible();
  await kid.evaluate(() => ((window as unknown as { sameDocument: boolean }).sameDocument = true));
  // Dev server: lỗi hydrate có sẵn của trang chủ (không thuộc lát này) thỉnh thoảng bật lớp phủ của Next che nút.
  await kid.addStyleTag({ content: 'nextjs-portal { display: none }' });
  const meTab = kid.locator('a[href="/me"]:visible').first();
  await meTab.click();
  await expect(kid.getByText(an).first()).toBeVisible();
  await expect(kid.getByText(nickname).first()).toBeVisible();
  const anSession = await me(kid, home);

  // Đăng xuất lúc `me` đang bay: câu trả lời (của bé An) về sau bị bỏ qua.
  const homeTab = kid.locator('a[href="/"]:visible').first();
  const answerSignOut = await lateMe(kid, async () => {
    await homeTab.click();
    await expect(kid.getByRole('heading', { name: 'Cambridge Movers' }).first()).toBeVisible();
    await meTab.click();
  });
  await kid.getByRole('button', { name: 'Đăng xuất' }).click();
  const signedOut = kid.getByRole('button', { name: 'Bố mẹ', exact: true });
  await expect(signedOut).toBeVisible();
  await answerSignOut();
  await expect(signedOut).toBeVisible();
  await expect(kid.getByText(an)).toHaveCount(0);

  // Bé Bình vào lúc còn một `me` cũ (của An) chưa về: về muộn cũng không thay Bình bằng An.
  const answerSignIn = await lateMe(
    kid,
    async () => {
      await kid.goBack();
      await expect(kid).toHaveURL(`${home}/me`);
      await kid.goForward();
      await expect(kid).toHaveURL(`${home}/`);
    },
    anSession,
  );
  await kid.getByRole('button', { name: 'Bé', exact: true }).click();
  await kid.getByLabel('Tên đăng nhập').fill(binh);
  await kid.getByLabel('Mật khẩu (6 số)', { exact: true }).fill(PASSWORD);
  await kid.getByRole('button', { name: 'Đăng nhập', exact: true }).click();
  await expect(kid.getByRole('heading', { name: 'Cambridge Flyers' }).first()).toBeVisible();
  await answerSignIn();
  await expect(kid.getByText('Cambridge Movers')).toHaveCount(0);
  await meTab.click();
  await expect(kid.getByText(binh).first()).toBeVisible();
  await expect(kid.getByText(an)).toHaveCount(0);
  await expect(kid.getByText(nickname)).toHaveCount(0);
  await expect(kid.getByText('Cambridge Movers')).toHaveCount(0);
  expect(await kid.evaluate(() => (window as unknown as { sameDocument?: boolean }).sameDocument)).toBe(true);
});

test('đăng xuất khi lần đổi mật khẩu còn đang bay: câu trả lời về sau không đưa máy vào lại tài khoản', async ({ page, browser }) => {
  test.setTimeout(150_000);
  const { home, origin, codes } = await centerWithCodes(page, 1);
  const kid = await newDevice(browser);
  const name = await signUp(kid, home, codes[0]!);
  const studentId = (await me(kid, home))!.student.id;
  await signOut(kid, home);
  const temp = await teacherReset(page, origin, studentId);
  await kidSignIn(kid, home, name, temp);
  await expect(kid.getByRole('heading', { name: 'Đặt mật khẩu mới' })).toBeVisible();

  // Không chặn ở trình duyệt: server đợi khoá dòng nên câu trả lời (kèm cookie phiên mới) về muộn thật.
  const unlock = await lockStudent(studentId);
  try {
    await kid.getByLabel('Mật khẩu mới (6 số)').fill('730164');
    await kid.getByRole('button', { name: 'Lưu mật khẩu' }).click();
    await expect.poll(waitingOnLock).toBeGreaterThan(0);
    const order: string[] = [];
    kid.on('requestfailed', (request) => {
      if (request.url().endsWith('/api/student/password')) order.push('bỏ đổi mật khẩu');
    });
    kid.on('request', (request) => {
      if (request.url().endsWith('/api/student/auth/logout')) order.push('đăng xuất');
    });
    await kid.getByRole('button', { name: 'Đăng xuất' }).click();
    await expect(kid.getByRole('button', { name: 'Bố mẹ', exact: true })).toBeVisible();
    // Bỏ TRƯỚC khi gọi logout, không đợi tới lúc màn chặn bị gỡ.
    expect(order).toEqual(['bỏ đổi mật khẩu', 'đăng xuất']);
  } finally {
    await unlock();
  }
  // Server vẫn làm xong việc đổi; câu trả lời của nó không được tới trình duyệt nữa.
  await expect.poll(() => mustChangePassword(studentId)).toBe(false);
  await kid.waitForTimeout(2_000);
  await kid.reload();
  await expect(kid.getByRole('button', { name: 'Bố mẹ', exact: true })).toBeVisible();
  expect(await me(kid, home)).toBeNull();
});

test('rời form đăng nhập khi request còn bay: không vào tài khoản đó nữa', async ({ page, browser }) => {
  test.setTimeout(120_000);
  const { home, codes } = await centerWithCodes(page, 2);
  const [first, second] = codes;
  const name = await signUp(await newDevice(browser), home, first!);

  const kid = await newDevice(browser);
  await kid.goto(`${home}/activate?code=${second}`);
  await kid.getByRole('button', { name: 'Bé', exact: true }).click();
  await kid.getByLabel('Tên đăng nhập').fill(name);
  await kid.getByLabel('Mật khẩu (6 số)', { exact: true }).fill(PASSWORD);
  // Giữ request TRƯỚC khi tới server rồi cho đi tiếp nguyên vẹn: cookie trong câu trả lời là cookie thật của trình duyệt.
  let release!: () => void;
  const released = new Promise<void>((resolve) => (release = resolve));
  let asked!: () => void;
  const sent = new Promise<void>((resolve) => (asked = resolve));
  await kid.route(
    '**/api/student/auth/login',
    async (route) => {
      asked();
      await released;
      await route.continue().catch(() => undefined);
    },
    { times: 1 },
  );
  await kid.getByRole('button', { name: 'Đăng nhập', exact: true }).click();
  await sent;
  await kid.getByRole('button', { name: 'Em chưa có tài khoản' }).click();
  release();
  await kid.waitForTimeout(2_000);
  await expect(kid.getByRole('heading', { name: 'Tạo tài khoản' })).toBeVisible();
  expect(await me(kid, home)).toBeNull();
});

test('gắn email bố mẹ mà mất câu trả lời, hay đã gắn ở tab khác: form báo xong, không kẹt', async ({ page, browser }) => {
  test.setTimeout(160_000);
  const { home, codes } = await centerWithCodes(page, 2);
  const done = (on: Page) => on.getByRole('status').filter({ hasText: 'Đã thêm email bố mẹ' });
  const openForm = async (on: Page) => {
    await on.goto(`${home}/me`);
    await on.getByRole('button', { name: 'Thêm email bố mẹ' }).click();
  };
  const askCode = async (on: Page, email: string) => {
    await on.getByLabel('Email của bố mẹ').fill(email);
    await on.getByRole('button', { name: 'Gửi mã OTP' }).click();
    await expect(on.getByLabel('Mã 6 số')).toBeVisible();
    await on.getByLabel('Mã 6 số').fill(latestOtp(email, 'parent-email-otp'));
    await on.getByLabel('Mật khẩu của em (6 số)').fill(PASSWORD);
  };
  const add = (on: Page) => on.getByRole('button', { name: 'Thêm email', exact: true }).click();

  // Server đã gắn email, câu trả lời mất: bấm lại nhận PARENT_EMAIL_EXISTS và coi là xong.
  const lost = await newDevice(browser);
  await signUp(lost, home, codes[0]!);
  await openForm(lost);
  await askCode(lost, `${unique('ph')}@example.com`);
  await lost.route(
    '**/api/student/parent-email',
    async (route) => {
      await route.fetch();
      await route.abort();
    },
    { times: 1 },
  );
  await add(lost);
  await expect(errorBox(lost)).toBeVisible();
  await add(lost);
  await expect(done(lost)).toBeVisible();

  // Gắn ở tab khác: tab đang ở bước mã (lúc bấm Thêm) và tab đang ở bước email (lúc bấm gửi mã) đều báo xong.
  const atCode = await newDevice(browser);
  await signUp(atCode, home, codes[1]!);
  await openForm(atCode);
  await askCode(atCode, `${unique('ph')}@example.com`);
  const atEmail = await atCode.context().newPage();
  await openForm(atEmail);
  const elsewhere = await atCode.context().newPage();
  await openForm(elsewhere);
  await askCode(elsewhere, `${unique('ph')}@example.com`);
  await add(elsewhere);
  await expect(done(elsewhere)).toBeVisible();
  await add(atCode);
  await expect(done(atCode)).toBeVisible();
  await atEmail.getByLabel('Email của bố mẹ').fill(`${unique('ph')}@example.com`);
  await atEmail.getByRole('button', { name: 'Gửi mã OTP' }).click();
  await expect(done(atEmail)).toBeVisible();
});

test('đăng xuất khi lần gắn email còn đang bay: câu trả lời về sau không dựng lại phiên trên màn', async ({ page, browser }) => {
  test.setTimeout(120_000);
  const { home, codes } = await centerWithCodes(page, 1);
  const kid = await newDevice(browser);
  const name = await signUp(kid, home, codes[0]!);
  const email = `${unique('ph')}@example.com`;
  await kid.goto(`${home}/me`);
  await kid.getByRole('button', { name: 'Thêm email bố mẹ' }).click();
  await kid.getByLabel('Email của bố mẹ').fill(email);
  await kid.getByRole('button', { name: 'Gửi mã OTP' }).click();
  await kid.getByLabel('Mã 6 số').fill(latestOtp(email, 'parent-email-otp'));
  await kid.getByLabel('Mật khẩu của em (6 số)').fill(PASSWORD);
  const linked = await hold(kid, '/api/student/parent-email');
  const answered = kid.waitForResponse((r) => r.url().endsWith('/api/student/parent-email'));
  await kid.getByRole('button', { name: 'Thêm email', exact: true }).click();
  await kid.getByRole('button', { name: 'Đăng xuất' }).click();
  const signedOut = kid.getByRole('button', { name: 'Bố mẹ', exact: true });
  await expect(signedOut).toBeVisible();
  linked();
  await answered;
  await kid.waitForTimeout(1_000);
  await expect(signedOut).toBeVisible();
  await expect(kid.getByText(name)).toHaveCount(0);
});

test('đặt lại mật khẩu mà mất câu trả lời thì bấm lại vào được; gõ sai mã vẫn báo lỗi mã', async ({ page, browser }) => {
  test.setTimeout(160_000);
  const { home, codes } = await centerWithCodes(page, 1);
  const kid = await newDevice(browser);
  const name = await signUp(kid, home, codes[0]!);
  const email = `${unique('ph')}@example.com`;
  const api = async (path: string, data: unknown) => {
    const res = await kid.request.post(`${home}/api/student${path}`, { headers: { Origin: home }, data });
    expect(res.ok(), `${path}: ${res.status()}`).toBeTruthy();
  };
  await api('/parent-email/otp', { email });
  await api('/parent-email', { email, code: latestOtp(email, 'parent-email-otp'), password: PASSWORD });
  await signOut(kid, home);

  const password = kid.getByLabel('Mật khẩu mới (6 số)');
  const submit = () => kid.getByRole('button', { name: 'Đặt mật khẩu và vào học' }).click();
  await kid.goto(`${home}/`);
  await kid.getByRole('button', { name: 'Bé', exact: true }).click();
  await kid.getByRole('button', { name: 'Em quên mật khẩu' }).click();
  await kid.getByLabel('Tên đăng nhập').fill(name);
  await kid.getByRole('button', { name: 'Tiếp tục' }).click();
  await expect(kid.getByLabel('Mã 6 số')).toBeVisible();
  const code = latestOtp(email, 'child-password-otp');
  const wrongCode = code === '000000' ? '000001' : '000000';

  // Lần gửi không tới server (502), rồi gõ sai mã: số đã gửi không vào được, nên vẫn là lỗi mã.
  await kid.route('**/api/student/auth/password/reset', (route) => route.fulfill({ status: 502, body: '' }), { times: 1 });
  await kid.getByLabel('Mã 6 số').fill(code);
  await password.fill('730164');
  const unreached = kid.waitForResponse((r) => r.url().endsWith('/password/reset'));
  await submit();
  await unreached;
  await expect(kid.getByRole('button', { name: 'Đặt mật khẩu và vào học' })).toBeEnabled();
  await kid.getByLabel('Mã 6 số').fill(wrongCode);
  const tried = kid.waitForResponse((r) => r.url().endsWith('/api/student/auth/login'));
  await submit();
  expect((await tried).status()).toBe(400);
  await expect(kid.getByRole('alert').filter({ hasText: 'Mã không đúng' })).toBeVisible();

  // Server đã đặt mật khẩu, câu trả lời mất: bấm lại thì mã không còn, vào bằng số đã gửi.
  await kid.getByLabel('Mã 6 số').fill(code);
  await kid.route(
    '**/api/student/auth/password/reset',
    async (route) => {
      await route.fetch();
      await kid.context().clearCookies();
      await route.abort();
    },
    { times: 1 },
  );
  const failed = kid.waitForEvent('requestfailed', (r) => r.url().endsWith('/password/reset'));
  await submit();
  await failed;
  await expect(kid.getByRole('button', { name: 'Đặt mật khẩu và vào học' })).toBeEnabled();
  expect(await me(kid, home)).toBeNull();
  await submit();
  await expect.poll(async () => (await me(kid, home))?.student.username).toBe(name);
  await expect(kid.getByRole('button', { name: 'Đặt mật khẩu và vào học' })).toHaveCount(0);
});

/** Thêm email bố mẹ cho em đang đăng nhập, gọi thẳng API. */
async function addParentEmail(kid: Page, home: string, password = PASSWORD): Promise<string> {
  const email = `${unique('ph')}@example.com`;
  const post = async (path: string, data: unknown) => {
    const res = await kid.request.post(`${home}/api/student${path}`, { headers: { Origin: home }, data });
    expect(res.ok(), `${path}: ${res.status()}`).toBeTruthy();
  };
  await post('/parent-email/otp', { email });
  await post('/parent-email', { email, code: latestOtp(email, 'parent-email-otp'), password });
  return email;
}

/** Server làm xong nhưng câu trả lời không tới máy (cookie trong đó cũng không). */
async function loseAnswer(route: Route, context?: BrowserContext) {
  await route.fetch();
  await context?.clearCookies();
  await route.abort();
}

/** Đăng xuất rồi đăng nhập bằng `password`: số em gõ sau cùng phải là số đang dùng được. */
async function expectPasswordWorks(kid: Page, home: string, name: string, password: string) {
  await signOut(kid, home);
  await kidSignIn(kid, home, name, password);
  await expect.poll(async () => (await me(kid, home))?.student.username).toBe(name);
}

/**
 * `me` tự hỏi lại ở nền. Hai màn này lúc chưa đăng nhập không có gì trên giao diện bắt nó hỏi lại, nên gọi thẳng QueryClient (lấy từ cây React).
 */
async function refetchMe(page: Page) {
  await page.evaluate(async () => {
    const node = document.querySelector('[data-brand]')!;
    type Fiber = { return: Fiber | null; memoizedProps?: { client?: { refetchQueries?: (filters: unknown) => Promise<void> } } };
    const key = Object.keys(node).find((name) => name.startsWith('__reactFiber$'))!;
    let fiber = (node as unknown as Record<string, Fiber>)[key] ?? null;
    while (fiber && !fiber.memoizedProps?.client?.refetchQueries) fiber = fiber.return!;
    await fiber!.memoizedProps!.client!.refetchQueries!({ queryKey: ['student', 'me'], exact: true });
  });
}

test('quên mật khẩu: mất câu trả lời rồi gõ số khác thì số vừa gõ là số dùng được', async ({ page, browser }) => {
  test.setTimeout(170_000);
  const { home, codes } = await centerWithCodes(page, 1);
  const kid = await newDevice(browser);
  const name = await signUp(kid, home, codes[0]!);
  const email = await addParentEmail(kid, home);
  await signOut(kid, home);

  await kid.goto(`${home}/`);
  await kid.getByRole('button', { name: 'Bé', exact: true }).click();
  await kid.getByRole('button', { name: 'Em quên mật khẩu' }).click();
  await kid.getByLabel('Tên đăng nhập').fill(name);
  await kid.getByRole('button', { name: 'Tiếp tục' }).click();
  await kid.getByLabel('Mã 6 số').fill(latestOtp(email, 'child-password-otp'));
  const field = kid.getByLabel('Mật khẩu mới (6 số)');
  const button = kid.getByRole('button', { name: 'Đặt mật khẩu và vào học' });
  /** Bấm rồi đợi form mở lại sau lỗi. */
  const submitAndFail = async () => {
    await button.click();
    await expect(errorBox(kid)).toBeVisible();
    await expect(button).toBeEnabled();
  };

  // Số thứ nhất: server đặt rồi, câu trả lời mất.
  await kid.route('**/api/student/auth/password/reset', (route) => loseAnswer(route, kid.context()), { times: 1 });
  await field.fill('730164');
  const failed = kid.waitForEvent('requestfailed', (r) => r.url().endsWith('/password/reset'));
  await button.click();
  await failed;
  await expect(button).toBeEnabled();

  // Gõ số khác, mà bước đổi sang số đó chưa tới server: chưa được coi là đã vào, kể cả khi tải lại trang.
  await field.fill('615208');
  await kid.route('**/api/student/password', (route) => route.fulfill({ status: 502, body: '' }), { times: 1 });
  const refused = kid.waitForResponse((r) => r.url().endsWith('/api/student/password'));
  await submitAndFail();
  await refused;
  expect(await me(kid, home)).toBeNull();

  // Lần này đổi được nhưng câu trả lời mất: bấm lại phải thử cả số đó.
  await kid.route('**/api/student/password', (route) => loseAnswer(route, kid.context()), { times: 1 });
  const lostChange = kid.waitForEvent('requestfailed', (r) => r.url().endsWith('/api/student/password'));
  await button.click();
  await lostChange;
  await expect(button).toBeEnabled();
  expect(await me(kid, home)).toBeNull();
  await button.click();
  await expect(button).toHaveCount(0);
  await expectPasswordWorks(kid, home, name, '615208');
});

test('quên mật khẩu: đường thường sau khi mất câu trả lời đổi sang đúng số vừa gõ', async ({ page, browser }) => {
  test.setTimeout(150_000);
  const { home, codes } = await centerWithCodes(page, 1);
  const kid = await newDevice(browser);
  const name = await signUp(kid, home, codes[0]!);
  const email = await addParentEmail(kid, home);
  await signOut(kid, home);
  await kid.goto(`${home}/`);
  await kid.getByRole('button', { name: 'Bé', exact: true }).click();
  await kid.getByRole('button', { name: 'Em quên mật khẩu' }).click();
  await kid.getByLabel('Tên đăng nhập').fill(name);
  await kid.getByRole('button', { name: 'Tiếp tục' }).click();
  await kid.getByLabel('Mã 6 số').fill(latestOtp(email, 'child-password-otp'));
  const button = kid.getByRole('button', { name: 'Đặt mật khẩu và vào học' });
  await kid.route('**/api/student/auth/password/reset', (route) => loseAnswer(route, kid.context()), { times: 1 });
  await kid.getByLabel('Mật khẩu mới (6 số)').fill('730164');
  const failed = kid.waitForEvent('requestfailed', (r) => r.url().endsWith('/password/reset'));
  await button.click();
  await failed;
  await kid.getByLabel('Mật khẩu mới (6 số)').fill('615208');
  await button.click();
  await expect(button).toHaveCount(0);
  await expectPasswordWorks(kid, home, name, '615208');
});

test('màn chặn: đổi mà mất câu trả lời rồi gõ số khác thì số vừa gõ là số dùng được', async ({ page, browser }) => {
  test.setTimeout(170_000);
  const { home, origin, codes } = await centerWithCodes(page, 1);
  const kid = await newDevice(browser);
  const name = await signUp(kid, home, codes[0]!);
  const studentId = (await me(kid, home))!.student.id;
  await signOut(kid, home);
  const temp = await teacherReset(page, origin, studentId);
  await kidSignIn(kid, home, name, temp);
  const gate = kid.getByRole('heading', { name: 'Đặt mật khẩu mới' });
  const field = kid.getByLabel('Mật khẩu mới (6 số)');
  const button = kid.getByRole('button', { name: 'Lưu mật khẩu' });
  await expect(gate).toBeVisible();
  /** Server làm xong rồi mất câu trả lời, chỉ với lần đổi TỪ `current`. */
  const loseChangeFrom = async (current: string) => {
    await kid.route('**/api/student/password', (route) =>
      (route.request().postDataJSON() as { currentPassword: string }).currentPassword === current ? loseAnswer(route) : route.continue(),
    );
  };
  const submitAndLose = async (password: string) => {
    await field.fill(password);
    // Có hạn: không có lần đổi nào bị mất thì đỏ ngay ở đây.
    const failed = kid.waitForEvent('requestfailed', { predicate: (r) => r.url().endsWith('/api/student/password'), timeout: 15_000 });
    await button.click();
    await failed;
    await expect(button).toBeEnabled();
    await expect(gate).toBeVisible();
    await kid.unroute('**/api/student/password');
  };

  await loseChangeFrom(temp);
  await submitAndLose('730164');
  // Gõ số khác; bước đổi tiếp sang số đó cũng làm xong mà mất câu trả lời.
  await loseChangeFrom('730164');
  await submitAndLose('615208');
  // Gõ số thứ ba: phải nhớ cả hai số trước mới vào được bằng số đang giữ rồi đổi sang số này.
  await field.fill('502917');
  await button.click();
  await expect(gate).toHaveCount(0);
  await expectPasswordWorks(kid, home, name, '502917');
});

test('màn chặn: số đã nhớ không còn đúng vì đã đổi ở nơi khác thì cho qua', async ({ page, browser }) => {
  test.setTimeout(150_000);
  const { home, origin, codes } = await centerWithCodes(page, 1);
  const kid = await newDevice(browser);
  const name = await signUp(kid, home, codes[0]!);
  const studentId = (await me(kid, home))!.student.id;
  await signOut(kid, home);
  const temp = await teacherReset(page, origin, studentId);
  await kidSignIn(kid, home, name, temp);
  const gate = kid.getByRole('heading', { name: 'Đặt mật khẩu mới' });
  await expect(gate).toBeVisible();
  // Lần gửi này không tới server.
  await kid.route('**/api/student/password', (route) => route.abort(), { times: 1 });
  await kid.getByLabel('Mật khẩu mới (6 số)').fill('730164');
  await kid.getByRole('button', { name: 'Lưu mật khẩu' }).click();
  await expect(errorBox(kid)).toBeVisible();
  const elsewhere = await kid.request.post(`${home}/api/student/password`, { headers: { Origin: home }, data: { currentPassword: temp, password: '502917' } });
  expect(elsewhere.ok(), `đổi: ${elsewhere.status()}`).toBeTruthy();
  await kid.getByLabel('Mật khẩu mới (6 số)').fill('615208');
  await kid.getByRole('button', { name: 'Lưu mật khẩu' }).click();
  await expect(gate).toHaveCount(0);
  await expect(errorBox(kid)).toHaveCount(0);
  await expectPasswordWorks(kid, home, name, '502917');
});

test('tab khác đã đăng nhập bé khác: màn chặn không gỡ cờ của bé cũ và không đổi mật khẩu của ai', async ({ page, browser }) => {
  test.setTimeout(150_000);
  const { home, origin, codes } = await centerWithCodes(page, 2);
  const kid = await newDevice(browser);
  const first = await signUp(kid, home, codes[0]!);
  const firstId = (await me(kid, home))!.student.id;
  await signOut(kid, home);
  const second = await signUp(await newDevice(browser), home, codes[1]!);
  const temp = await teacherReset(page, origin, firstId);
  await kidSignIn(kid, home, first, temp);
  const gate = kid.getByRole('heading', { name: 'Đặt mật khẩu mới' });
  await expect(gate).toBeVisible();

  const login = (password: string, username: string) => kid.request.post(`${home}/api/student/auth/login`, { headers: { Origin: home }, data: { username, password } });
  expect((await login(PASSWORD, second)).ok()).toBeTruthy();
  await kid.getByLabel('Mật khẩu mới (6 số)').fill('730164');
  await kid.getByRole('button', { name: 'Lưu mật khẩu' }).click();
  await expect(gate).toHaveCount(0);
  await kid.locator('a[href="/me"]:visible').first().click();
  await expect(kid.getByText(second).first()).toBeVisible();
  await expect(kid.getByText(first)).toHaveCount(0);
  expect(mustChangePassword(firstId)).toBe(true);
  expect((await login(temp, first)).ok()).toBeTruthy();
  expect((await login(PASSWORD, second)).ok()).toBeTruthy();
});

test('đang tạo tài khoản mà `me` tự hỏi lại: form còn nguyên, kể cả khi cookie đã tới mà câu trả lời mất', async ({ page, browser }) => {
  test.setTimeout(150_000);
  const { home, codes } = await centerWithCodes(page, 1);
  const kid = await newDevice(browser);
  await openSignUp(kid, home, codes[0]!);
  const name = username();
  // `route.fetch` ghi cookie phiên vào trình duyệt rồi mới bỏ câu trả lời.
  await kid.route('**/api/student/auth/register', (route) => loseAnswer(route), { times: 1 });
  await fillSignUp(kid, name);
  await expect(errorBox(kid)).toBeVisible();
  expect((await me(kid, home))?.student.username).toBe(name);
  await refetchMe(kid);
  await expect(kid.getByRole('heading', { name: 'Tạo tài khoản' })).toBeVisible();
  await expect(kid.getByLabel('Tên đăng nhập')).toHaveValue(name);
  await kid.getByRole('button', { name: 'Tạo tài khoản', exact: true }).click();
  await expect(kid.getByRole('definition').filter({ hasText: name })).toBeVisible();
  await expect(kid.getByRole('definition').filter({ hasText: PASSWORD })).toBeVisible();
});

test('`me` hỏi lại ở nền bị lỗi không gỡ form đang gõ; chưa hỏi được lần nào thì không hiện form đăng nhập', async ({ page, browser }) => {
  test.setTimeout(150_000);
  const { home, codes } = await centerWithCodes(page, 1);
  const kid = await newDevice(browser);
  const down = () => kid.route('**/api/student/auth/me', (route) => route.fulfill({ status: 502, body: '' }));
  const up = () => kid.unroute('**/api/student/auth/me');

  for (const path of [`/activate?code=${codes[0]!}`, '/']) {
    await kid.goto(`${home}${path}`);
    await kid.getByRole('button', { name: 'Bé', exact: true }).click();
    await kid.getByRole('button', { name: 'Em quên mật khẩu' }).click();
    await kid.getByLabel('Tên đăng nhập').fill('dangnhapdo');
    await down();
    await refetchMe(kid);
    await expect(kid.getByRole('heading', { name: 'Quên mật khẩu' }), path).toBeVisible();
    await expect(kid.getByLabel('Tên đăng nhập'), path).toHaveValue('dangnhapdo');
    await up();
  }

  // Lần hỏi đầu đã lỗi: báo và cho thử lại.
  for (const path of ['/', '/activate']) {
    await down();
    await kid.goto(`${home}${path}`);
    const retry = kid.getByRole('button', { name: 'Thử lại' });
    await expect(retry, path).toBeVisible();
    await expect(kid.getByRole('button', { name: 'Bé', exact: true }), path).toHaveCount(0);
    await up();
    await retry.click();
    await expect(kid.getByRole('button', { name: 'Bé', exact: true }), path).toBeVisible();
  }
});

test('phụ huynh tạo đăng nhập cho con, con vào ở trình duyệt khác; đặt lại mật khẩu rồi tắt', async ({ page, browser }) => {
  test.setTimeout(150_000);
  const { student: parent, home, email } = await studentWithCourse(page, browser, 1);
  await parent.goto(`${home}/parent`);
  await parent.getByRole('button', { name: 'Gửi mã xác minh' }).click();
  await parent.getByLabel('Mã xác minh 6 số').fill(latestOtp(email, 'parent-pin-otp'));
  await parent.getByLabel('PIN mới (4 số)').fill('4827');
  await parent.getByLabel('Nhập lại PIN').fill('4827');
  await parent.getByRole('button', { name: 'Lưu PIN' }).click();

  // Phụ huynh mới được mời tạo đăng nhập; hồ sơ các con nằm trên tổng quan.
  const invite = parent.getByRole('heading', { name: 'Tạo đăng nhập cho con' });
  await expect(invite).toBeVisible();
  const family = parent.getByRole('region', { name: 'Hồ sơ của các con' });
  expect((await family.boundingBox())!.y).toBeLessThan((await parent.getByText('Bài học xong').boundingBox())!.y);
  await invite.locator('..').getByRole('button', { name: 'Tạo đăng nhập' }).click();
  await expect(invite).toHaveCount(0);

  const form = family.locator('form').filter({ has: parent.getByLabel('Tên đăng nhập') });
  await expect(form.getByLabel('Tên đăng nhập')).toHaveValue(/^[a-z]+\d{4}$/);
  const name = username();
  await form.getByLabel('Tên đăng nhập').fill(name);
  await form.getByLabel('Mật khẩu (6 số)', { exact: true }).fill(PASSWORD);
  // Form khoá khi đang gửi; màn chép lại hiện thứ đã gửi, không phải thứ đang nằm trong ô.
  const release = await hold(parent, '/api/student/parent/family/children/*/login');
  await form.getByRole('button', { name: 'Tạo đăng nhập' }).click();
  await expect(form.getByLabel('Tên đăng nhập')).toBeDisabled();
  await form.locator('fieldset').evaluate((fieldset: HTMLFieldSetElement) => (fieldset.disabled = false));
  await form.getByLabel('Mật khẩu (6 số)', { exact: true }).fill('111222');
  release();
  await expect(family.getByRole('definition').filter({ hasText: name })).toBeVisible();
  await expect(family.getByRole('definition').filter({ hasText: PASSWORD })).toBeVisible();
  await family.getByRole('button', { name: 'Đã chép xong' }).click();
  await expect(family.getByText(`Tên đăng nhập: ${name}`)).toBeVisible();
  const stored = await parent.evaluate(() => JSON.stringify({ ...localStorage, ...sessionStorage }));
  expect(stored).not.toContain(PASSWORD);
  // Đã có đăng nhập thì không mời lại.
  await parent.reload();
  await expect(family.getByText(`Tên đăng nhập: ${name}`)).toBeVisible();
  await expect(invite).toHaveCount(0);

  const kid = await newDevice(browser);
  await kidSignIn(kid, home, name, PASSWORD);
  await expect(kid.getByRole('button', { name: 'Đăng nhập', exact: true })).toHaveCount(0);
  expect((await me(kid, home))?.student.username).toBe(name);

  const fresh = '573920';
  await family.getByRole('button', { name: 'Đặt lại mật khẩu' }).click();
  await family.getByLabel('Mật khẩu (6 số)', { exact: true }).fill(fresh);
  await family.getByRole('button', { name: 'Lưu mật khẩu' }).click();
  await expect(family.getByRole('definition').filter({ hasText: fresh })).toBeVisible();
  await family.getByRole('button', { name: 'Đã chép xong' }).click();
  const probe = await newDevice(browser);
  const login = (password: string) => probe.request.post(`${home}/api/student/auth/login`, { headers: { Origin: home }, data: { username: name, password } });
  expect((await login(PASSWORD)).status()).toBe(400);
  expect((await login(fresh)).ok()).toBeTruthy();

  // Tắt: hỏi lại, bấm "Huỷ" thì giữ nguyên.
  parent.once('dialog', (dialog) => dialog.dismiss());
  await family.getByRole('button', { name: 'Tắt đăng nhập' }).click();
  expect((await login(fresh)).ok()).toBeTruthy();
  let asked = '';
  parent.once('dialog', (dialog) => {
    asked = dialog.message();
    void dialog.accept();
  });
  await family.getByRole('button', { name: 'Tắt đăng nhập' }).click();
  await expect(family.getByRole('status').filter({ hasText: 'Đã tắt đăng nhập bằng tên.' })).toBeVisible();
  expect(asked).toContain('đăng xuất ở các máy khác');
  await expect(family.getByRole('button', { name: 'Tạo đăng nhập' })).toBeVisible();
  expect((await login(fresh)).status()).toBe(400);
  expect(await parent.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});

test('giáo viên đặt lại mật khẩu từ danh sách học sinh, bé đăng nhập và phải đổi', async ({ page, browser }) => {
  test.setTimeout(150_000);
  const { origin, home, codes } = await centerWithCodes(page, 1);
  const kid = await newDevice(browser);
  const name = await signUp(kid, home, codes[0]!);
  const id = (await me(kid, home))!.student.id;

  await page.goto(`${origin}/admin/students`);
  await page.getByRole('button', { name: 'Đặt lại mật khẩu', exact: true }).click();
  const ask = page.getByRole('dialog', { name: 'Đặt lại mật khẩu đăng nhập?' });
  await expect(ask).toContainText(name);
  // Câu trả lời mất sau khi server đã đặt: bấm lại ra mật khẩu MỚI NHẤT, dùng được.
  await page.route('**/api/admin/students/*/login/reset', (route) => loseAnswer(route), { times: 1 });
  await ask.getByRole('button', { name: 'Đặt lại', exact: true }).click();
  await expect(ask.getByRole('alert')).toBeVisible();
  await ask.getByRole('button', { name: 'Đặt lại', exact: true }).click();
  const shown = page.getByRole('dialog', { name: 'Mật khẩu tạm' });
  await expect(shown.getByRole('definition').filter({ hasText: name })).toBeVisible();
  await expect(shown).toContainText('phải đặt mật khẩu mới');
  const temp = (await shown.getByRole('definition').nth(1).innerText()).trim();
  expect(temp).toMatch(/^\d{6}$/);
  // Bấm ra ngoài không đóng; đóng hộp là mất.
  await page.mouse.click(2, 2);
  await expect(shown).toBeVisible();
  await shown.getByRole('button', { name: 'Đã chép, đóng' }).click();
  await expect(page.getByRole('dialog')).toHaveCount(0);
  await expect(page.getByText(temp)).toHaveCount(0);
  expect(mustChangePassword(id)).toBe(true);

  const other = await newDevice(browser);
  await kidSignIn(other, home, name, temp);
  const gate = other.getByRole('heading', { name: 'Đặt mật khẩu mới' });
  await expect(gate).toBeVisible();
  await other.getByLabel('Mật khẩu mới (6 số)').fill('573920');
  await other.getByRole('button', { name: 'Lưu mật khẩu' }).click();
  await expect(gate).toHaveCount(0);
  expect(mustChangePassword(id)).toBe(false);
});

test('phụ huynh đang nhập mã thì chuyển sang tạo tài khoản: câu trả lời muộn không đưa máy vào tài khoản phụ huynh', async ({ page, browser }) => {
  test.setTimeout(120_000);
  const { home, codes } = await centerWithCodes(page, 1);
  const email = `${unique('ph')}@example.com`;
  const kid = await newDevice(browser);
  await kid.goto(`${home}/activate?code=${codes[0]!}`);
  await kid.getByLabel('Email').fill(email);
  await kid.getByRole('button', { name: 'Gửi mã OTP' }).click();
  await kid.getByLabel('Mã 6 số').fill(latestOtp(email, 'student-otp'));
  // Giữ request TRƯỚC khi tới server rồi cho đi tiếp nguyên vẹn, như test "rời form đăng nhập".
  let release!: () => void;
  const released = new Promise<void>((resolve) => (release = resolve));
  let asked!: () => void;
  const sent = new Promise<void>((resolve) => (asked = resolve));
  await kid.route(
    '**/api/student/auth/otp/verify',
    async (route) => {
      asked();
      await released;
      await route.continue().catch(() => undefined);
    },
    { times: 1 },
  );
  await kid.getByRole('button', { name: 'Đăng nhập', exact: true }).click();
  await sent;
  await kid.getByRole('button', { name: 'Em chưa có tài khoản' }).click();
  release();
  await kid.waitForTimeout(2_000);
  await expect(kid.getByRole('heading', { name: 'Tạo tài khoản' })).toBeVisible();
  expect(await me(kid, home)).toBeNull();
});

test('phụ huynh đặt lại mật khẩu của hồ sơ đang mở rồi rời màn khi request còn bay: máy vẫn đăng nhập', async ({ page, browser }) => {
  test.setTimeout(150_000);
  const { student: parent, home, email } = await studentWithCourse(page, browser, 1);
  await parent.goto(`${home}/parent`);
  await parent.getByRole('button', { name: 'Gửi mã xác minh' }).click();
  await parent.getByLabel('Mã xác minh 6 số').fill(latestOtp(email, 'parent-pin-otp'));
  await parent.getByLabel('PIN mới (4 số)').fill('4827');
  await parent.getByLabel('Nhập lại PIN').fill('4827');
  await parent.getByRole('button', { name: 'Lưu PIN' }).click();
  await parent.getByRole('button', { name: 'Để sau' }).click();
  const family = parent.getByRole('region', { name: 'Hồ sơ của các con' });
  await family.getByRole('button', { name: 'Tạo đăng nhập' }).click();
  await family.getByLabel('Mật khẩu (6 số)', { exact: true }).fill(PASSWORD);
  await family.locator('form').getByRole('button', { name: 'Tạo đăng nhập' }).click();
  await family.getByRole('button', { name: 'Đã chép xong' }).click();
  const id = (await me(parent, home))!.student.id;

  await family.getByRole('button', { name: 'Đặt lại mật khẩu' }).click();
  await family.getByLabel('Mật khẩu (6 số)', { exact: true }).fill('573920');
  // Không chặn ở trình duyệt: server đợi khoá dòng rồi mới thu hồi phiên cũ và trả cookie phiên mới.
  const unlock = await lockStudent(id);
  try {
    await family.getByRole('button', { name: 'Lưu mật khẩu' }).click();
    await expect.poll(waitingOnLock).toBeGreaterThan(0);
    // Rời màn bằng link trong app (không tải lại trang).
    await parent.locator('a[href$="/overview?from=parent"]').first().click();
    await expect(parent).toHaveURL(/\/overview\?from=parent$/);
  } finally {
    await unlock();
  }
  await expect.poll(waitingOnLock).toBe(0);
  await parent.waitForTimeout(2_000);
  // Bỏ riêng access cookie: còn đăng nhập hay không là do refresh token mà trình duyệt đang giữ.
  await parent.context().clearCookies({ name: 'moov_st' });
  await parent.goto(`${home}/me`);
  await expect(parent.getByRole('button', { name: 'Đăng xuất' })).toBeVisible();
  expect((await me(parent, home))?.student.id).toBe(id);
});

test('mất mạng ở màn đặt mật khẩu mới, bấm Đăng xuất: hiện lỗi và bấm lại được', async ({ page, browser }) => {
  test.setTimeout(150_000);
  const { home, origin, codes } = await centerWithCodes(page, 1);
  const kid = await newDevice(browser);
  const name = await signUp(kid, home, codes[0]!);
  const studentId = (await me(kid, home))!.student.id;
  await signOut(kid, home);
  const temp = await teacherReset(page, origin, studentId);
  await kidSignIn(kid, home, name, temp);
  const gate = kid.getByRole('heading', { name: 'Đặt mật khẩu mới' });
  await expect(gate).toBeVisible();

  await kid.context().setOffline(true);
  const out = kid.getByRole('button', { name: 'Đăng xuất' });
  await out.click();
  await expect(errorBox(kid)).toBeVisible();
  await expect(out).toBeEnabled();
  await expect(gate).toBeVisible();
  await kid.context().setOffline(false);
  await out.click();
  await expect(kid.getByRole('button', { name: 'Bố mẹ', exact: true })).toBeVisible();
  expect(await me(kid, home)).toBeNull();
});
