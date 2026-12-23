import { Link } from 'react-router';
import { paths } from '../app/paths';
import { classNames } from '../design/classNames';
import { DotsIcon } from '../design/icons';
import { Label } from '../design/Label';
import { LiveDot } from '../design/LiveDot';
import { Menu, type MenuItem } from '../design/Menu';
import { StaggerRow } from '../design/motion';
import { ProgressBar } from '../design/ProgressBar';
import text from '../design/text.module.css';
import tones from '../design/tone.module.css';
import { VerdictBar } from '../design/VerdictBar';
import type { ReplayResult } from './replayResult';
import type { ReplayRow } from './replayRow';
import styles from './ReplaysTable.module.css';
import type { ReplayState } from './replayState';

type Props = {
  row: ReplayRow;
  onStop: (id: string) => void;
};

export function ReplayTableRow({ row, onStop }: Props) {
  const actions: MenuItem[] = [
    { label: 'Replay again', to: row.replayAgain },
    ...(row.state.live
      ? [
          {
            label: 'Stop',
            onSelect: () => {
              onStop(row.id);
            },
          },
        ]
      : []),
  ];
  return (
    <StaggerRow>
      <td>
        <span className={styles.replay}>
          <span className={classNames(styles.avatar, tones[row.tone])} aria-hidden="true">
            {row.initials}
          </span>
          <span className={styles.words}>
            <span className={text.ellipsis} title={`${row.handler} on ${row.commit}`}>
              <Link to={paths.replay(row.id)} className={styles.handler}>
                {row.handler}
              </Link>{' '}
              <span className={classNames(text.mono, styles.commit)}>{row.commit}</span>
            </span>
            <span className={text.second}>
              {row.hours} · <span className={classNames(text.mono, styles.id)}>{row.shortId}</span>
            </span>
          </span>
        </span>
      </td>
      <td>
        <span className={styles.nowrap}>{row.range}</span>
        <span className={text.second}>Asia/Bangkok</span>
      </td>
      <td>
        <State state={row.state} />
      </td>
      <td>
        <Result result={row.result} />
      </td>
      <td>
        {row.started[0]}
        <span className={text.second}>{row.started[1]}</span>
      </td>
      <td className={styles.actions}>
        <Menu label={`Actions for ${row.shortId}`} icon={<DotsIcon size={18} />} items={actions} />
      </td>
    </StaggerRow>
  );
}

function State({ state }: { state: ReplayState }) {
  return (
    <>
      <span className={styles.status}>
        <Label tone={state.tone}>{state.label}</Label>
        {state.progress !== undefined && <LiveDot tone={state.tone} />}
      </span>
      {state.progress !== undefined && (
        <span className={styles.progress}>
          <ProgressBar label="Hours ended" share={state.progress} tone={state.tone} width={96} />
        </span>
      )}
      {state.detail && (
        <span className={classNames(text.second, styles.detail)}>{state.detail}</span>
      )}
    </>
  );
}

function Result({ result }: { result: ReplayResult }) {
  if (!result.reported) return <span className={text.muted}>{result.text}</span>;
  return (
    <>
      <Label tone={result.ready ? 'green' : 'red'}>{result.ready ? 'Ready' : 'Not ready'}</Label>
      <span className={styles.bar}>
        <VerdictBar label={result.summary} segments={result.shares} height={6} />
      </span>
      <span className={classNames(text.second, result.hasMismatch && styles.mismatch)}>
        {result.text}
      </span>
    </>
  );
}
