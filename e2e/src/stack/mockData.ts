import { resolve } from 'node:path';
import { run } from './command';
import { stack } from './stack';

export interface HourRange {
  from: string;
  to: string;
}

export interface MockData extends HourRange {
  /** Runs in the busiest hour of a day. */
  peak: number;
  /** Whether the warehouse gets the same rows as the bucket. Only the speed test reads it. */
  warehouse: boolean;
  /** Where the loader writes what it planted, under the stack's files. */
  plantedFile: string;
}

export const plantedPath = (data: MockData) => resolve(stack.files, data.plantedFile);

export async function loadMockData(data: MockData): Promise<void> {
  await run(
    'scripts/load-mock-data.sh',
    [
      ...['--from', data.from, '--to', data.to, '--peak', `${data.peak}`],
      ...['--planted', plantedPath(data)],
      ...(data.warehouse ? [] : ['--skip-warehouse']),
    ],
    { withinMillis: 30 * 60_000, environment: stack.environment },
  );
}
