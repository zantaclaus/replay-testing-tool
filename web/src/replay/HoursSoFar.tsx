import type { HourProgress, ReplaySummary } from '../api/replays';
import { FailedHoursCard } from './FailedHoursCard';
import { HourGridCard } from './HourGridCard';

type Props = {
  replay: ReplaySummary;
  hours: HourProgress[];
};

/** The hours of a replay that has no report, and so no Hours tab to say why an hour failed. */
export function HoursSoFar({ replay, hours }: Props) {
  const failed = hours
    .filter(({ status }) => status === 'failed')
    .map(({ hour, failure, attempt }) => ({ hour, failure, attempts: attempt }));
  return (
    <>
      <HourGridCard title="Hours" replay={replay} hours={hours} />
      {failed.length > 0 && <FailedHoursCard hours={failed} />}
    </>
  );
}
