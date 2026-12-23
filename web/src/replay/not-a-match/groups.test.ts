import type { Group } from '../../api/report';
import { sampleReport } from '../../test/replays';
import { filterGroups, groupKey, groupSpan, sortGroups, verdictChips } from './groups';

const groups = () => sampleReport('done-not-ready.coverage-off').groups;

const told = (list: Group[]) => list.map((group) => `${group.runs} ${group.reason.detail}`);

it('groups are listed Mismatch first, then by verdict, the largest first within each', () => {
  expect(told(sortGroups(groups()))).toEqual([
    '51 state:/lines/*/status',
    '33 state:/lines/*/total',
    '12 fraud.screen',
    '142 task type',
    '10 input',
    '623 state:/lines/*/warehouse, state:/lines/*/warehouseId',
  ]);
});

it('groups of the same verdict and size are ordered by their reason', () => {
  const [first] = groups();
  const twin = (detail: string): Group[] =>
    first ? [{ ...first, reason: { kind: 'difference', detail } }] : [];

  const sorted = sortGroups([...twin('state:/b'), ...twin('state:/a')]);

  expect(sorted.map((group) => group.reason.detail)).toEqual(['state:/a', 'state:/b']);
});

it('sorting leaves the groups of the report as they were', () => {
  const reported = groups();

  sortGroups(reported);

  expect(told(reported)[0]).toBe('623 state:/lines/*/warehouse, state:/lines/*/warehouseId');
});

it('a group is linked by its reason', () => {
  expect(groups().map(groupKey)).toContain('unrecorded call:fraud.screen');
});

it('a verdict filter keeps only the groups of that verdict', () => {
  const found = filterGroups(groups(), { verdict: "couldn't replay", q: '' });

  expect(told(found)).toEqual(['142 task type', '10 input']);
});

it('a search looks at the reason, the kind, the verdict, the hours and the paths', () => {
  const search = (q: string) => told(filterGroups(groups(), { verdict: '', q }));

  expect(search('FRAUD')).toEqual(['12 fraud.screen']);
  expect(search('bad input')).toEqual(['10 input']);
  expect(search('expected')).toEqual(['623 state:/lines/*/warehouse, state:/lines/*/warehouseId']);
  expect(search('warehouseId')).toHaveLength(1);
  expect(search('8 Dec 00:00')).toHaveLength(6);
  expect(search('no such thing')).toEqual([]);
});

it('a group tells the hours it spans in Asia/Bangkok', () => {
  expect(groups().map(groupSpan)[0]).toBe('8 Dec 00:00 to 01:00');
});

it('the verdict filters count the groups each would leave', () => {
  expect(verdictChips(groups()).map(({ label, count }) => `${label} ${count}`)).toEqual([
    'All 6',
    'Mismatch 3',
    "Couldn't replay 2",
    'Expected mismatch 1',
  ]);
});
