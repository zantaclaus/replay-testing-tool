import { defineConfig } from '@playwright/test';

// A replay takes the lanes of the instance that starts it. Started on tool-1 it has one lane: an hour of the three
// days then takes most of a second, time enough to stop a replay or kill an instance mid-hour. Started on tool-2 it has
// eight, and the two ends must give the same report. The stack reads these when it is loaded, so they come first.
process.env.E2E_TOOL_1_LANES ??= '1';
process.env.E2E_TOOL_2_LANES ??= '8';
const { stack } = await import('./src/stack/stack');

export default defineConfig({
  testDir: 'tests',
  globalSetup: './src/setup.ts',
  globalTeardown: './src/teardown.ts',
  // One stack and one queue: a test that stops a replay or kills an instance cannot share them.
  workers: 1,
  fullyParallel: false,
  projects: [
    // The safety tests search what the rest of the suite left behind: the logs, the database and every API answer.
    // As its teardown they run after it, also when a test of it failed: a recorded value that leaked must not stay
    // hidden behind another fault. They need all it leaves behind, so a run of a few specs leaves them out with
    // `--no-deps`.
    { name: 'behaviour', testIgnore: '**/tests/safety/**', teardown: 'safety' },
    { name: 'safety', testMatch: '**/tests/safety/**' },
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
