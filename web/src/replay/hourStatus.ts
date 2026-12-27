import type { HourStatus } from '../api/hourStatus';
import type { Tone } from '../design/tone';

const stateOf: Record<HourStatus, { label: string; tone: Tone }> = {
  queued: { label: 'Queued', tone: 'grey' },
  running: { label: 'Running', tone: 'info' },
  finished: { label: 'Finished', tone: 'grey' },
  failed: { label: 'Failed', tone: 'red' },
  stopped: { label: 'Stopped', tone: 'warn' },
};

export const hourState = (status: HourStatus) => stateOf[status];

/** The statuses in the order every count and legend of hours lists them. */
export const HOUR_STATUSES = ['finished', 'running', 'queued', 'failed', 'stopped'] as const;

/** `2 finished, 1 failed`: the statuses that have hours. */
export function hourCountsLabel(counts: Record<HourStatus, number>): string {
  return HOUR_STATUSES.filter((status) => counts[status] > 0)
    .map((status) => `${counts[status]} ${status}`)
    .join(', ');
}
