import { hasEnded, type ReplaySummary } from '../../api/replays';
import { durationLabel } from '../../time/duration';
import { counted } from '../../words';

export type LiveStatus = 'queued' | 'running' | 'finalizing';
export type LiveReplay = ReplaySummary & { status: LiveStatus };

export const isLive = (replay: ReplaySummary): replay is LiveReplay => !hasEnded(replay.status);

export type Step = {
  label: string;
  /** The line under the label. */
  detail: string;
  /** `waiting` is the step the replay is at while nothing is being done for it yet. */
  state: 'done' | 'current' | 'waiting' | 'next';
};

const ORDER: LiveStatus[] = ['queued', 'running', 'finalizing'];

/** The road from Queued to Done, with where this replay is on it. */
export function stepsOf(replay: LiveReplay): Step[] {
  const { hours } = replay;
  const ended = hours.finished + hours.failed + hours.stopped;
  const now = ORDER.indexOf(replay.status);
  const steps = [
    { label: 'Queued', detail: now === 0 ? queuePlace(replay.queuePosition) : waited(replay) },
    {
      label: 'Running',
      detail:
        now === 1
          ? `${Math.floor((ended / hours.total) * 100)}%, ${ended} of ${counted(hours.total, 'hour')}`
          : counted(hours.total, 'hour'),
    },
    { label: 'Finalizing', detail: now === 2 ? 'Building the report' : 'Builds the report' },
    { label: 'Done', detail: 'Sign-off answer' },
  ];
  return steps.map((step, index) => ({
    ...step,
    state: index < now ? 'done' : index > now ? 'next' : now === 0 ? 'waiting' : 'current',
  }));
}

function queuePlace(position: number | undefined): string {
  if (position === undefined) return 'Waiting for a worker';
  return position === 1 ? 'Next in line' : `Position ${position}`;
}

function waited({ startedAt, requestedAt }: ReplaySummary): string {
  return startedAt
    ? `Waited ${durationLabel(startedAt.getTime() - requestedAt.getTime())}`
    : 'Claimed';
}
