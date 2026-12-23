import { useSearchParams } from 'react-router';
import { Label } from '../design/Label';
import { CountUp } from '../design/motion';
import { Tabs } from '../design/Tabs';
import type { Tone } from '../design/tone';
import { withUrlState } from '../url/useUrlState';
import { STATUS_FILTERS, type StatusFilter } from './filters';

const tabOf: Record<StatusFilter, { label: string; tone: Tone | 'dark' }> = {
  all: { label: 'All', tone: 'dark' },
  'not-finished': { label: 'Not finished', tone: 'info' },
  done: { label: 'Done', tone: 'green' },
  failed: { label: 'Failed', tone: 'red' },
  stopped: { label: 'Stopped', tone: 'warn' },
};

type Props = {
  current: StatusFilter;
  /** Nothing while the list is loading. */
  counts?: Record<StatusFilter, number>;
};

/** The status filter as tabs. Each is a link, so a filtered list can be opened in a new tab. */
export function StatusTabs({ current, counts }: Props) {
  const [search] = useSearchParams();
  const to = (status: StatusFilter) => ({
    search: withUrlState(search, { status: 'all', page: '1' }, { status, page: '1' }).toString(),
  });
  return (
    <Tabs
      label="Filter by status"
      tabs={STATUS_FILTERS.map((status) => ({
        to: to(status),
        label: tabOf[status].label,
        current: status === current,
        mark: counts && (
          <Label tone={tabOf[status].tone}>
            <CountUp value={counts[status]} />
          </Label>
        ),
      }))}
    />
  );
}
