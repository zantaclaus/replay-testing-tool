import type { ReplaySummary } from '../api/replays';
import type { Tone } from '../design/tone';
import { counted, ordinal, sentenceCase } from '../words';

export type ReplayState = {
  label: string;
  tone: Tone;
  /** The line under the label. */
  detail?: string;
  /** The share of hours that have ended, while hours are being replayed. */
  progress?: number;
  /** Still changing: the page keeps asking for it. */
  live: boolean;
};

const hoursEnded = ({ hours }: ReplaySummary) => hours.finished + hours.failed + hours.stopped;

/** Where a replay stands, as the Replays list tells it. */
export function replayState(replay: ReplaySummary): ReplayState {
  const { hours } = replay;
  switch (replay.status) {
    case 'queued':
      return {
        label: 'Queued',
        tone: 'grey',
        detail: queuedDetail(replay.queuePosition),
        live: true,
      };
    case 'running':
      return {
        label: 'Running',
        tone: 'info',
        detail: `${hoursEnded(replay)}/${counted(hours.total, 'hour')}`,
        progress: hours.total === 0 ? 0 : hoursEnded(replay) / hours.total,
        live: true,
      };
    case 'finalizing':
      return { label: 'Finalizing', tone: 'purple', detail: 'Building the report', live: true };
    case 'done':
      return {
        label: 'Done',
        tone: 'grey',
        detail: hours.failed > 0 ? `${counted(hours.failed, 'hour')} failed` : undefined,
        live: false,
      };
    case 'failed':
      return {
        label: 'Failed',
        tone: 'red',
        detail: replay.failure && sentenceCase(replay.failure),
        live: false,
      };
    case 'stopped':
      return {
        label: 'Stopped',
        tone: 'warn',
        detail: `${hours.finished} of ${counted(hours.total, 'hour')} ran`,
        live: false,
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
        ? { label: `${replay.totals.mismatch.toLocaleString('en-US')} Mismatch`, tone: 'red' }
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
