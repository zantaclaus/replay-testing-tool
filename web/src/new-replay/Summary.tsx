import type { ReactNode } from 'react';
import type { Image } from '../api/images';
import { Button } from '../design/Button';
import { Card, CardTitle } from '../design/Card';
import { Notice } from '../design/Notice';
import text from '../design/text.module.css';
import { HOUR_ZONE, hourRangeLabel } from '../time/hour';
import { counted, short } from '../words';
import { MAX_HOURS, type HourRange } from './form';
import styles from './Summary.module.css';

type Props = {
  image?: Image;
  /** The commit of the replay this one repeats. */
  earlierCommit?: string;
  handler?: string;
  range?: HourRange;
  lanes: string;
  coverage: boolean;
  /** The first thing still to put right; nothing when the replay can start. */
  problem?: string;
  starting: boolean;
  /** Why the tool refused to start the replay. */
  failure?: string;
};

const NOT_SET = <span className={text.muted}>Not set</span>;

/** What is about to be replayed, and the button that starts it. */
export function Summary(props: Props) {
  const { image, earlierCommit, handler, range, lanes, coverage, problem, starting, failure } =
    props;
  const sound = range && range.hours >= 1 && range.hours <= MAX_HOURS ? range : undefined;
  return (
    <Card aria-label="Summary" className={styles.summary}>
      <CardTitle>Summary</CardTitle>
      <dl className={styles.facts}>
        <Fact name="Image">
          {image ? (
            <>
              <span className={styles.commit}>{short(image.pin.commit)}</span>
              {earlierCommit && earlierCommit !== image.pin.commit && (
                <span className={text.second}>was {short(earlierCommit)}</span>
              )}
            </>
          ) : (
            NOT_SET
          )}
        </Fact>
        <Fact name="Handler">{handler ? <b className={text.strong}>{handler}</b> : NOT_SET}</Fact>
        <Fact name="Hours">
          {sound ? (
            <>
              {hourRangeLabel(sound.from, sound.to)}
              <span className={text.second}>
                {counted(sound.hours, 'hour')}, {HOUR_ZONE}
              </span>
            </>
          ) : (
            NOT_SET
          )}
        </Fact>
        <Fact name="Lanes">{lanes.trim() || "The instance's setting"}</Fact>
        <Fact name="Coverage">{coverage ? 'Measured' : 'Off, cannot be signed off'}</Fact>
      </dl>
      <div className={styles.rule} />
      <Button type="submit" size="large" disabled={!!problem || starting}>
        {starting ? 'Starting…' : 'Start replay'}
      </Button>
      {failure && <Notice tone="bad">{failure}</Notice>}
      {problem ? (
        <Notice tone="neutral">{problem}</Notice>
      ) : (
        <Notice tone="good">Ready. It joins the queue when you start it.</Notice>
      )}
    </Card>
  );
}

function Fact({ name, children }: { name: string; children: ReactNode }) {
  return (
    <>
      <dt className={text.muted}>{name}</dt>
      <dd>{children}</dd>
    </>
  );
}
