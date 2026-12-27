import { sampleReport } from '../../test/replays';
import { filterHours, hourChips, hourRow, hoursSum, isHourFilter } from './hourRows';

const hours = () => sampleReport('done.coverage-off').hours;
const hourAt = (index: number) => {
  const hour = hours()[index];
  if (!hour) throw new Error(`the sample has no hour ${index}`);
  return hour;
};

it('a finished hour tells its runs, how many are not a Match, and how long it replayed', () => {
  expect(hourRow(hourAt(0), 'Asia/Bangkok')).toEqual({
    hour: '2026120800',
    name: '8 Dec 00:00',
    runs: 41627,
    notAMatch: 447,
    mismatch: 44,
    replayTime: '1 min 0 s',
    attempts: 1,
    window: '09:12 to 09:13',
  });
});

it('a failed hour has attempts and a window, and no replay time', () => {
  expect(hourRow(hourAt(2), 'Asia/Bangkok')).toMatchObject({
    runs: 0,
    replayTime: undefined,
    attempts: 3,
    window: '09:12 to 09:15',
  });
});

it('an hour that never started has no window', () => {
  const never = { ...hourAt(0), startedAt: undefined, finishedAt: undefined };

  expect(hourRow(never).window).toBeUndefined();
});

it('the foot of the table adds up every hour, from the first start to the last finish', () => {
  expect(hoursSum(hours(), 'Asia/Bangkok')).toEqual({
    hour: '',
    name: '3 hours',
    standing: '2 finished, 1 failed',
    runs: 79841,
    notAMatch: 871,
    mismatch: 96,
    replayTime: '1 min 57 s',
    attempts: 5,
    window: '09:12 to 09:15',
  });
});

it('hours can be narrowed to the failed ones and to those with a Mismatch', () => {
  expect(filterHours(hours(), 'failed').map((hour) => hour.hour)).toEqual(['2026120802']);
  expect(filterHours(hours(), 'mismatch').map((hour) => hour.hour)).toEqual([
    '2026120800',
    '2026120801',
  ]);
});

it('the filters count the hours each would leave', () => {
  expect(hourChips(hours()).map(({ label, count }) => `${label} ${count}`)).toEqual([
    'All 3',
    'Failed 1',
    'With Mismatch 2',
  ]);
});

it('only the filters of the page are taken from a URL', () => {
  expect(isHourFilter('mismatch')).toBe(true);
  expect(isHourFilter('queued')).toBe(false);
  expect(isHourFilter('toString')).toBe(false);
});
