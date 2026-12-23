import { useUrlState } from '../url/useUrlState';
import { isStatusFilter, type ReplayFilters } from './filters';

const DEFAULTS = { status: 'all', handler: '', q: '', page: '1' } as const;

type Change = Partial<Omit<ReplayFilters, 'status'> & { status: string; page: number }>;

/** The filters, the search and the page of the Replays list, kept in the URL. */
export function useReplayFilters(): {
  filters: ReplayFilters;
  page: number;
  change: (change: Change) => void;
} {
  const [state, setState] = useUrlState(DEFAULTS);
  return {
    filters: {
      status: isStatusFilter(state.status) ? state.status : 'all',
      handler: state.handler,
      q: state.q,
    },
    page: Number(state.page),
    // A new filter starts again from the first page.
    change: ({ page = 1, ...filters }) => {
      setState({ ...filters, page: String(page) });
    },
  };
}
