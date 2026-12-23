import type { ReplaySummary } from '../../api/replays';
import { ButtonLink } from '../../design/Button';
import { ReplayIcon } from '../../design/icons';
import text from '../../design/text.module.css';
import { replayAgainPath } from '../../new-replay/prefill';
import styles from './CoverageTab.module.css';

type Props = {
  replay: ReplaySummary;
  status: 'off' | 'not measured';
};

/** Why a report has no coverage, and the way to get it. */
export function CoverageMissing({ replay, status }: Props) {
  return (
    <>
      <p className={text.muted}>
        {status === 'off'
          ? 'This replay was started with coverage off, so it only has verdicts and cannot be signed off. Replay again measures coverage.'
          : 'Coverage is measured only when every hour finished and recorded its data, so this replay cannot be signed off. The warning of the report says what was missing.'}
      </p>
      <ButtonLink variant="outline" to={replayAgainPath(replay)} className={styles.again}>
        <ReplayIcon />
        {status === 'off' ? 'Replay again with coverage' : 'Replay again'}
      </ButtonLink>
    </>
  );
}
