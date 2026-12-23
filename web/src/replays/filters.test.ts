import { aReplay } from '../test/replays';
import { countByStatus, filterReplays, handlersOf, pageOf, type ReplayFilters } from './filters';

const everything: ReplayFilters = { status: 'all', handler: '', q: '' };

const replays = [
  aReplay('queued', { id: 'e7a24c90-0000-4000-8000-000000000001', handler: 'release-order' }),
  aReplay('running', { id: '5c1d9e0b-0000-4000-8000-000000000002' }),
  aReplay('finalizing', { id: 'c2d87a15-0000-4000-8000-000000000003' }),
  aReplay('done', { id: 'd4e8f1a3-0000-4000-8000-000000000004' }),
  aReplay('failed', { id: '2b6d9e14-0000-4000-8000-000000000005' }),
  aReplay('stopped', { id: '9f3e6b21-0000-4000-8000-000000000006' }),
];

const statusesOf = (filters: Partial<ReplayFilters>) =>
  filterReplays(replays, { ...everything, ...filters }).map((replay) => replay.status);

it('no filter keeps every replay in the order given', () => {
  expect(filterReplays(replays, everything)).toEqual(replays);
});

it('not finished means queued, running or finalizing', () => {
  expect(statusesOf({ status: 'not-finished' })).toEqual(['queued', 'running', 'finalizing']);
});

it('done, failed and stopped each keep their own status', () => {
  expect(statusesOf({ status: 'done' })).toEqual(['done']);
  expect(statusesOf({ status: 'failed' })).toEqual(['failed']);
  expect(statusesOf({ status: 'stopped' })).toEqual(['stopped']);
});

it('a handler filter keeps only the replays of that handler', () => {
  expect(statusesOf({ handler: 'release-order' })).toEqual(['queued']);
});

it('search finds part of an id, a handler or a commit, in any case', () => {
  expect(statusesOf({ q: '5C1D' })).toEqual(['running']);
  expect(statusesOf({ q: 'release' })).toEqual(['queued']);
  expect(statusesOf({ q: ' 81c4a9d2 ' })).toEqual(['done']);
});

it('the tabs count what they would show under the handler and search in force', () => {
  expect(countByStatus(replays, { handler: '', q: '' })).toEqual({
    all: 6,
    'not-finished': 3,
    done: 1,
    failed: 1,
    stopped: 1,
  });
  expect(countByStatus(replays, { handler: 'release-order', q: '' })).toMatchObject({
    all: 1,
    'not-finished': 1,
    done: 0,
  });
});

it('the handler filter offers each handler once, in alphabetical order', () => {
  expect(handlersOf(replays)).toEqual(['allocate-order', 'release-order']);
});

it('a page holds its share of the rows', () => {
  const rows = [1, 2, 3, 4, 5];

  expect(pageOf(rows, 1, 2)).toEqual({ page: 1, rows: [1, 2] });
  expect(pageOf(rows, 3, 2)).toEqual({ page: 3, rows: [5] });
});

it('a page past the end falls back to the last page', () => {
  expect(pageOf([1, 2, 3], 9, 2)).toEqual({ page: 2, rows: [3] });
  expect(pageOf([], 4, 2)).toEqual({ page: 1, rows: [] });
  expect(pageOf([1, 2, 3], Number.NaN, 2)).toEqual({ page: 1, rows: [1, 2] });
});
