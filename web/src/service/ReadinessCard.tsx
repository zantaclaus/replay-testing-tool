import type { DependencyState, ServiceReadiness } from '../api/service';
import { Card, CardTitle } from '../design/Card';
import { CheckIcon, WarningIcon } from '../design/icons';
import { Label } from '../design/Label';
import { StaggerItem, StaggerList } from '../design/motion';
import { Skeleton } from '../design/Skeleton';
import text from '../design/text.module.css';
import { localTime } from '../time/instant';
import styles from './ReadinessCard.module.css';
import { DEPENDENCIES, toneOfDependency } from './serviceState';

const wordOf: Record<DependencyState, string> = { ok: 'OK', slow: 'Slow', down: 'Down' };

type Props = {
  /** Nothing until the first answer. */
  readiness?: ServiceReadiness;
  checkedAt?: Date;
};

export function ReadinessCard({ readiness, checkedAt }: Props) {
  return (
    <Card aria-labelledby="readiness">
      <div className={styles.head}>
        <CardTitle id="readiness">Readiness</CardTitle>
        {checkedAt && (
          <span className={text.muted}>
            Checked {localTime(checkedAt, { seconds: true })}, every 30 s
          </span>
        )}
      </div>
      <StaggerList>
        {DEPENDENCIES.map(({ key, name, holds }) => (
          <StaggerItem key={key} className={styles.dependency}>
            <span>
              <b className={text.strong}>{name}</b>
              <span className={text.second}>{holds}</span>
            </span>
            {readiness ? (
              <Label tone={toneOfDependency[readiness[key]]}>
                {readiness[key] === 'ok' ? <CheckIcon size={12} /> : <WarningIcon size={12} />}
                {wordOf[readiness[key]]}
              </Label>
            ) : (
              <Skeleton width={52} height={24} />
            )}
          </StaggerItem>
        ))}
      </StaggerList>
      <span className={text.second}>
        Each is asked under a 2 s timeout. When one is slow or down, the top bar and the Service dot
        in the sidebar say so on every page.
      </span>
    </Card>
  );
}
