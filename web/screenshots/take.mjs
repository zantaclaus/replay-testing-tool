// Opens each page against the mock API (npm run dev:mock) and saves what it looks like at 1440px.
import { chromium } from 'playwright';

const base = process.env.BASE_URL ?? 'http://localhost:5173';
const folder = new URL('.', import.meta.url).pathname;

const queued = '/replays/e7a24c90-1f3b-4d5c-8a6e-7b9c0d1e2f3a';
const running = '/replays/5c1d9e0b-7a2f-4b3c-9d4e-6f8a0b1c2d3e';
const done = '/replays/d4e8f1a3-2b5c-4d6e-8f70-1a2b3c4d5e6f';
const partial = '/replays/3f9c2a71-6b1d-4e0a-9c57-2d8e4f6a1b03';
const failed = '/replays/2b6d9e14-8c3a-4f5b-a6d7-9e0f1a2b3c4d';
const stopped = '/replays/9f3e6b21-4a5c-4d7e-b8f9-0a1b2c3d4e5f';
const lineAllocator = 'com/example/allocation/LineAllocator.scala';

const pages = [
  ['replays', '/replays'],
  ['replays-not-finished', '/replays?status=not-finished'],
  ['replays-search', '/replays?q=81c4'],
  ['new-replay', '/replays/new'],
  [
    'replay-again',
    '/replays/new?image=7d3c0e5a9b1f4c2d8e6a0b3f5c7d9e1a2b4c6d80&handler=allocate-order&from=2026120800&to=2026120823&again=3f9c2a71-6b1d-4e0a-9c57-2d8e4f6a1b03',
  ],
  ['service', '/service'],
  ['replay-queued', `${queued}/overview`],
  ['replay-running', `${running}/overview`],
  ['replay-failed', `${failed}/overview`],
  ['replay-failed-hours', `${failed}/hours`],
  ['replay-stopped', `${stopped}/overview`],
  ['replay-overview', `${done}/overview`],
  ['replay-overview-partial', `${partial}/overview`],
  ['replay-not-a-match', `${partial}/not-a-match`],
  [
    'replay-not-a-match-group',
    `${partial}/not-a-match?verdict=mismatch&group=${encodeURIComponent('unrecorded call:fraud.screen')}`,
  ],
  ['replay-coverage', `${done}/coverage`],
  ['replay-coverage-line', `${done}/coverage?file=${lineAllocator}&line=28`],
  ['replay-coverage-gaps', `${done}/coverage?view=gaps&file=${lineAllocator}&line=44`],
  [
    'replay-coverage-source-not-kept',
    `${done}/coverage?file=com/example/allocation/generated/Codecs.scala`,
  ],
  ['replay-coverage-off', `${partial}/coverage`],
  ['replay-coverage-not-measured', `${stopped}/coverage`],
  ['replay-rules', `${partial}/rules`],
  ['replay-rules-proposed', `${partial}/rules?show=proposed`],
  ['replay-hours', `${partial}/hours`],
  ['replay-hours-mismatch', `${partial}/hours?show=mismatch&hour=2026120800`],
];

const browser = await chromium.launch();
const context = await browser.newContext({
  viewport: { width: 1440, height: 1000 },
  reducedMotion: 'reduce',
  timezoneId: 'Asia/Bangkok',
});
const page = await context.newPage();
page.setDefaultTimeout(10_000);
page.on('pageerror', (error) => {
  console.error(`page error: ${error.message}`);
});
for (const [name, path] of pages) {
  await page.goto(base + path, { waitUntil: 'networkidle' });
  await page.screenshot({ path: `${folder}${name}.png`, fullPage: true });
  console.log(`saved ${name}.png`);
}
await browser.close();
