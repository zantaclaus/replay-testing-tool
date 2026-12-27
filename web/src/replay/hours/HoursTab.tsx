import { useQuery } from '@tanstack/react-query';
import { errorMessage } from '../../api/errorMessage';
import { replayTimingsQuery } from '../../api/queries';
import type { HourProgress, ReplaySummary } from '../../api/replays';
import type { Report } from '../../api/report';
import { RetryNotice } from '../../design/RetryNotice';
import { parseHour } from '../../time/hour';
import { useUrlState } from '../../url/useUrlState';
import { counted } from '../../words';
import { HourGridCard } from '../HourGridCard';
import { hourCountsLabel } from '../hourStatus';
import { AttemptsCard } from './AttemptsCard';
import { isHourFilter } from './hourRows';
import { HoursTable } from './HoursTable';
import { TimeCard } from './TimeCard';
import { everyAttempt } from './timings';

const DEFAULTS = { show: '', hour: '' };

type Props = {
  replay: ReplaySummary;
  hours: HourProgress[];
  report: Report;
};

/** Each hour of the replay and where its time went. The filter and the chosen hour live in the URL. */
export function HoursTab({ replay, hours, report }: Props) {
  const [state, change] = useUrlState(DEFAULTS);
  const timings = useQuery(replayTimingsQuery(replay.id));
  const show = isHourFilter(state.show) ? state.show : '';
  const chosen =
    report.hours.find((hour) => hour.hour === parseHour(state.hour)) ??
    report.hours.find((hour) => hour.status === 'failed') ??
    report.hours[0];
  return (
    <>
      <HourGridCard
        title={`${counted(replay.hours.total, 'hour')}: ${hourCountsLabel(replay.hours)}`}
        replay={replay}
        hours={hours}
      />
      {timings.error ? (
        <RetryNotice onRetry={() => void timings.refetch()}>
          Could not load the timings. {errorMessage(timings.error)}
        </RetryNotice>
      ) : (
        <TimeCard attempts={timings.data && everyAttempt(timings.data)} />
      )}
      <HoursTable
        hours={report.hours}
        show={show}
        chosen={chosen?.hour}
        onShow={(next) => {
          change({ show: next });
        }}
      />
      {chosen && !timings.error && (
        <AttemptsCard
          hour={chosen.hour}
          attempts={timings.data?.hours.find((hour) => hour.hour === chosen.hour)?.attempts}
          loading={timings.isPending}
        />
      )}
    </>
  );
}
