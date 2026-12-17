import { defineConfig } from '@playwright/test';
export default defineConfig({ testDir: '.', testMatch: /seed\.spec\.ts/, workers: 1, timeout: 600_000, expect: { timeout: 20_000 }, outputDir: './.results', use: { baseURL: 'http://app.localhost:3000' } });
