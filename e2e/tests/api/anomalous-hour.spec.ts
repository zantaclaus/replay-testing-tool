import { expect, test } from '@playwright/test';
import { anomalousHour, workingDay } from '../../src/data';
import { plantedOutcomes, reportedOutcomes, tags } from '../../src/planted';
import { replayed } from '../../src/replays';
import { tool1 } from '../../src/tools';

const hour = { from: anomalousHour, to: anomalousHour };

test('a working hour shows its out of scope, missing data, bad input and unrecorded call runs with the planted counts', async () => {
  const { report } = await replayed(tool1, { image: tags.v1, handler: 'allocate-order', ...hour });

  const reported = reportedOutcomes(report);
  expect(reported).toEqual(plantedOutcomes(workingDay, 'v1', hour));
  expect(new Set(reported.map((outcome) => outcome.reason?.kind))).toEqual(
    new Set([undefined, 'out of scope', 'missing data', 'bad input', 'unrecorded call']),
  );
});

test('only bad input counts towards the error share of a working hour', async () => {
  const { report } = await replayed(tool1, { image: tags.v1, handler: 'allocate-order', ...hour });

  const badInput = report.groups.find((group) => group.reason.kind === 'bad input');
  expect(report.totals.replayErrors).toBe(badInput?.runs);
  expect(report.totals.errorShare).toBeCloseTo(report.totals.replayErrors / report.totals.runs, 12);
});
