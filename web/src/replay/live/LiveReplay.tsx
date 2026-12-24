import type { HourProgress } from '../../api/replays';
import { Banner } from '../../design/Banner';
import { Card } from '../../design/Card';
import { LiveDot } from '../../design/LiveDot';
import { localTime } from '../../time/instant';
import { HourGridCard } from '../HourGridCard';
import { HoursInProgress } from './HoursInProgress';
import styles from './LiveReplay.module.css';
import { ProgressCounts } from './ProgressCounts';
import { progressOf } from './progress';
import { QueuePlace } from './QueuePlace';
import { Steps } from './Steps';
import { stepsOf, type LiveReplay as Live } from './liveSteps';

type Props = {
  replay: Live;
  hours: HourProgress[];
  /** When the tool last answered. */
  updatedAt: Date;
};

/** A replay that has not ended: where it is on its way, and each hour as it stands now. */
export function LiveReplay({ replay, hours, updatedAt }: Props) {
  const running = hours.filter((hour) => hour.status === 'running');
  return (
    <>
      <Banner
        live
        compact
        tone="info"
        icon={<LiveDot tone="white" />}
        title={`Live. Updates every 3 s, last at ${localTime(updatedAt, { seconds: true })}.`}
      >
        You can close this page: the replay keeps going and this link keeps working.
      </Banner>
      <Card aria-label="Progress" className={styles.progress}>
        <Steps steps={stepsOf(replay)} />
        {replay.status === 'queued' ? (
          <QueuePlace position={replay.queuePosition} />
        ) : (
          <ProgressCounts progress={progressOf(replay, hours)} />
        )}
      </Card>
      <HourGridCard title="Hours" replay={replay} hours={hours} />
      {running.length > 0 && <HoursInProgress hours={running} />}
    </>
  );
}
