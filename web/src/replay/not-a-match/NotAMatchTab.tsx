import type { Report } from '../../api/report';
import { Card } from '../../design/Card';
import { Entrance } from '../../design/motion';
import { Notice } from '../../design/Notice';
import { useUrlState } from '../../url/useUrlState';
import { GroupDetail } from './GroupDetail';
import { GroupList } from './GroupList';
import { filterGroups, groupKey, sortGroups } from './groups';
import styles from './NotAMatchTab.module.css';

const DEFAULTS = { verdict: '', q: '', group: '' };

/** The groups of runs that are not a Match, and one of them in full. Filters and the group live in the URL. */
export function NotAMatchTab({ report }: { report: Report }) {
  const [state, change] = useUrlState(DEFAULTS);

  if (report.groups.length === 0)
    return (
      <Card>
        <Notice tone={report.totals.runs > 0 ? 'good' : 'neutral'}>
          {report.totals.runs > 0
            ? 'Every run is a Match, so there is no group to show.'
            : 'No runs were replayed, so there is no group to show.'}
        </Notice>
      </Card>
    );

  const groups = sortGroups(report.groups);
  const found = filterGroups(groups, state);
  const chosen = found.find((group) => groupKey(group) === state.group) ?? found[0];
  return (
    <div className={styles.panes}>
      <GroupList groups={groups} found={found} chosen={chosen} filter={state} onFilter={change} />
      {chosen && (
        <Entrance key={groupKey(chosen)} className={styles.one}>
          <GroupDetail group={chosen} />
        </Entrance>
      )}
    </div>
  );
}
