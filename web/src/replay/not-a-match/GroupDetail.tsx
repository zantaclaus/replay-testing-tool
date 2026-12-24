import type { Difference, Group } from '../../api/report';
import { Card } from '../../design/Card';
import { CopyButton } from '../../design/CopyButton';
import { Label } from '../../design/Label';
import { Table } from '../../design/Table';
import text from '../../design/text.module.css';
import { verdictLabel, verdictTone } from '../../replays/verdicts';
import { HOUR_ZONE, hourLabel } from '../../time/hour';
import { counted, shareLabel } from '../../words';
import { groupSpan } from './groups';
import styles from './NotAMatchTab.module.css';

const changeOf: Record<Difference['kind'], string> = {
  missing: 'Recorded, but not produced by the new code',
  added: 'Produced by the new code, but not recorded',
  changed: 'The value differs',
  type: 'The JSON type differs',
};

const RUN_IDS_SHOWN = 8;

/** One group in full: its counts, the differences of one of its runs, and the first runs to look at. */
export function GroupDetail({ group }: { group: Group }) {
  const { differences, examples } = group;
  return (
    <Card aria-labelledby="group" className={styles.detailCard}>
      <div>
        <div className={styles.labels}>
          <Label tone={verdictTone(group.verdict)}>{verdictLabel(group.verdict)}</Label>
          <Label tone="grey">{group.reason.kind}</Label>
        </div>
        <h2 id="group" className={styles.title}>
          {group.reason.detail}
        </h2>
      </div>
      <dl className={styles.facts}>
        <div className={styles.fact}>
          <dt>Runs</dt>
          <dd>{group.runs.toLocaleString('en-US')}</dd>
        </div>
        <div className={styles.fact}>
          <dt>Share of all runs</dt>
          <dd>{shareLabel(group.share)}</dd>
        </div>
        <div className={styles.fact}>
          <dt>First to last hour, {HOUR_ZONE}</dt>
          <dd>{groupSpan(group)}</dd>
        </div>
      </dl>
      {differences && (
        <section className={styles.part} aria-labelledby="differences">
          <div className={styles.partHead}>
            <h3 id="differences" className={styles.partTitle}>
              Differences of one run{' '}
              {differences.total > differences.kept.length && (
                <span>
                  {differences.kept.length} of {differences.total}
                </span>
              )}
            </h3>
          </div>
          <div className={styles.framed}>
            <Table caption="Differences of one run of this group" tight>
              <thead>
                <tr>
                  <th scope="col" style={{ width: '50%' }}>
                    Path
                  </th>
                  <th scope="col" style={{ width: '14%' }}>
                    Kind
                  </th>
                  <th scope="col" style={{ width: '36%' }}>
                    Means
                  </th>
                </tr>
              </thead>
              <tbody>
                {differences.kept.map((difference) => (
                  <tr key={`${difference.path} ${difference.kind}`}>
                    <td className={styles.path}>{difference.path}</td>
                    <td>{difference.kind}</td>
                    <td className={text.muted}>{changeOf[difference.kind]}</td>
                  </tr>
                ))}
              </tbody>
            </Table>
          </div>
          <span className={text.second}>
            A difference names a path and how it differs. Recorded values are never shown.
          </span>
        </section>
      )}
      <section className={styles.part} aria-labelledby="example-runs">
        <div className={styles.partHead}>
          <h3 id="example-runs" className={styles.partTitle}>
            Example runs{' '}
            <span>
              {examples.length.toLocaleString('en-US')} of {group.runs.toLocaleString('en-US')}
            </span>
          </h3>
          <CopyButton
            size="small"
            text={() => examples.map((example) => example.runId).join('\n')}
            label={`Copy ${counted(examples.length, 'run id')}`}
            copied="Run ids copied"
          />
        </div>
        <ul aria-labelledby="example-runs" className={styles.runIds}>
          {examples.slice(0, RUN_IDS_SHOWN).map((example) => (
            <li key={example.runId}>
              {example.runId} <span className={styles.runHour}>{hourLabel(example.hour)}</span>
            </li>
          ))}
          {examples.length > RUN_IDS_SHOWN && (
            <li className={styles.moreRunIds}>
              and {(examples.length - RUN_IDS_SHOWN).toLocaleString('en-US')} more, all copied with
              Copy
            </li>
          )}
        </ul>
        {group.runs > examples.length && (
          <span className={text.second}>
            The report keeps the first run ids of a group. The other{' '}
            {counted(group.runs - examples.length, 'run')}{' '}
            {group.runs - examples.length === 1 ? 'is' : 'are'} counted but not listed.
          </span>
        )}
      </section>
    </Card>
  );
}
