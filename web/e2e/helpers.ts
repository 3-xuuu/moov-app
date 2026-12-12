import { expect, type Page } from '@playwright/test';
import { crc32, deflateSync } from 'node:zlib';
import { latestEmailLink } from './devDb';

export const PASSWORD = 'e2e-password-123';

export function unique(prefix: string): string {
  return `${prefix}${Date.now().toString(36)}${Math.floor(Math.random() * 1e4)}`;
}

export function adminUrl(slug: string, path = ''): string {
  return `http://${slug}.app.localhost:3000/admin${path}`;
}

export type Center = { slug: string; email: string; name: string };

/** Đăng ký trung tâm, đặt mật khẩu bằng link trong email. */
export async function registerCenter(page: Page): Promise<Center> {
  const id = unique('e2e');
  const email = `${id}@example.com`;
  // Chỉ chữ: tên trung tâm có dãy số dài (từ dấu thời gian trong slug) bị từ chối vì giống số điện thoại (CenterNamePolicy).
  // Đổi từng chữ số thành một chữ cái khác nhau (không bỏ đi) nên tên vẫn duy nhất theo slug: danh bạ tìm theo tên.
  const name = `Trung tâm ${id.replace(/[0-9]/g, (digit) => 'ghijklmnop'[Number(digit)])}`;
  await page.goto('/register');
  await page.getByLabel('Tên trung tâm').fill(name);
  await page.getByLabel('Họ tên người phụ trách').fill('Nguyễn Văn E2E');
  await page.getByLabel('Email đăng nhập').fill(email);
  // Chọn nước cho chắc, không dựa vào múi giờ của máy chạy test: VN thì app của trung tâm bằng tiếng Việt.
  await page.getByLabel('Quốc gia của trung tâm').selectOption('VN');
  await page.getByLabel(/Tôi đồng ý/).check();
  // Địa chỉ app do api sinh từ tên trung tâm (C1): đọc từ phản hồi đăng ký.
  const registered = page.waitForResponse((r) => r.url().includes('/api/public/centers/register') && r.request().method() === 'POST');
  await page.getByRole('button', { name: 'Tạo trung tâm' }).click();
  const { slug } = (await (await registered).json()) as { slug: string };
  await expect(page.getByRole('heading', { name: 'Kiểm tra email của bạn' })).toBeVisible();

  await page.goto(latestEmailLink(email, 'setPasswordUrl'));
  await page.getByLabel('Mật khẩu mới').fill(PASSWORD);
  await page.getByLabel('Nhập lại mật khẩu').fill(PASSWORD);
  await page.getByRole('button', { name: 'Lưu mật khẩu' }).click();
  await expect(page.getByText('Đã lưu mật khẩu')).toBeVisible();
  return { slug, email, name };
}

/** Điền form đăng nhập trên trang đang mở. */
export async function login(page: Page, email: string, password = PASSWORD) {
  await page.getByLabel('Email').fill(email);
  await page.getByLabel('Mật khẩu', { exact: true }).fill(password);
  await page.getByRole('button', { name: 'Đăng nhập' }).click();
}

/** Đăng ký trung tâm rồi đăng nhập, dừng ở trang tổng quan của trung tâm. */
export async function ownerOfNewCenter(page: Page): Promise<Center> {
  const center = await registerCenter(page);
  await page.goto('/login');
  await login(page, center.email);
  await page.waitForURL(adminUrl(center.slug));
  return center;
}

/** Ảnh PNG một màu, dựng tay (zlib của Node) để test không cần file mẫu. */
export function solidPng(width: number, height: number, rgb: [number, number, number]): Buffer {
  const row = Buffer.concat([Buffer.from([0]), Buffer.alloc(width * 3, Buffer.from(rgb))]);
  const raw = Buffer.concat(Array.from({ length: height }, () => row));
  const chunk = (type: string, data: Buffer) => {
    const body = Buffer.concat([Buffer.from(type, 'ascii'), data]);
    const length = Buffer.alloc(4);
    length.writeUInt32BE(data.length);
    const crc = Buffer.alloc(4);
    crc.writeUInt32BE(crc32(body));
    return Buffer.concat([length, body, crc]);
  };
  const header = Buffer.alloc(13);
  header.writeUInt32BE(width, 0);
  header.writeUInt32BE(height, 4);
  header.set([8, 2, 0, 0, 0], 8);
  return Buffer.concat([
    Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
    chunk('IHDR', header),
    chunk('IDAT', deflateSync(raw)),
    chunk('IEND', Buffer.alloc(0)),
  ]);
}

/** Moov admin đầu tiên của dev (MoovBootstrap, application-dev.yml). */
export const MOOV_ADMIN = 'admin@moov.localhost';

/** Đặt lại mật khẩu Moov admin qua luồng quên mật khẩu thật, rồi đăng nhập và mở Moov admin. */
export async function signInAsMoovAdmin(page: Page) {
  await page.goto('/forgot-password');
  await page.getByLabel('Email').fill(MOOV_ADMIN);
  await page.getByRole('button', { name: 'Gửi link' }).click();
  await expect(page.getByText(`Nếu ${MOOV_ADMIN} có tài khoản`, { exact: false })).toBeVisible();
  await page.goto(latestEmailLink(MOOV_ADMIN, 'resetUrl'));
  await page.getByLabel('Mật khẩu mới').fill(PASSWORD);
  await page.getByLabel('Nhập lại mật khẩu').fill(PASSWORD);
  await page.getByRole('button', { name: 'Lưu mật khẩu' }).click();
  await expect(page.getByText('Đã lưu mật khẩu')).toBeVisible();

  await page.goto('/login');
  await login(page, MOOV_ADMIN);
  await page.waitForURL('http://app.localhost:3000/centers');
  await page.getByRole('link', { name: /Moov admin/ }).click();
  await page.waitForURL('http://app.localhost:3000/moov-admin');
  await expect(page.getByRole('heading', { level: 1, name: 'Tổng quan nền tảng' })).toBeVisible();
}

/** Từ khu Moov admin: tìm trung tâm theo slug rồi mở trang chi tiết của nó. */
export async function openCenterAsMoovAdmin(page: Page, center: Center) {
  await page.goto('/moov-admin/centers');
  // exact: "Chọn trung tâm" của trang trước cũng chứa chữ "trung tâm".
  await expect(page.getByRole('heading', { level: 1, name: 'Trung tâm', exact: true })).toBeVisible();
  await page.getByLabel('Tìm theo tên hoặc địa chỉ').fill(center.slug);
  await page.getByLabel('Tìm theo tên hoặc địa chỉ').press('Enter');
  await expect(page.getByText('1–1 / 1 trung tâm')).toBeVisible();
  await page.getByRole('link', { name: center.name }).filter({ visible: true }).first().click();
  await expect(page.getByRole('heading', { level: 1, name: center.name })).toBeVisible();
}

/**
 * Đợi phần "Em cần làm được" của bài thực hành hiện ra. Trên điện thoại đề bài gập sẵn (`ProjectWorkspace`): mở nó ra.
 *
 * @param name tên vùng tiêu chí (khác nhau giữa Sân khấu Bé, Sân khấu Khối và Xưởng App)
 */
export async function showBrief(page: Page, name: string): Promise<void> {
  const region = page.getByRole('region', { name });
  const summary = page.locator('summary', { hasText: 'Đề bài và tiêu chí' });
  await expect(region.or(summary).first()).toBeVisible({ timeout: 30_000 });
  if (!(await region.isVisible())) await summary.click();
  await expect(region).toBeVisible();
}
