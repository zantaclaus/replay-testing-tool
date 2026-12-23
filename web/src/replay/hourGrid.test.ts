import type { HourProgress } from '../api/replays';
import { sampleReplay, totals } from '../test/replays';
import type { Hour } from '../time/hour';
import { hourGrid } from './hourGrid';

const anHour = (hour: string, changes: Partial<HourProgress> = {}): HourProgress => ({
  hour: hour as Hour,
  status: 'queued',
  attempt: 0,
  runsDone: 0,
  totals: totals({}),
  ...changes,
});

it('the hours of a replay are laid out as one row per Asia/Bangkok day', () => {
  const grid = hourGrid([anHour('2026120822'), anHour('2026120823'), anHour('2026120900')]);

  expect(grid.map(({ day }) => day)).toEqual(['8 Dec', '9 Dec']);
  expect(grid[0]?.cells.map((cell) => cell?.hour)).toEqual([
    ...Array.from({ length: 22 }),
    '2026120822',
    '2026120823',
  ]);
  expect(grid[1]?.cells[0]?.hour).toBe('2026120900');
});

it('a running hour tells how far it is once its runs are counted', () => {
  const [day] = hourGrid([
    anHour('2026120801', { status: 'running', attempt: 1, runsDone: 31200, runsTotal: 50140 }),
    anHour('2026120802', { status: 'running', attempt: 2, runsDone: 9700 }),
  ]);

  expect(day?.cells[1]).toMatchObject({
    title: '8 Dec 01:00, running, 31,200 of 50,140 runs, attempt 1',
    share: 31200 / 50140,
  });
  expect(day?.cells[2]).toMatchObject({
    title: '8 Dec 02:00, running, 9,700 runs so far, attempt 2',
    share: undefined,
    attempts: '2x',
  });
});

it('a failed hour names its failure and its attempts', () => {
  const [day] = hourGrid(sampleReplay('done-not-ready.coverage-off').hours);

  expect(day?.cells[0]?.title).toBe('8 Dec 00:00, finished, 41,627 runs');
  expect(day?.cells[2]).toMatchObject({
    status: 'failed',
    title: '8 Dec 02:00, failed: attempts exhausted, 3 attempts',
    attempts: '3x',
  });
});
