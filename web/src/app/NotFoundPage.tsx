import { ButtonLink } from '../design/Button';
import { Page } from '../design/Page';
import { PageHeader } from '../design/PageHeader';
import { paths } from './paths';

export function NotFoundPage() {
  return (
    <Page>
      <PageHeader
        title="No such page"
        lead="The address does not lead to a page of the Replay Tool."
        actions={<ButtonLink to={paths.replays}>All replays</ButtonLink>}
      />
    </Page>
  );
}
