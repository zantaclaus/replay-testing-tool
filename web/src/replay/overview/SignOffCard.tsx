import { Link } from 'react-router';
import type { Report } from '../../api/report';
import { paths } from '../../app/paths';
import { ButtonLink } from '../../design/Button';
import { Card } from '../../design/Card';
import { classNames } from '../../design/classNames';
import { CheckIcon, ChevronRightIcon, CrossIcon } from '../../design/icons';
import { StaggerItem, StaggerList } from '../../design/motion';
import text from '../../design/text.module.css';
import tones from '../../design/tone.module.css';
import { counted } from '../../words';
import styles from './OverviewTab.module.css';
import { signOffCard } from './signOff';

type Props = {
  replayId: string;
  report: Report;
};

/** The report's judgement with every check behind it; each check leads to the tab that explains it. */
export function SignOffCard({ replayId, report }: Props) {
  const card = signOffCard(report.signOff);
  const mismatchGroups = report.groups.filter((group) => group.verdict === 'mismatch').length;
  return (
    <Card aria-labelledby="sign-off">
      <div className={classNames(styles.signOff, tones[card.ready ? 'green' : 'red'])}>
        <span className={styles.seal} aria-hidden="true">
          {card.ready ? <CheckIcon size={24} /> : <CrossIcon size={24} />}
        </span>
        <div>
          <span className={styles.overline}>SIGN-OFF</span>
          <h2 id="sign-off" className={styles.judgement}>
            {card.title}
          </h2>
          <span className={text.muted}>{card.text}</span>
        </div>
      </div>
      <StaggerList role="list" aria-label="Sign-off checks" className={styles.checks}>
        {card.lines.map((line) => (
          <StaggerItem key={line.label} role="listitem">
            <Link to={paths.replay(replayId, line.tab)} className={styles.check}>
              <span className={classNames(styles.mark, tones[line.passed ? 'green' : 'red'])}>
                {line.passed ? <CheckIcon size={14} /> : <CrossIcon size={14} />}
                <span className={text.visuallyHidden}>{line.passed ? 'Passes:' : 'Fails:'}</span>
              </span>
              <span className={styles.checkLabel}>{line.label}</span>
              <span className={classNames(styles.got, !line.passed && styles.failing)}>
                {line.got}
              </span>
              <span className={styles.chevron}>
                <ChevronRightIcon />
              </span>
            </Link>
          </StaggerItem>
        ))}
      </StaggerList>
      {mismatchGroups > 0 && (
        <div className={styles.next}>
          <ButtonLink
            size="large"
            to={{
              pathname: paths.replay(replayId, 'not-a-match'),
              search: new URLSearchParams({ verdict: 'mismatch' }).toString(),
            }}
          >
            Investigate {counted(mismatchGroups, 'Mismatch group')}
          </ButtonLink>
        </div>
      )}
    </Card>
  );
}
