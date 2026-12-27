import type { SpeedTest, SpeedTestSource } from '../api/speedTests';
import type { Tone } from '../design/tone';
import { durationLabel } from '../time/duration';
import { hourLabel } from '../time/hour';
import { ago } from '../time/instant';
import { formatCount, sentenceCase } from '../words';

export const sourceName: Record<SpeedTestSource, string> = { warehouse: 'Warehouse', s3: 'S3' };

const toneOf: Record<SpeedTest['status'], Tone> = { running: 'info', done: 'green', failed: 'red' };

export type SpeedTestRow = {
  id: string;
  source: string;
  /** `8 Dec 00:00`, in Asia/Bangkok. */
  hour: string;
  status: { label: string; tone: Tone; running: boolean };
  /** Why it failed, in the fixed words of the API. */
  failure?: string;
  /** `41,627`, once the test is done. */
  rows?: string;
  /** `187.3 MB` */
  size?: string;
  /** `19.8 MB/s` over all steps. */
  speed?: string;
  /** `list 41 ms`, `download 6.1 s`, in the order they ran. */
  steps: string[];
  /** `8.6 s`: all steps together. */
  took?: string;
  requested: string;
};

const MEGABYTE = 1_000_000;

const megabytes = (bytes: number) => (bytes / MEGABYTE).toFixed(1);

/** One line of the speed test results. */
export function speedTestRow(test: SpeedTest, now: Date): SpeedTestRow {
  const millis = test.steps.reduce((total, step) => total + step.millis, 0);
  return {
    id: test.id,
    source: sourceName[test.source],
    hour: hourLabel(test.hour),
    status: {
      label: sentenceCase(test.status),
      tone: toneOf[test.status],
      running: test.status === 'running',
    },
    failure: test.failure && sentenceCase(test.failure),
    rows: test.rows === undefined ? undefined : formatCount(test.rows),
    size: test.bytes === undefined ? undefined : `${megabytes(test.bytes)} MB`,
    speed:
      test.bytes === undefined || millis === 0
        ? undefined
        : `${megabytes((test.bytes * 1_000) / millis)} MB/s`,
    steps: test.steps.map((step) => `${step.step} ${durationLabel(step.millis)}`),
    took: test.steps.length === 0 ? undefined : durationLabel(millis),
    requested: ago(test.requestedAt, now),
  };
}
