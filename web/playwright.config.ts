import { defineConfig, devices } from '@playwright/test';

/**
 * E2E chạy trên stack dev thật (plan mục 7.2): Postgres dev (infra/docker-compose.dev.yml), api `bootRun` (profile dev:
 * LogEmailSender, LocalFileStorage) và `APP_DOMAIN=app.localhost npm run dev`. Chưa chạy trong CI: CI của web chưa dựng
 * api. Chạy: `npm run e2e`.
 */
export default defineConfig({
  testDir: './e2e',
  fullyParallel: false,
  workers: 1,
  timeout: 60_000,
  // `next dev` biên dịch mỗi trang ở lần mở đầu tiên, có khi mất vài giây.
  expect: { timeout: 15_000 },
  outputDir: './e2e/.results',
  use: {
    baseURL: process.env.E2E_BASE_URL ?? 'http://app.localhost:3000',
    trace: 'retain-on-failure',
    // Micro giả của Chromium cho e2e luyện nói: không hỏi quyền, thu một đoạn âm thanh thật (webm).
    launchOptions: { args: ['--use-fake-device-for-media-stream', '--use-fake-ui-for-media-stream'] },
    permissions: ['microphone'],
  },
  projects: [
    { name: 'desktop', testIgnore: /jr-tablet\.spec\.ts/, use: { ...devices['Desktop Chrome'], viewport: { width: 1366, height: 768 } } },
    { name: 'phone', testIgnore: /jr-tablet\.spec\.ts/, use: { ...devices['Pixel 7'], viewport: { width: 390, height: 844 } } },
    // Máy tính bảng (gốc lỗi Sân khấu Bé 15/12: không có khổ nào giữa 390 và 1366 nên không ai thấy). Dọc 744 là iPad mini; 600x960 là tablet Android 8".
    { name: 'tablet-portrait', testMatch: /jr-tablet\.spec\.ts/, use: { ...devices['iPad Mini'], browserName: 'chromium', viewport: { width: 744, height: 1133 }, screen: { width: 744, height: 1133 } } },
    { name: 'tablet-small', testMatch: /jr-tablet\.spec\.ts/, use: { ...devices['Pixel 7'], viewport: { width: 600, height: 960 }, screen: { width: 600, height: 960 }, isMobile: true, hasTouch: true } },
    { name: 'tablet-landscape', testMatch: /jr-tablet\.spec\.ts/, use: { ...devices['iPad Mini landscape'], browserName: 'chromium', viewport: { width: 1024, height: 768 }, screen: { width: 1024, height: 768 } } },
  ],
});
