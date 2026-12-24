import { Card } from '../design/Card';
import { Page } from '../design/Page';
import { Skeleton } from '../design/Skeleton';

/** Holds the place of a page while its code is on its way. */
export function PageSkeleton() {
  return (
    <Page>
      <div role="status" aria-label="Loading the page">
        <Skeleton width={240} height={32} />
      </div>
      <Card>
        <Skeleton width="40%" height={20} />
        <Skeleton height={120} radius={12} />
      </Card>
    </Page>
  );
}
