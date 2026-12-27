import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useParams } from 'react-router';
import { errorMessage } from '../api/errorMessage';
import { ApiError } from '../api/http';
import { replayQuery, replaysQuery } from '../api/queries';
import { isLive, stopReplay } from '../api/replays';
import { NotFoundPage } from '../app/NotFoundPage';
import { paths, REPLAY_TABS, type ReplayTab } from '../app/paths';
import { Notice } from '../design/Notice';
import { Page } from '../design/Page';
import { PageHeader } from '../design/PageHeader';
import { RetryNotice } from '../design/RetryNotice';
import text from '../design/text.module.css';
import { short } from '../words';
import { EndedReplay } from './EndedReplay';
import { LiveReplay } from './live/LiveReplay';
import { ReplayHeader } from './ReplayHeader';
import { ReplaySkeleton } from './ReplaySkeleton';
import { standingInWords } from './standingInWords';

/** Asking again for a replay the tool does not know gets the same answer. */
const isUnknownReplay = (error: Error) => error instanceof ApiError && error.status === 404;

const isReplayTab = (tab: string | undefined): tab is ReplayTab =>
  REPLAY_TABS.some((known) => known === tab);

/**
 * The page of one replay, at `/replays/:id/:tab`: its progress while it is queued or running,
 * its report under tabs once it has ended.
 */
export function ReplayPage() {
  const { id = '', tab } = useParams();
  const { data, error, dataUpdatedAt, refetch } = useQuery(replayQuery(id));

  const queryClient = useQueryClient();
  const stop = useMutation({
    mutationFn: () => stopReplay(id),
    // The key of the list is the start of the key of every replay, so both are asked again.
    onSettled: () => queryClient.invalidateQueries({ queryKey: replaysQuery.queryKey }),
  });

  if (!isReplayTab(tab)) return <NotFoundPage />;

  if (!data)
    return (
      <Page>
        <PageHeader
          title={`Replay ${short(id)}`}
          crumbs={[{ label: 'Replays', to: paths.replays }, { label: short(id) }]}
        />
        {error ? (
          <RetryNotice onRetry={isUnknownReplay(error) ? undefined : () => void refetch()}>
            {errorMessage(error)}
          </RetryNotice>
        ) : (
          <ReplaySkeleton />
        )}
      </Page>
    );

  const { replay } = data;
  return (
    <Page>
      {/* The one part that is read aloud as it changes; it stays while a replay goes from live to ended. */}
      <span role="status" aria-label="Standing" className={text.visuallyHidden}>
        {standingInWords(replay)}
      </span>
      <ReplayHeader replay={replay} stopping={stop.isPending} onStop={stop.mutate} />
      {stop.error && (
        <Notice tone="bad">Could not stop the replay. {errorMessage(stop.error)}</Notice>
      )}
      {error && <Notice tone="bad">{errorMessage(error)} What is shown may be out of date.</Notice>}
      {isLive(replay) ? (
        <LiveReplay replay={replay} hours={data.hours} updatedAt={new Date(dataUpdatedAt)} />
      ) : (
        <EndedReplay detail={data} tab={tab} />
      )}
    </Page>
  );
}
