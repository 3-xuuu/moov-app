import { expect, test, type Browser, type BrowserContext, type Page } from '@playwright/test';
import { mkdirSync } from 'node:fs';
import { availableCodes, grantCredits, latestEmailLink, latestOtp, resetRateLimits, setSetting, settingValue } from './devDb';
import { adminUrl, login, ownerOfNewCenter, PASSWORD, signInAsMoovAdmin, unique, type Center } from './helpers';
import { studentWithCourse } from './studentFlow';

// Thông báo (Nhóm 17): đơn đã trả báo chủ trung tâm; trung tâm gửi cho học sinh, Moov gửi cho trung tâm, thu hồi; các đường bị chặn.
// Việc gửi là job nền (30 giây sau khi api lên, rồi 10 giây một lượt) nên các chỗ đợi "Đã gửi" cho 45 giây.
test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

const SENDING = { timeout: 45_000 };
const phone = () => test.info().project.name === 'phone';

const SHOTS = process.env.E2E_SHOTS;
/** Ảnh để người duyệt xem (chỉ khi đặt E2E_SHOTS): máy tính chụp ở 1440, điện thoại ở 390. */
async function shot(page: Page, name: string, fullPage = true): Promise<void> {
  if (!SHOTS) return;
  mkdirSync(SHOTS, { recursive: true });
  const before = page.viewportSize();
  const width = phone() ? 390 : 1440;
  await page.setViewportSize({ width, height: phone() ? 844 : 900 });
  await page.screenshot({ path: `${SHOTS}/${name}-${width}.png`, fullPage, animations: 'disabled' });
  if (before) await page.setViewportSize(before);
}

const noSideScroll = async (page: Page) => expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);

const home = (center: Center) => `http://${center.slug}.app.localhost:3000`;

async function api(page: Page, center: Center, path: string, data: unknown) {
  const res = await page.request.post(`${home(center)}/api/admin${path}`, { headers: { Origin: home(center) }, data });
  expect(res.ok(), `${path}: ${res.status()} ${await res.text()}`).toBeTruthy();
  return res.json();
}

/** Thêm một khoá một bài vào trung tâm, xuất bản. */
async function publishedCourse(page: Page, center: Center, title: string): Promise<string> {
  const course = await api(page, center, '/courses', { title });
  let tree = await api(page, center, `/courses/${course.id}/modules`, { title: 'Unit 1' });
  tree = await api(page, center, `/courses/${course.id}/modules/${tree.modules[0].id}/lessons`, { title: 'Bài 1', kind: 'STANDARD' });
  await api(page, center, `/courses/${course.id}/lessons/${tree.modules[0].lessons[0].id}/activities`, {
    type: 'MCQ',
    title: 'Q1',
    content: { prompt: [{ type: 'TEXT', markdown: 'Pick blue' }], options: [{ id: 'a', text: 'Blue', correct: true }, { id: 'b', text: 'Green' }] },
  });
  await api(page, center, `/courses/${course.id}/publish`, {});
  return course.id as string;
}

/** Một học sinh mới kích hoạt một mã của khoá `courseId` và đăng nhập. */
async function activatedStudent(page: Page, browser: Browser, center: Center, courseId: string): Promise<Page> {
  await api(page, center, '/code-batches', { courseId, quantity: 1, durationMonths: 3, validityFrom: 'ACTIVATION', requestId: crypto.randomUUID() });
  const code = availableCodes(center.slug).at(-1);
  const email = `${unique('hs')}@example.com`;
  const student = await (await browser.newContext({ locale: 'vi-VN', viewport: page.viewportSize() })).newPage();
  await student.goto(`${home(center)}/activate?code=${code}`);
  await student.getByLabel('Email', { exact: true }).fill(email);
  await student.getByRole('button', { name: 'Gửi mã' }).click();
  await student.getByLabel('Mã 6 số').fill(latestOtp(email));
  await student.getByRole('button', { name: 'Đăng nhập' }).click();
  await student.getByLabel(/Tôi đồng ý/).check();
  await student.getByRole('button', { name: 'Kích hoạt', exact: true }).click();
  await expect(student.getByRole('link', { name: 'Vào thế giới' })).toBeVisible();
  return student;
}

async function inviteTeacher(browser: Browser, owner: Page, center: Center): Promise<Page> {
  const email = `${unique('gv')}@example.com`;
  const invited = await owner.request.post(`${home(center)}/api/admin/members`, { headers: { Origin: home(center) }, data: { email, fullName: 'Cô Lan' } });
  expect(invited.status()).toBe(201);
  const page = await (await browser.newContext({ locale: 'vi-VN', viewport: owner.viewportSize() })).newPage();
  await page.goto(latestEmailLink(email, 'acceptUrl'));
  await page.getByLabel('Mật khẩu mới').fill(PASSWORD);
  await page.getByLabel('Nhập lại mật khẩu').fill(PASSWORD);
  await page.getByRole('button', { name: 'Nhận lời mời' }).click();
  await page.getByRole('link', { name: 'Đăng nhập' }).click();
  await login(page, email);
  await page.waitForURL(adminUrl(center.slug));
  return page;
}

const composeForm = (page: Page) => page.getByRole('form', { name: 'Soạn thông báo' });
const titleBox = (page: Page) => composeForm(page).getByRole('textbox', { name: 'Tiêu đề', exact: true });
const bodyBox = (page: Page) => composeForm(page).getByRole('textbox', { name: 'Nội dung', exact: true });
const courseSelect = (page: Page) => composeForm(page).getByRole('combobox', { name: 'Khoá học' });
const openConfirm = (page: Page) => composeForm(page).getByRole('button', { name: 'Gửi thông báo' }).click();
const confirmDialog = (page: Page) => page.getByRole('dialog', { name: 'Gửi thông báo này?' });
const sentRow = (page: Page, title: string) => page.getByRole('main').getByRole('listitem').filter({ hasText: title });

async function withdraw(page: Page, title: string) {
  await page.getByRole('button', { name: `Thu hồi: ${title}` }).click();
  const dialog = page.getByRole('dialog', { name: 'Thu hồi thông báo này?' });
  await expect(dialog).toContainText('Thông báo sẽ mất khỏi hộp thư của người nhận.');
  await expect(dialog).toContainText('Thông báo đẩy đã hiện trên máy thì không lấy lại được.');
  await dialog.getByRole('button', { name: 'Thu hồi', exact: true }).click();
  await expect(sentRow(page, title)).toContainText('Đã thu hồi');
  await expect(page.getByRole('button', { name: `Thu hồi: ${title}` })).toHaveCount(0);
}

test('phụ huynh đặt mua khoá và trả tiền: chủ trung tâm thấy chuông, mở đúng đơn', async ({ page, browser }) => {
  const center = await ownerOfNewCenter(page);
  grantCredits(center.slug, 5);
  const courseId = await publishedCourse(page, center, 'Khoá bán thử');
  const bank = await page.request.put(`${home(center)}/api/admin/payment-accounts/bank`, {
    headers: { Origin: home(center) },
    data: { bankCode: 'VCB', accountNumber: '0123456789', accountName: 'TRUNG TAM E2E' },
  });
  expect(bank.ok(), await bank.text()).toBeTruthy();
  await api(page, center, '/shop/products', { sku: 'N4-1', kind: 'SINGLE', name: 'Gói thử', durationMonths: 6, priceVnd: 599000, active: true, courseIds: [courseId] });

  const parent = await (await browser.newContext({ locale: 'vi-VN', viewport: page.viewportSize() })).newPage();
  await parent.goto(`${home(center)}/buy`);
  await parent.getByLabel('Email phụ huynh').fill('phuhuynh.n4@example.com');
  await parent.getByLabel(/Tôi đồng ý/).check();
  await parent.getByRole('button', { name: /^Chuyển khoản \d/ }).click();
  await expect(parent).toHaveURL(/\/buy\/orders\/[0-9a-f-]{36}$/);
  const orderId = parent.url().split('/').at(-1);
  await api(page, center, `/shop/orders/${orderId}/mark-paid`, {});

  await page.goto(adminUrl(center.slug));
  const bell = page.getByRole(phone() ? 'link' : 'button', { name: /^Thông báo, \d+ chưa đọc$/ });
  await expect(bell).toBeVisible();
  await bell.click();
  const paid = page.getByText('Có đơn mua khoá đã trả tiền').first();
  await expect(paid).toBeVisible();
  await paid.click();
  await expect(page).toHaveURL(adminUrl(center.slug, '/shop'));
  await expect(page.getByRole('main')).toContainText('Gói thử');
});

test('giáo viên gửi một khoá: em trong khoá thấy tên trung tâm, em khoá khác không thấy; thu hồi thì mất', async ({ page, browser }) => {
  test.setTimeout(180_000);
  const { center, student, courseId } = await studentWithCourse(page, browser, 1);
  const otherCourse = await publishedCourse(page, center, 'Khoá khác');
  const outsider = await activatedStudent(page, browser, center, otherCourse);
  const teacher = await inviteTeacher(browser, page, center);
  // Em thấy tên APP, không phải tên trung tâm: khung xem trước phải nói đúng tên đó.
  const branding = await page.request.put(`${home(center)}/api/admin/branding`, { headers: { Origin: home(center) }, data: { appName: 'Nhà Học Vui', hideMoovBadge: false } });
  expect(branding.ok(), await branding.text()).toBeTruthy();

  await teacher.goto(adminUrl(center.slug, '/announcements'));
  // Giáo viên không có lựa chọn "cả trung tâm": chỉ chọn khoá.
  await expect(courseSelect(teacher)).toBeVisible();
  await expect(teacher.getByRole('radio')).toHaveCount(0);
  await courseSelect(teacher).selectOption(courseId);
  const title = 'Nghỉ học thứ Sáu';
  const body = 'Thứ Sáu lớp nghỉ.\nTuần sau học bù nhé 🎈';
  await titleBox(teacher).fill(title);
  await bodyBox(teacher).fill(body);
  await expect(teacher.getByRole('region', { name: 'Em sẽ thấy thế này' })).toContainText('Từ Nhà Học Vui');
  await expect(teacher.getByRole('region', { name: 'Em sẽ thấy thế này' })).toContainText('Tuần sau học bù nhé');
  await noSideScroll(teacher);
  await shot(teacher, 'center-compose');

  await openConfirm(teacher);
  const dialog = confirmDialog(teacher);
  await expect(dialog).toContainText('Khoá Cambridge Movers: 1 em còn hạn học sẽ nhận.');
  await shot(teacher, 'center-confirm', false);
  await dialog.getByRole('button', { name: 'Gửi cho 1 em' }).click();
  await expect(teacher.getByText('Đang gửi. Xem tiến độ ở danh sách bên dưới.')).toBeVisible();
  // Gửi xong: form trống, danh sách có dòng mới và tự cập nhật tới "Đã gửi".
  await expect(titleBox(teacher)).toHaveValue('');
  await expect(bodyBox(teacher)).toHaveValue('');
  await expect(sentRow(teacher, title)).toContainText('Khoá Cambridge Movers');
  await expect(sentRow(teacher, title)).toContainText('Đã tới 1 em', SENDING);
  await expect(sentRow(teacher, title).getByText('Đã gửi', { exact: true })).toBeVisible(SENDING);

  await student.goto(`${home(center)}/notifications`);
  const received = student.getByRole('main').getByRole('listitem').filter({ hasText: title });
  await expect(received).toContainText('Từ Nhà Học Vui');
  await expect(received).toContainText('Thứ Sáu lớp nghỉ.');
  await expect(received).not.toContainText('Cô Lan');
  await noSideScroll(student);
  await shot(student, 'student-list');
  // Bấm dòng không có đích: đánh dấu đã đọc, dòng vẫn còn.
  await received.getByRole('button').click();
  await expect(received.getByRole('button')).toHaveCount(0);

  await outsider.goto(`${home(center)}/notifications`);
  await expect(outsider.getByRole('heading', { name: 'Thông báo', exact: true })).toBeVisible();
  await expect(outsider.getByRole('button', { name: '30 ngày' })).toBeVisible();
  await expect(outsider.getByText(title)).toHaveCount(0);

  await withdraw(teacher, title);
  await student.reload();
  await expect(student.getByRole('heading', { name: 'Thông báo', exact: true })).toBeVisible();
  await expect(student.getByRole('button', { name: '30 ngày' })).toBeVisible();
  await expect(student.getByText(title)).toHaveCount(0);
});

test('không có ai nhận, chữ bị cấm, hết lượt trong ngày, gửi lỗi giữ chữ và gửi lại không gửi hai lần', async ({ page, browser }) => {
  test.setTimeout(180_000);
  const center = await ownerOfNewCenter(page);
  grantCredits(center.slug, 5);
  const courseId = await publishedCourse(page, center, 'Khoá có em');
  const emptyCourse = await publishedCourse(page, center, 'Khoá chưa có em');

  await page.goto(adminUrl(center.slug, '/announcements'));
  if (!phone()) await expect(page.getByRole('navigation').getByRole('link', { name: 'Gửi thông báo' })).toBeVisible();
  await expect(page.getByText('Chưa gửi thông báo nào.')).toBeVisible();
  // Chưa chọn gì: mỗi ô báo lỗi ngay cạnh ô, không mở hộp xác nhận.
  await openConfirm(page);
  await expect(composeForm(page).getByText('Chọn gửi cho ai.')).toBeVisible();
  await expect(composeForm(page).getByText('Cần ít nhất 3 ký tự.')).toHaveCount(2);
  await expect(confirmDialog(page)).toHaveCount(0);

  // Chưa có em nào: hộp xác nhận nói rõ và không cho gửi.
  await composeForm(page).getByRole('radio', { name: 'Cả trung tâm' }).check();
  await titleBox(page).fill('Chào cả nhà');
  await bodyBox(page).fill('Tuần này học bình thường.');
  await openConfirm(page);
  await expect(confirmDialog(page)).toContainText('Chưa có em nào còn hạn học ở trung tâm');
  await expect(confirmDialog(page).getByRole('button', { name: 'Gửi', exact: true })).toBeDisabled();
  await confirmDialog(page).getByRole('button', { name: 'Xem lại' }).click();

  const student = await activatedStudent(page, browser, center, courseId);
  await composeForm(page).getByRole('radio', { name: 'Một khoá học' }).check();
  await courseSelect(page).selectOption(emptyCourse);
  await openConfirm(page);
  await expect(confirmDialog(page)).toContainText('Khoá Khoá chưa có em chưa có em nào còn hạn học');
  await expect(confirmDialog(page).getByRole('button', { name: 'Gửi', exact: true })).toBeDisabled();
  await confirmDialog(page).getByRole('button', { name: 'Xem lại' }).click();
  // Đổi khoá: số của khoá trước không được hiện lại. Đếm lỗi thì không gửi được và có nút thử lại.
  await courseSelect(page).selectOption(courseId);
  await page.route('**/api/admin/announcements/audience-count', (route) => route.abort());
  await openConfirm(page);
  await expect(confirmDialog(page).getByRole('button', { name: 'Thử lại' })).toBeVisible();
  await expect(confirmDialog(page).getByRole('button', { name: 'Gửi', exact: true })).toBeDisabled();
  await page.unroute('**/api/admin/announcements/audience-count');
  await confirmDialog(page).getByRole('button', { name: 'Thử lại' }).click();
  await expect(confirmDialog(page).getByRole('button', { name: 'Gửi cho 1 em' })).toBeEnabled();
  await confirmDialog(page).getByRole('button', { name: 'Xem lại' }).click();

  // Số điện thoại trong nội dung: api từ chối, lỗi đứng cạnh ô nội dung, chữ còn nguyên.
  await bodyBox(page).fill('Gọi cô 0912 345 678 nhé');
  await openConfirm(page);
  await confirmDialog(page).getByRole('button', { name: 'Gửi cho 1 em' }).click();
  await expect(confirmDialog(page)).toHaveCount(0);
  await expect(bodyBox(page)).toBeFocused();
  await expect(bodyBox(page)).toHaveAttribute('aria-invalid', 'true');
  await expect(composeForm(page).getByRole('alert')).toContainText('số điện thoại');
  await expect(bodyBox(page)).toHaveValue('Gọi cô 0912 345 678 nhé');

  // Một bản khác đã gửi từ trước, để lát nữa thu hồi.
  await titleBox(page).fill('Bản gửi trước');
  await bodyBox(page).fill('Bản này sẽ bị thu hồi.');
  await openConfirm(page);
  await confirmDialog(page).getByRole('button', { name: 'Gửi cho 1 em' }).click();
  await expect(titleBox(page)).toHaveValue('');
  await composeForm(page).getByRole('radio', { name: 'Một khoá học' }).check();
  await courseSelect(page).selectOption(courseId);
  await titleBox(page).fill('Chào cả nhà');

  // Mất phản hồi sau khi api đã nhận: chữ còn, bấm gửi lại cùng requestId, chỉ có MỘT thông báo.
  const requests: string[] = [];
  let lose = true;
  await page.route(
    (url) => url.pathname === '/api/admin/announcements',
    async (route) => {
      if (route.request().method() !== 'POST') return route.continue();
      requests.push((route.request().postDataJSON() as { requestId: string }).requestId);
      if (!lose) return route.continue();
      lose = false;
      await route.fetch();
      return route.abort();
    },
  );
  await bodyBox(page).fill('Tuần này học bình thường.');
  await openConfirm(page);
  await confirmDialog(page).getByRole('button', { name: 'Gửi cho 1 em' }).click();
  await expect(confirmDialog(page)).toContainText('người nhận không bị nhận hai lần');
  // Đóng hộp, thu hồi một bản KHÁC rồi mở lại: vẫn là bản đó, cùng requestId.
  await confirmDialog(page).getByRole('button', { name: 'Xem lại' }).click();
  await withdraw(page, 'Bản gửi trước');
  await expect(titleBox(page)).toHaveValue('Chào cả nhà');
  await openConfirm(page);
  await confirmDialog(page).getByRole('button', { name: 'Gửi cho 1 em' }).click();
  await expect(titleBox(page)).toHaveValue('');
  expect(requests).toHaveLength(2);
  expect(requests[1]).toBe(requests[0]);
  await expect(sentRow(page, 'Chào cả nhà')).toHaveCount(1);
  await expect(sentRow(page, 'Chào cả nhà').getByText('Đã gửi', { exact: true })).toBeVisible(SENDING);
  await student.goto(`${home(center)}/notifications`);
  await expect(student.getByRole('main').getByRole('listitem').filter({ hasText: 'Chào cả nhà' })).toHaveCount(1);

  // Cùng chữ soạn lại sau khi đã gửi xong là một lần gửi mới (requestId mới), và lượt trong ngày đã hết thì báo trong hộp.
  const before = settingValue('announcement.center_per_day');
  try {
    setSetting('announcement.center_per_day', '1');
    await composeForm(page).getByRole('radio', { name: 'Cả trung tâm' }).check();
    await titleBox(page).fill('Chào cả nhà');
    await bodyBox(page).fill('Tuần này học bình thường.');
    await openConfirm(page);
    await confirmDialog(page).getByRole('button', { name: 'Gửi cho 1 em' }).click();
    await expect(confirmDialog(page).getByRole('alert')).toBeVisible();
    expect(requests[2]).not.toBe(requests[0]);
    await confirmDialog(page).getByRole('button', { name: 'Xem lại' }).click();
    await expect(titleBox(page)).toHaveValue('Chào cả nhà');
    await expect(sentRow(page, 'Chào cả nhà')).toHaveCount(1);
  } finally {
    setSetting('announcement.center_per_day', before);
  }

  // Chữ chưa gửi: bấm sang trang khác thì hỏi trước.
  let asked = '';
  page.once('dialog', (dialog) => {
    asked = dialog.message();
    void dialog.dismiss();
  });
  if (phone()) await page.getByRole('button', { name: 'Mở menu' }).click();
  await page.getByRole('link', { name: 'Học sinh', exact: true }).first().click();
  await expect.poll(() => asked).toContain('Thông báo đang soạn chưa gửi');
  await expect(page).toHaveURL(adminUrl(center.slug, '/announcements'));
});

test('Moov gửi một trung tâm bằng hai tiếng; trung tâm khác không thấy; thu hồi', async ({ page, browser }) => {
  test.setTimeout(180_000);
  const newContext = async (): Promise<BrowserContext> => browser.newContext({ locale: 'vi-VN', viewport: page.viewportSize() });
  const centerA = await (await newContext()).newPage();
  const a = await ownerOfNewCenter(centerA);
  const centerB = await (await newContext()).newPage();
  const b = await ownerOfNewCenter(centerB);

  await signInAsMoovAdmin(page);
  await page.goto('/moov-admin/announcements');
  const form = composeForm(page);
  await expect(form).toBeVisible();
  const vi = form.getByRole('group', { name: 'Tiếng Việt' });
  const en = form.getByRole('group', { name: /^Tiếng Anh/ });
  // Chưa điền: cả hai bản đều bắt buộc.
  await openConfirm(page);
  await expect(form.getByText('Chọn gửi cho trung tâm nào.')).toBeVisible();
  await expect(form.getByText('Cần ít nhất 3 ký tự.')).toHaveCount(4);

  // "Tất cả trung tâm" đứng khác hẳn một danh sách ngắn.
  const title = `Bảo trì ${unique('')}`;
  const titleEn = `Maintenance ${unique('')}`;
  await vi.getByRole('textbox', { name: 'Tiêu đề', exact: true }).fill(title);
  await vi.getByRole('textbox', { name: 'Nội dung', exact: true }).fill('Tối Chủ nhật hệ thống bảo trì.\nXem thêm https://app.moovpark.com');
  await en.getByRole('textbox', { name: 'Tiêu đề (tiếng Anh)' }).fill(titleEn);
  await en.getByRole('textbox', { name: 'Nội dung (tiếng Anh)' }).fill('Maintenance on Sunday night.');
  await form.getByRole('radio', { name: 'Tất cả trung tâm' }).check();
  await openConfirm(page);
  await expect(confirmDialog(page)).toContainText('Gửi cho TẤT CẢ trung tâm');
  await expect(confirmDialog(page).getByRole('button', { name: /^Gửi cho tất cả: \d+ người$/ })).toBeEnabled();
  await shot(page, 'moov-confirm-all', false);
  await confirmDialog(page).getByRole('button', { name: 'Xem lại' }).click();

  await form.getByRole('radio', { name: 'Chọn trung tâm' }).check();
  const search = form.getByRole('searchbox', { name: 'Tìm trung tâm theo tên hoặc địa chỉ' });
  await search.fill(a.slug);
  // Enter ở ô tìm không được mở hộp xác nhận.
  await search.press('Enter');
  await expect(confirmDialog(page)).toHaveCount(0);
  // Ô tìm lọc theo địa chỉ: chỉ còn đúng trung tâm A.
  await expect(form.getByRole('list', { name: 'Kết quả tìm trung tâm' }).getByRole('checkbox')).toHaveCount(1);
  await form.getByRole('checkbox', { name: new RegExp(a.slug) }).check();
  await expect(form.getByText('Đã chọn 1/200 trung tâm')).toBeVisible();
  await form.getByRole('button', { name: `Bỏ ${a.name}` }).click();
  await expect(form.getByText('Đã chọn 0/200 trung tâm')).toBeVisible();
  await form.getByRole('checkbox', { name: new RegExp(a.slug) }).check();
  await noSideScroll(page);
  await shot(page, 'moov-compose');
  await openConfirm(page);
  const dialog = confirmDialog(page);
  await expect(dialog).toContainText('1 trung tâm · 1 người');
  await expect(dialog).toContainText(a.name);
  await expect(dialog).toContainText('Chủ trung tâm và giáo viên nhận');
  await expect(dialog).not.toContainText('TẤT CẢ');
  await shot(page, 'moov-confirm', false);
  await dialog.getByRole('button', { name: 'Gửi cho 1 người' }).click();
  await expect(vi.getByRole('textbox', { name: 'Tiêu đề', exact: true })).toHaveValue('');
  await expect(sentRow(page, title)).toContainText(a.name);
  await expect(sentRow(page, title).getByText('Đã gửi', { exact: true })).toBeVisible(SENDING);

  await centerA.goto(adminUrl(a.slug, '/notifications'));
  const received = centerA.getByRole('main').getByRole('listitem').filter({ hasText: title });
  await expect(received).toContainText('Moov');
  await expect(received).toContainText('Tối Chủ nhật hệ thống bảo trì.');
  // Chữ là chữ: đường dẫn không thành link.
  await expect(received.getByRole('link')).toHaveCount(0);
  await noSideScroll(centerA);
  await shot(centerA, 'staff-inbox');

  // Ngôn ngữ giao diện khác tiếng Việt thấy bản tiếng Anh.
  await centerA.context().addCookies([{ name: 'NEXT_LOCALE', value: 'en', url: `http://${a.slug}.app.localhost:3000` }]);
  await centerA.reload();
  await expect(centerA.getByRole('main').getByRole('listitem').filter({ hasText: titleEn })).toContainText('Maintenance on Sunday night.');
  await expect(centerA.getByText(title)).toHaveCount(0);
  await centerA.context().addCookies([{ name: 'NEXT_LOCALE', value: 'vi', url: `http://${a.slug}.app.localhost:3000` }]);

  await centerB.goto(adminUrl(b.slug, '/notifications'));
  await expect(centerB.getByRole('heading', { level: 1, name: 'Thông báo' })).toBeVisible();
  await expect(centerB.getByText('Chưa có thông báo nào.')).toBeVisible();
  await expect(centerB.getByText(title)).toHaveCount(0);

  await withdraw(page, title);
  await centerA.reload();
  await expect(centerA.getByRole('heading', { level: 1, name: 'Thông báo' })).toBeVisible();
  await expect(centerA.getByText('Chưa có thông báo nào.')).toBeVisible();
  await expect(centerA.getByText(title)).toHaveCount(0);
});
