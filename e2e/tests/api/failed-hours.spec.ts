import { expect, test } from '@playwright/test';
import { anomalousHour, hourWithoutExport, workingDay } from '../../src/data';
import { plantedRuns, tags } from '../../src/planted';
import { replayed } from '../../src/replays';
import { tool1 } from '../../src/tools';

const replay = { image: tags.v1, handler: 'allocate-order' };

test('an hour without an export fails alone, and the report speaks for the other hour', async () => {
  const ended = await replayed(tool1, { ...replay, from: anomalousHour, to: hourWithoutExport });

  expect(ended.replay).toMatchObject({ status: 'done', hours: { finished: 1, failed: 1 } });
  expect(ended.report.hours).toMatchObject([
    { hour: anomalousHour, status: 'finished' },
    { hour: hourWithoutExport, status: 'failed', failure: 'no export', attempts: 1 },
  ]);
  expect(ended.report.totals.runs).toBe(
    plantedRuns(workingDay, { from: anomalousHour, to: anomalousHour }),
  );
});

test('a replay of which no hour finished has failed', async () => {
  const ended = await replayed(tool1, {
    ...replay,
    from: hourWithoutExport,
    to: hourWithoutExport,
  });

  expect(ended.replay).toMatchObject({ status: 'failed', failure: 'no hour finished' });
});

test('a replay of a handler the image does not have is refused', async () => {
  const start = await tool1.request('POST', '/replays', {
    image: tags.v1,
    handler: 'no-such-handler',
    from: anomalousHour,
    to: anomalousHour,
  });

  expect(start).toMatchObject({ status: 400, body: { error: 'handler not in image' } });
});
