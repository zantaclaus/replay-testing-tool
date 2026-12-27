import type { ReplaySummary } from '../api/replays';
import { paths } from '../app/paths';
import { ButtonLink } from '../design/Button';
import { CopyButton } from '../design/CopyButton';
import { LinkIcon, ReplayIcon } from '../design/icons';
import { Label } from '../design/Label';
import { LiveDot } from '../design/LiveDot';
import { PageHeader } from '../design/PageHeader';
import { replayAgainPath } from '../new-replay/prefill';
import { replayState } from '../replays/replayState';
import { durationLabel } from '../time/duration';
import { useNow } from '../time/useNow';
import { short } from '../words';
import { replayFacts, type ReplayFact } from './replayFacts';
import styles from './ReplayPage.module.css';
import { StopButton } from './StopButton';

type Props = {
  replay: ReplaySummary;
  stopping: boolean;
  onStop: () => void;
};

/** Which replay this is, how it stands, and what can be done with it. */
export function ReplayHeader({ replay, stopping, onStop }: Props) {
  const state = replayState(replay);
  return (
    <PageHeader
      title={
        <>
          {replay.handler} <span className={styles.on}>on</span>{' '}
          <span className={styles.commit}>{short(replay.image.commit)}</span>
        </>
      }
      mark={
        <Label tone={state.tone}>
          {state.live && <LiveDot tone={state.tone} />}
          {state.label}
        </Label>
      }
      crumbs={[{ label: 'Replays', to: paths.replays }, { label: short(replay.id) }]}
      lead={
        <span className={styles.facts}>
          {replayFacts(replay).map((fact) => (
            <Fact key={'since' in fact ? fact.before : fact.value} fact={fact} />
          ))}
        </span>
      }
      actions={
        <>
          {state.canStop && <StopButton stopping={stopping} onStop={onStop} />}
          <CopyButton
            text={() => window.location.href}
            label="Copy link"
            copied="Link copied"
            icon={<LinkIcon />}
          />
          {!state.live && (
            <ButtonLink to={replayAgainPath(replay)}>
              <ReplayIcon />
              Replay again
            </ButtonLink>
          )}
        </>
      }
    />
  );
}

function Fact({ fact }: { fact: ReplayFact }) {
  return (
    <span>
      {fact.before}{' '}
      {'since' in fact ? (
        <Since instant={fact.since} />
      ) : (
        <span className={styles.fact}>{fact.value}</span>
      )}{' '}
      {'after' in fact && fact.after}
    </span>
  );
}

const TICK_MILLIS = 1_000;

/** How long ago an instant was, counting up while the page is open. */
function Since({ instant }: { instant: Date }) {
  const now = useNow(TICK_MILLIS);
  return (
    <span className={styles.fact}>
      {durationLabel(Math.max(0, now.getTime() - instant.getTime()))}
    </span>
  );
}
