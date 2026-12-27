import type { Report } from '../../api/report';
import { Card, CardTitle } from '../../design/Card';
import { FilterChips } from '../../design/FilterChips';
import { CheckIcon, InfoIcon } from '../../design/icons';
import { Label } from '../../design/Label';
import { StaggerRow, StaggerRows } from '../../design/motion';
import { Table } from '../../design/Table';
import text from '../../design/text.module.css';
import { useUrlState } from '../../url/useUrlState';
import { filterRules, isRuleFilter, ruleChips, whyNoRules } from './rules';
import styles from './RulesTab.module.css';
import { formatCount } from '../../words';

const DEFAULTS = { show: '' };

/** Every rule of the adapter with the runs it applied to. The filter lives in the URL. */
export function RulesTab({ report }: { report: Report }) {
  const { rules } = report;
  const [state, change] = useUrlState(DEFAULTS);
  const show = isRuleFilter(state.show) ? state.show : '';
  const shown = filterRules(rules, show);
  return (
    <Card flush aria-labelledby="rules">
      <div className={styles.head}>
        <div className={styles.words}>
          <CardTitle id="rules">Rules of this replay</CardTitle>
          <span className={text.muted}>
            An approved rule changes verdicts. A proposed rule changes none: its count is the runs
            it would apply to.
          </span>
        </div>
        <FilterChips
          label="Filter rules"
          chips={ruleChips(rules)}
          chosen={show}
          onChoose={(next) => {
            change({ show: next });
          }}
        />
      </div>
      <Table caption="Rules and the runs they applied to" minWidth={860} className={styles.table}>
        <thead>
          <tr>
            <th scope="col" style={{ width: '11%' }}>
              Kind
            </th>
            <th scope="col" style={{ width: '13%' }}>
              Status
            </th>
            <th scope="col" style={{ width: '30%' }}>
              Pattern
            </th>
            <th scope="col" style={{ width: '32%' }}>
              Why
            </th>
            <th scope="col" className={styles.number} style={{ width: '14%' }}>
              Runs
            </th>
          </tr>
        </thead>
        <StaggerRows key={show}>
          {shown.map(({ rule, runs }) => (
            <StaggerRow key={`${rule.kind} ${rule.pattern}`}>
              <td>{rule.kind}</td>
              <td>
                {rule.approved ? (
                  <Label tone="green">
                    <CheckIcon size={12} />
                    Approved
                  </Label>
                ) : (
                  <Label tone="info">
                    <InfoIcon size={12} />
                    Proposed
                  </Label>
                )}
              </td>
              <td className={styles.pattern}>{rule.pattern}</td>
              <td>{rule.why}</td>
              <td className={styles.number}>
                {runs === 0 ? (
                  <Label tone="warn">Never used</Label>
                ) : rule.approved ? (
                  <b>{formatCount(runs)}</b>
                ) : (
                  <Label tone="info">Would cover {formatCount(runs)}</Label>
                )}
              </td>
            </StaggerRow>
          ))}
          {shown.length === 0 && (
            <tr>
              <td colSpan={5} className={styles.empty}>
                {rules.length === 0 ? whyNoRules(report) : 'No rule matches this filter.'}
              </td>
            </tr>
          )}
        </StaggerRows>
      </Table>
    </Card>
  );
}
