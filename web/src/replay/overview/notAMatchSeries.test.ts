import type { ReportHour } from '../../api/report';
import { sampleReport, totals } from '../../test/replays';
import { addHours, type Hour } from '../../time/hour';
import { notAMatchSeries } from './notAMatchSeries';

const FIRST = '2026120800' as Hour;

/** Consecutive hours from 8 Dec 00:00, each with the same counts. */
const hoursOf = (count: number, counts: Parameters<typeof totals>[0]): ReportHour[] =>
  Array.from({ length: count }, (_, index) => ({
    hour: addHours(FIRST, index),
    status: 'finished',
    attempts: 1,
    totals: totals(counts),
  }));

it('a short replay has a column per hour, stacked by verdict', () => {
  const series = notAMatchSeries(sampleReport('done-not-ready.coverage-off').hours);

  expect(series.per).toBe('hour');
  expect(series.columns.map(({ name, total }) => [name, total])).toEqual([
    ['8 Dec 00:00', 447],
    ['8 Dec 01:00', 424],
    ['8 Dec 02:00', 0],
  ]);
  expect(series.columns[0]?.runs).toEqual({
    mismatch: 44,
    "couldn't replay": 81,
    'expected mismatch': 322,
  });
});

it('the scale has four round steps that reach the tallest column', () => {
  expect(notAMatchSeries(hoursOf(1, { mismatch: 447 })).step).toBe(150);
  expect(notAMatchSeries(hoursOf(1, { mismatch: 5 })).step).toBe(2);
  expect(notAMatchSeries(hoursOf(1, { mismatch: 1352 })).step).toBe(400);
  expect(notAMatchSeries(hoursOf(1, { matched: 9 })).step).toBe(1);
});

it('a few hours are each labelled; a day of hours is labelled every six', () => {
  const few = notAMatchSeries(hoursOf(3, {}));
  const day = notAMatchSeries(hoursOf(24, {}));

  expect(few.columns.map((column) => column.tick)).toEqual(['00:00', '01:00', '02:00']);
  expect(day.columns.filter((column) => column.tick).map((column) => column.tick)).toEqual([
    '00:00',
    '06:00',
    '12:00',
    '18:00',
  ]);
});

it('a replay of more than two days has a column per Asia/Bangkok day', () => {
  const series = notAMatchSeries(hoursOf(72, { mismatch: 2, couldNotReplay: 1 }));

  expect(series.per).toBe('day');
  expect(series.columns.map(({ name, tick, total }) => [name, tick, total])).toEqual([
    ['8 Dec', '8 Dec', 72],
    ['9 Dec', '9 Dec', 72],
    ['10 Dec', '10 Dec', 72],
  ]);
  expect(series.columns[0]?.runs.mismatch).toBe(48);
});
