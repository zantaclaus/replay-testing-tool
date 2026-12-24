import { expect, test } from '@playwright/test';
import { cleanHours, workingDay } from '../../src/data';
import { plantedOutcomes, plantedRuns, reportedOutcomes, tags } from '../../src/planted';
import { replayed } from '../../src/replays';
import { tool1, tool2 } from '../../src/tools';

const handler = 'allocate-order';
const runs = plantedRuns(workingDay, cleanHours);

const roundingAlone = 'state:/lines/*/total';
const renameAndRounding =
  'state:/lines/*/total, state:/lines/*/warehouse, state:/lines/*/warehouseId';

test('a replay of v1 over three clean hours matches every run, measures coverage and is ready to sign off', async () => {
  const { replay, report } = await replayed(tool1, { image: tags.v1, handler, ...cleanHours });

  expect(replay.status).toBe('done');
  expect(report.totals).toMatchObject({ runs, matched: runs });
  expect(report.groups).toEqual([]);
  expect(report.coverage.status).toBe('measured');
  expect(report.signOff.checks.filter((check) => !check.passed)).toEqual([]);
  expect(report.signOff.ready).toBe(true);
  expect(replay.readyToSignOff).toBe(true);
});

test('a replay of v2 over the same hours reports exactly the groups the loader planted', async () => {
  const { report } = await replayed(tool2, { image: tags.v2, handler, ...cleanHours });

  expect(report.totals.runs).toBe(runs);
  expect(reportedOutcomes(report)).toEqual(plantedOutcomes(workingDay, 'v2', cleanHours));
});

test('the bug planted in v2 is a Mismatch that names the line status', async () => {
  const { report } = await replayed(tool1, { image: tags.v2, handler, ...cleanHours });

  const bug = report.groups.find((group) => group.reason.detail === 'state:/lines/*/status');
  expect(bug).toMatchObject({ verdict: 'mismatch', reason: { kind: 'difference' } });
  expect(bug?.differences?.kept).toContainEqual({ path: 'state:/lines/*/status', kind: 'changed' });
  expect(bug?.examples.length).toBeGreaterThan(0);
});

test('approving the rounding rule turns its Mismatch group into an Expected mismatch of the same runs', async () => {
  const proposed = await replayed(tool1, { image: tags.v2, handler, ...cleanHours });
  const approved = await replayed(tool1, { image: tags['v2-approved'], handler, ...cleanHours });

  const mismatch = proposed.report.groups.find((group) => group.reason.detail === roundingAlone);
  expect(mismatch).toMatchObject({ verdict: 'mismatch' });
  expect(approved.report.groups.map((group) => group.reason.detail)).not.toContain(roundingAlone);
  expect(approved.report.groups).toContainEqual(
    expect.objectContaining({
      verdict: 'expected mismatch',
      reason: { kind: 'approved rules', detail: renameAndRounding },
      runs: mismatch?.runs,
    }),
  );
  expect(reportedOutcomes(approved.report)).toEqual(
    plantedOutcomes(workingDay, 'v2-approved', cleanHours),
  );
});

test('the rules of a v2 replay are listed with the runs each applied to', async () => {
  const { report } = await replayed(tool1, { image: tags.v2, handler, ...cleanHours });

  const planted = plantedOutcomes(workingDay, 'v2', cleanHours);
  const plantedWith = (included: (detail: string, kind: string) => boolean) =>
    planted
      .filter(({ reason }) => reason !== undefined && included(reason.detail, reason.kind))
      .reduce((sum, outcome) => sum + outcome.runs, 0);
  const runsOf = (pattern: string) =>
    report.rules.find(({ rule }) => rule.pattern === pattern)?.runs;

  expect(report.rules.map(({ rule }) => [rule.kind, rule.pattern, rule.approved])).toEqual([
    ['ignore', 'call:*.*:request/traceId', true],
    ['expected', 'state:/lines/*/warehouse', true],
    ['expected', 'state:/lines/*/warehouseId', true],
    ['expected', roundingAlone, false],
  ]);
  // A run that ends at an unrecorded call is never compared, so no rule applies to it.
  expect(runsOf('call:*.*:request/traceId')).toBe(
    runs - plantedWith((_, kind) => kind === 'unrecorded call'),
  );
  expect(runsOf(roundingAlone)).toBe(plantedWith((detail) => detail.includes(roundingAlone)));
  expect(runsOf('state:/lines/*/warehouse')).toBe(runsOf('state:/lines/*/warehouseId'));
  expect(runsOf('state:/lines/*/warehouse')).toBeGreaterThanOrEqual(
    plantedWith((_, kind) => kind === 'approved rules'),
  );
});

test('a rule that no run hit is still listed, with zero runs', async () => {
  // The clean hours hold no release-order run, so this replay compares nothing.
  const { report } = await replayed(tool1, {
    image: tags.v1,
    handler: 'release-order',
    ...cleanHours,
  });

  expect(report.rules).toEqual([
    {
      rule: expect.objectContaining({ pattern: 'call:inventory.release:request/traceId' }),
      runs: 0,
    },
  ]);
});
