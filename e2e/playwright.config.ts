import { defineConfig } from '@playwright/test';
import { stack } from './src/stack/stack';

export default defineConfig({
  testDir: 'tests',
  globalSetup: './src/setup.ts',
  globalTeardown: './src/teardown.ts',
  // One stack and one queue: a test that times hours, stops a replay or kills an instance cannot share them.
  workers: 1,
  fullyParallel: false,
  projects: [
    { name: 'behaviour', testIgnore: '**/tests/safety/**' },
    // The safety tests search what the rest of the suite left behind: the logs, the database and every API answer.
    // As a dependency the rest runs first, and in full, also when one safety test is asked for alone.
    { name: 'safety', testMatch: '**/tests/safety/**', dependencies: ['behaviour'] },
  ],
  // A test that fails once is a bug to fix, not to retry around.
  retries: 0,
  forbidOnly: true,
  timeout: 3 * 60_000,
  globalTimeout: 60 * 60_000,
  expect: { timeout: 10_000 },
  reporter: [['list'], ['html', { open: 'never' }]],
  use: {
    baseURL: stack.tool1,
    actionTimeout: 10_000,
    navigationTimeout: 15_000,
    // The pages stop every animation under this, so a number or a bar is final as soon as it shows.
    contextOptions: { reducedMotion: 'reduce' },
    trace: 'retain-on-failure',
  },
});
