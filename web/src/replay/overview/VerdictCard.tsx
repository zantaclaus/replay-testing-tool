import { Link } from 'react-router';
import type { Report } from '../../api/report';
import { paths } from '../../app/paths';
import { Card } from '../../design/Card';
import { CountUp } from '../../design/motion';
import text from '../../design/text.module.css';
import { VerdictBar, VerdictDot } from '../../design/VerdictBar';
import { verdictShares, verdictSummary } from '../../replays/verdicts';
import { counted, shareLabel } from '../../words';
import { GROUP_VERDICTS } from '../not-a-match/groups';
import styles from './OverviewTab.module.css';

type Props = {
  replayId: string;
  report: Report;
};

/** The headline of a report: how many runs are a Match, and how the others split by verdict. */
export function VerdictCard({ replayId, report }: Props) {
  const { totals, groups } = report;
  const shares = verdictShares(totals);
  const notAMatch = totals.runs - totals.matched;

  if (totals.runs === 0)
    return (
      <Card aria-labelledby="verdicts">
        <h2 id="verdicts" className={styles.match}>
          No runs replayed
        </h2>
        <span className={text.muted}>No hour finished, so there is nothing to compare.</span>
      </Card>
    );

  return (
    <Card aria-labelledby="verdicts">
      <div className={styles.split}>
        <div>
          <h2 id="verdicts" className={styles.match}>
            {shareLabel(totals.matched / totals.runs)} Match
          </h2>
          <span className={text.muted}>
            <CountUp value={totals.matched} /> of {counted(totals.runs, 'run')}
          </span>
        </div>
        <div className={styles.notAMatch}>
          <b>
            {notAMatch === 0
              ? 'Every run is a Match'
              : `${counted(notAMatch, 'run')} ${notAMatch === 1 ? 'is' : 'are'} not a Match`}
          </b>
          {notAMatch > 0 && (
            <span className={text.second}>
              {shareLabel(notAMatch / totals.runs)} of all runs, split by verdict
            </span>
          )}
        </div>
      </div>
      <VerdictBar
        label={`All runs by verdict: ${verdictSummary(shares)}`}
        segments={shares}
        height={12}
      />
      <div className={styles.legend}>
        {GROUP_VERDICTS.map((verdict) => {
          const share = shares.find((candidate) => candidate.verdict === verdict);
          const groupCount = groups.filter((group) => group.verdict === verdict).length;
          return (
            share && (
              <Link
                key={verdict}
                to={{
                  pathname: paths.replay(replayId, 'not-a-match'),
                  search: new URLSearchParams({ verdict }).toString(),
                }}
                className={styles.verdict}
              >
                <span className={styles.verdictName}>
                  <VerdictDot verdict={verdict} />
                  {share.label}
                </span>
                <span className={text.second}>
                  {counted(share.runs, 'run')} · {shareLabel(share.share)} ·{' '}
                  {counted(groupCount, 'group')}
                </span>
              </Link>
            )
          );
        })}
      </div>
    </Card>
  );
}
