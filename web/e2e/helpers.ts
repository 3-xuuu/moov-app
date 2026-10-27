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
  const slug = unique('e2e');
  const email = `${slug}@example.com`;
  const name = `Trung tâm ${slug}`;
  await page.goto('/register');
  await page.getByLabel('Tên trung tâm').fill(name);
  await page.getByLabel('Địa chỉ app').fill(slug);
  await page.getByLabel('Họ tên chủ trung tâm').fill('Nguyễn Văn E2E');
  await page.getByLabel('Email chủ trung tâm').fill(email);
  await page.getByLabel(/Tôi đồng ý/).check();
  await page.getByRole('button', { name: 'Tạo trung tâm' }).click();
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
