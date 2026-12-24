import { defineConfig } from '@playwright/test';

// The targets are for a laptop with 8 cores, so the stack gets 8 CPUs unless the run names another number.
process.env.E2E_CPUS ??= '8';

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
