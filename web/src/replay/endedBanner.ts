import { hasEnded, type ReplaySummary } from '../api/replays';
import { counted, sentenceCase } from '../words';

export type EndedBanner = { tone: 'red' | 'warn'; title: string; text: string };

const NO_REPORT = 'The report could not be built. The hours below show how far the replay got.';

/** What to say above the report of a replay that did not end with every hour finished. */
export function endedBanner(replay: ReplaySummary, hasReport: boolean): EndedBanner | undefined {
  const { finished, failed, total } = replay.hours;
  switch (replay.status) {
    case 'failed':
      return {
        tone: 'red',
        title: replay.failure ? `Replay failed: ${replay.failure}` : 'Replay failed',
        text: hasReport
          ? 'The report has no runs to show. The Hours tab says why each hour failed.'
          : NO_REPORT,
      };
    case 'stopped':
      return {
        tone: 'warn',
        title: `Stopped: ${finished} of ${counted(total, 'hour')} finished`,
        text: stoppedText(replay, hasReport),
      };
    case 'done':
      if (failed === 0) return undefined;
      return {
        tone: 'warn',
        title: `Partial report: ${failed} of ${counted(total, 'hour')} failed`,
        text: `${sentenceCase(counted(finished, 'hour'))} finished and the numbers speak for ${finished === 1 ? 'it' : 'them'} alone. The Hours tab says why the ${failed === 1 ? 'other' : 'others'} failed.`,
      };
    default:
      return undefined;
  }
}

function stoppedText(replay: ReplaySummary, hasReport: boolean): string {
  if (hasReport) return 'The report speaks for the hours that finished before Stop.';
  return hasEnded(replay) ? NO_REPORT : 'Building the report of the hours that finished.';
}
