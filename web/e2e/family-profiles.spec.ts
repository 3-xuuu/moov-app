import { expect, test, type Page } from '@playwright/test';
import { latestOtp, resetRateLimits, setSetting, settingValue } from './devDb';
import { studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

const PIN = '4827';

/** Đặt PIN phụ huynh bằng OTP (cùng luồng với parent.spec) rồi dừng ở tổng quan. */
async function setParentPin(student: Page, home: string, email: string) {
  await student.goto(`${home}/parent`);
  await student.getByRole('button', { name: 'Gửi mã xác minh' }).click();
  await student.getByLabel('Mã xác minh 6 số').fill(latestOtp(email, 'parent-pin-otp'));
  await student.getByLabel('PIN mới (4 số)').fill(PIN);
  await student.getByLabel('Nhập lại PIN').fill(PIN);
  await student.getByRole('button', { name: 'Lưu PIN' }).click();
  await expect(student.getByRole('heading', { name: 'Con học thế nào?' })).toBeVisible();
}

async function signInWithOtp(student: Page, home: string, email: string) {
  // Cùng email vừa nhận OTP ở bước kích hoạt: bỏ thời gian chờ gửi lại để đăng nhập ngay.
  resetRateLimits();
  await student.goto(`${home}/`);
  await student.getByLabel('Email', { exact: true }).fill(email);
  await student.getByRole('button', { name: 'Gửi mã OTP' }).click();
  await student.getByLabel('Mã 6 số').fill(latestOtp(email));
  await student.getByRole('button', { name: 'Đăng nhập', exact: true }).click();
}

test('gia đình: một email, hai hồ sơ con; chọn con sau OTP, tiến độ tách nhau, đổi con cần PIN, máy riêng của con', async ({ page, browser }) => {
  const original = settingValue('family.pick_without_pin_minutes');
  try {
    const { student, home, email } = await studentWithCourse(page, browser, 1);
    await setParentPin(student, home, email);

    // Thêm hồ sơ con thứ hai ở chế độ phụ huynh; tên 2 ký tự trở lên, liên hệ trong tên bị từ chối.
    await expect(student.getByRole('heading', { name: 'Hồ sơ của các con' })).toBeVisible();
    await student.getByRole('button', { name: 'Thêm hồ sơ con' }).click();
    await student.getByLabel('Tên của con').fill('bi@example.com');
    await student.getByRole('button', { name: 'Lưu', exact: true }).click();
    await expect(student.getByText('Tên của con dài 2 đến 30 ký tự')).toBeVisible();
    await student.getByLabel('Tên của con').fill('Bi');
    await student.getByRole('button', { name: 'Lưu', exact: true }).click();
    await expect(student.getByText('Bi', { exact: true })).toBeVisible();

    // Đăng xuất rồi đăng nhập lại bằng OTP: hai hồ sơ, KHÔNG vào thẳng.
    await student.goto(`${home}/me`);
    await student.getByRole('button', { name: 'Đăng xuất' }).click();
    await signInWithOtp(student, home, email);
    await expect(student.getByRole('heading', { name: 'Ai đang học nào?' })).toBeVisible();
    await expect(student.getByRole('button', { name: /Bạn nhỏ 1/ })).toBeVisible();

    // Chọn Bi (trong cửa sổ sau OTP, chưa cần PIN): Bi chưa có khoá nào, tiến độ của hồ sơ đầu không lẫn sang.
    await student.getByRole('button', { name: 'Bi' }).click();
    await expect(student.getByRole('heading', { name: 'Ai đang học nào?' })).toHaveCount(0);
    await student.goto(`${home}/map`);
    await student.getByRole('button', { name: 'Vào bản đồ học' }).click();
    await expect(student.getByText('Em chưa có khoá học nào để mở bản đồ.')).toBeVisible();

    // Hết cửa sổ không-PIN: đổi hồ sơ ở menu Em đòi PIN của cả nhà; sai PIN bị từ chối, đúng PIN vào hồ sơ đầu.
    setSetting('family.pick_without_pin_minutes', '0');
    await student.goto(`${home}/me`);
    await student.getByRole('button', { name: 'Đổi hồ sơ' }).click();
    await student.getByRole('button', { name: /Bạn nhỏ 1/ }).click();
    await student.getByLabel('PIN phụ huynh (4 số) để đổi hồ sơ').fill('0000');
    await student.getByRole('button', { name: 'Vào học' }).click();
    await expect(student.getByText('PIN không đúng')).toBeVisible();
    await student.getByLabel('PIN phụ huynh (4 số) để đổi hồ sơ').fill(PIN);
    // Đổi hồ sơ xong trang tải lại một lần (bỏ dữ liệu của hồ sơ cũ khỏi bộ nhớ đệm): chờ nó rồi mới đi tiếp.
    await Promise.all([student.waitForEvent('load'), student.getByRole('button', { name: 'Vào học' }).click()]);
    await student.goto(`${home}/map`);
    await expect(student.getByRole('link', { name: 'Bắt đầu học' })).toBeVisible();

    // Máy riêng của con: sau đó máy này không còn danh sách hồ sơ của gia đình để đổi.
    await unlockParent(student, home);
    await student.getByRole('button', { name: 'Đặt máy này là máy riêng của con' }).click();
    await expect(student.getByText('Xong: máy này chỉ học bằng hồ sơ hiện tại.')).toBeVisible();
    const profiles = await student.request.get(`${home}/api/student/auth/profiles`);
    expect(profiles.status()).toBe(401);
  } finally {
    setSetting('family.pick_without_pin_minutes', original);
  }
});

/** Mở khoá chế độ phụ huynh bằng PIN đã đặt (phiên phụ huynh theo từng hồ sơ nên hồ sơ vừa đổi phải mở lại). */
async function unlockParent(student: Page, home: string) {
  await student.goto(`${home}/parent`);
  const heading = student.getByRole('heading', { name: 'Con học thế nào?' });
  const pinField = student.getByLabel('Mã PIN phụ huynh');
  // Trang đang tải: chờ tới khi thấy hoặc tổng quan (còn mở khoá) hoặc ô PIN, rồi mới quyết định.
  await heading.or(pinField).first().waitFor();
  if (await pinField.isVisible()) {
    await pinField.fill(PIN);
    await student.getByRole('button', { name: 'Mở khu phụ huynh' }).click();
  }
  await expect(heading).toBeVisible();
}
