import { Link, useSearchParams } from 'react-router';
import type { Group, Verdict } from '../../api/report';
import { Card } from '../../design/Card';
import { classNames } from '../../design/classNames';
import { FilterChips } from '../../design/FilterChips';
import { AlertIcon, CheckIcon, CrossIcon, SearchIcon } from '../../design/icons';
import { Label } from '../../design/Label';
import { StaggerItem, StaggerList } from '../../design/motion';
import { TextField } from '../../design/TextField';
import text from '../../design/text.module.css';
import tones from '../../design/tone.module.css';
import { verdictLabel, verdictTone } from '../../replays/verdicts';
import { withUrlState } from '../../url/useUrlState';
import { counted, shareLabel } from '../../words';
import { groupKey, groupSpan, verdictChips, type GroupFilter } from './groups';
import styles from './NotAMatchTab.module.css';

const iconOf: Record<Verdict, typeof CrossIcon> = {
  match: CheckIcon,
  mismatch: CrossIcon,
  "couldn't replay": AlertIcon,
  'expected mismatch': CheckIcon,
};

type Props = {
  /** Every group of the report, in the order of the list. */
  groups: Group[];
  /** The groups the filters leave. */
  found: Group[];
  chosen?: Group;
  filter: GroupFilter;
  onFilter: (changes: Partial<GroupFilter>) => void;
};

export function GroupList({ groups, found, chosen, filter, onFilter }: Props) {
  const [search] = useSearchParams();
  const toGroup = (group: Group) => ({
    search: withUrlState(search, { group: '' }, { group: groupKey(group) }).toString(),
  });
  return (
    <Card flush aria-label="Groups" className={styles.list}>
      <div className={styles.filters}>
        <FilterChips
          label="Filter by verdict"
          chips={verdictChips(groups)}
          chosen={filter.verdict}
          onChoose={(verdict) => {
            onFilter({ verdict });
          }}
        />
        <TextField
          id="group-search"
          type="search"
          label="Search groups"
          placeholder="Search reason, kind, hour or path..."
          leading={<SearchIcon size={18} />}
          value={filter.q}
          onChange={(event) => {
            onFilter({ q: event.target.value });
          }}
        />
      </div>
      <StaggerList key={`${filter.verdict} ${filter.q}`} role="list" className={styles.groups}>
        {found.map((group) => {
          const Icon = iconOf[group.verdict];
          const isChosen = group === chosen;
          return (
            <StaggerItem key={groupKey(group)} role="listitem">
              <Link
                to={toGroup(group)}
                replace
                aria-current={isChosen ? 'true' : undefined}
                className={classNames(styles.group, isChosen && styles.chosen)}
              >
                <span
                  className={classNames(styles.mark, tones[verdictTone(group.verdict)])}
                  title={verdictLabel(group.verdict)}
                >
                  <Icon size={14} />
                  <span className={text.visuallyHidden}>{verdictLabel(group.verdict)}:</span>
                </span>
                <span className={styles.reason}>
                  <span className={classNames(text.ellipsis, styles.detail)}>
                    {group.reason.detail}
                  </span>
                  <span className={text.second}>
                    <span className={styles.kind}>
                      <Label tone="grey" size="small">
                        {group.reason.kind}
                      </Label>
                    </span>
                    {groupSpan(group)}
                  </span>
                </span>
                <span className={styles.runs}>
                  <b>{group.runs.toLocaleString('en-US')}</b>
                  <span className={text.second}>{shareLabel(group.share)}</span>
                </span>
              </Link>
            </StaggerItem>
          );
        })}
      </StaggerList>
      <div role="status" className={styles.foot}>
        {found.length === 0
          ? 'No group matches these filters.'
          : `${counted(found.length, 'group')}, Mismatch first, then the largest first`}
      </div>
    </Card>
  );
}
