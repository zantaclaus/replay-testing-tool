import { useQuery } from '@tanstack/react-query';
import { errorMessage } from '../api/errorMessage';
import { serviceReadinessQuery } from '../api/queries';
import { Notice } from '../design/Notice';
import { Page } from '../design/Page';
import { PageHeader } from '../design/PageHeader';
import { MemoryCard } from './MemoryCard';
import { QueueCard } from './QueueCard';
import { ReadinessCard } from './ReadinessCard';
import styles from './ServicePage.module.css';
import { SpeedTestCard } from './SpeedTestCard';

export function ServicePage() {
  const { data, error, dataUpdatedAt } = useQuery(serviceReadinessQuery);
  return (
    <Page>
      <PageHeader
        title="Service"
        lead="For the tool's owners: is the service healthy, and is the queue moving?"
      />
      {error && <Notice tone="bad">{errorMessage(error)}</Notice>}
      <div className={styles.health}>
        <ReadinessCard readiness={data} checkedAt={data && new Date(dataUpdatedAt)} />
        <div className={styles.instance}>
          <QueueCard queue={data?.queue} />
          <MemoryCard memory={data?.memory} />
        </div>
      </div>
      <SpeedTestCard />
    </Page>
  );
}
