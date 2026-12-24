import { defineConfig } from '@playwright/test';

export default defineConfig({
  testDir: 'volume',
  globalSetup: './src/volumeSetup.ts',
  globalTeardown: './src/teardown.ts',
  workers: 1,
  retries: 0,
  forbidOnly: true,
  timeout: 30 * 60_000,
  globalTimeout: 90 * 60_000,
  reporter: [['list']],
});
