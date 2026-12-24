import { defineConfig } from '@playwright/test';

export default defineConfig({
  testDir: 'bench',
  globalSetup: './src/benchSetup.ts',
  globalTeardown: './src/teardown.ts',
  workers: 1,
  retries: 0,
  forbidOnly: true,
  timeout: 30 * 60_000,
  globalTimeout: 60 * 60_000,
  reporter: [['list']],
});
