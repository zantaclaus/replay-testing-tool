import { expect, test } from '@playwright/test';
import type { SpeedTest, SpeedTestSource } from '../../../web/src/api/speedTests';
import type { ToolApi } from '../../src/api/toolApi';
import { anomalousHour, workingDay } from '../../src/data';
import { plantedRuns } from '../../src/planted';
import { tool1 } from '../../src/tools';
import { until } from '../../src/until';

async function speedTested(tool: ToolApi, source: SpeedTestSource): Promise<SpeedTest> {
  const id = await tool.startSpeedTest(source, anomalousHour);
  return until(
    `the end of the speed test from ${source}`,
    60_000,
    () => tool.speedTest(id),
    (speedTest) => speedTest.status !== 'running',
  );
}

test('the speed test reads the same rows and bytes from the warehouse and from S3', async () => {
  const warehouse = await speedTested(tool1, 'warehouse');
  const s3 = await speedTested(tool1, 's3');

  expect(warehouse).toMatchObject({
    status: 'done',
    rows: plantedRuns(workingDay, { from: anomalousHour, to: anomalousHour }),
  });
  expect(s3).toMatchObject({ status: 'done', rows: warehouse.rows, bytes: warehouse.bytes });
  expect(warehouse.bytes).toBeGreaterThan(0);
});
