import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useParams } from 'react-router';
import { errorMessage } from '../api/errorMessage';
import { ApiError } from '../api/http';
import { replayQuery, replaysQuery } from '../api/queries';
import { stopReplay } from '../api/replays';
import { NotFoundPage } from '../app/NotFoundPage';
import { paths, REPLAY_TABS, type ReplayTab } from '../app/paths';
import { Button } from '../design/Button';
import { Notice } from '../design/Notice';
import { Page } from '../design/Page';
import { PageHeader } from '../design/PageHeader';
import { short } from '../words';
import { EndedReplay } from './EndedReplay';
import { LiveReplay } from './live/LiveReplay';
import { isLive } from './live/liveSteps';
import { ReplayHeader } from './ReplayHeader';
import styles from './ReplayPage.module.css';
import { ReplaySkeleton } from './ReplaySkeleton';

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
          <div className={styles.notLoaded}>
            <Notice tone="bad">{errorMessage(error)}</Notice>
            {!isUnknownReplay(error) && (
              <Button variant="outline" size="small" onClick={() => void refetch()}>
                Try again
              </Button>
            )}
          </div>
        ) : (
          <ReplaySkeleton />
        )}
      </Page>
    );

  const { replay } = data;
  return (
    <Page>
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
