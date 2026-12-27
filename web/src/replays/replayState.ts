import { hoursEnded, isLive, type ReplaySummary } from '../api/replays';
import type { Tone } from '../design/tone';
import { counted, formatCount, ordinal, sentenceCase } from '../words';

export type ReplayState = {
  label: string;
  tone: Tone;
  /** The line under the label. */
  detail?: string;
  /** The share of hours that have ended, while hours are being replayed. */
  progress?: number;
  /** Its hours or its report are being worked on. */
  live: boolean;
  /** The tool refuses Stop once every hour has ended, so also while the report is being built. */
  canStop: boolean;
};

/** Where a replay stands, as the Replays list tells it. */
export const replayState = (replay: ReplaySummary): ReplayState => ({
  ...standing(replay),
  live: isLive(replay),
  canStop: replay.status === 'queued' || replay.status === 'running',
});

function standing(replay: ReplaySummary): Omit<ReplayState, 'live' | 'canStop'> {
  const { hours } = replay;
  switch (replay.status) {
    case 'queued':
      return { label: 'Queued', tone: 'grey', detail: queuedDetail(replay.queuePosition) };
    case 'running':
      return {
        label: 'Running',
        tone: 'info',
        detail: `${hoursEnded(replay)}/${counted(hours.total, 'hour')}`,
        progress: hours.total === 0 ? 0 : hoursEnded(replay) / hours.total,
      };
    case 'finalizing':
      return { label: 'Finalizing', tone: 'purple', detail: 'Building the report' };
    case 'done':
      return {
        label: 'Done',
        tone: 'grey',
        detail: hours.failed > 0 ? `${counted(hours.failed, 'hour')} failed` : undefined,
      };
    case 'failed':
      return {
        label: 'Failed',
        tone: 'red',
        detail: replay.failure && sentenceCase(replay.failure),
      };
    case 'stopped':
      return {
        label: 'Stopped',
        tone: 'warn',
        detail: `${hours.finished} of ${counted(hours.total, 'hour')} ran`,
      };
  }
}

function queuedDetail(position: number | undefined): string | undefined {
  if (position === undefined) return undefined;
  return position === 1 ? 'Next in line' : `Position ${position}`;
}

/** The same standing in the two or three words the sidebar has room for. */
export function replayStateInShort(replay: ReplaySummary): { label: string; tone: Tone } {
  switch (replay.status) {
    case 'queued':
      return { label: queuedInShort(replay.queuePosition), tone: 'grey' };
    case 'running':
      return { label: `${hoursEnded(replay)}/${replay.hours.total} h`, tone: 'info' };
    case 'finalizing':
      return { label: 'Finalizing', tone: 'purple' };
    case 'done':
      return replay.totals.mismatch > 0
        ? { label: `${formatCount(replay.totals.mismatch)} Mismatch`, tone: 'red' }
        : { label: 'Done', tone: 'grey' };
    case 'failed':
      return { label: 'Failed', tone: 'red' };
    case 'stopped':
      return { label: 'Stopped', tone: 'warn' };
  }
}

function queuedInShort(position: number | undefined): string {
  if (position === undefined) return 'Queued';
  return position === 1 ? 'Next' : `Queued, ${ordinal(position)}`;
}
