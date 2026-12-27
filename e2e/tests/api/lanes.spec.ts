import { expect, test } from '@playwright/test';
import { anomalousHour } from '../../src/data';
import { tags } from '../../src/planted';
import { withoutTimes } from '../../src/projection';
import { replayed } from '../../src/replays';
import { tool1, tool2 } from '../../src/tools';

test('one lane and eight lanes give the same report', async () => {
  // Working hours of v2: every reason kind, examples and differences in every group, and coverage.
  const hours = {
    image: tags.v2,
    handler: 'allocate-order',
    from: '2026120111',
    to: anomalousHour,
  };

  const oneLane = await replayed(tool1, hours);
  const eightLanes = await replayed(tool2, hours);

  expect([oneLane.replay.lanes, eightLanes.replay.lanes]).toEqual([1, 8]);
  expect(oneLane.report.groups.length).toBeGreaterThan(10);
  expect(oneLane.report.coverage.status).toBe('measured');
  expect(withoutTimes(eightLanes.report)).toEqual(withoutTimes(oneLane.report));
});
