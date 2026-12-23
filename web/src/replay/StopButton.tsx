import { useId, useState } from 'react';
import { Button } from '../design/Button';
import { StopIcon } from '../design/icons';
import { Pop } from '../design/motion';
import styles from './StopButton.module.css';

type Props = {
  /** The request to stop is on its way. */
  stopping: boolean;
  onStop: () => void;
};

/** Stop, which cannot be undone, so it asks once before it does it. */
export function StopButton({ stopping, onStop }: Props) {
  const [asking, setAsking] = useState(false);
  const titleId = useId();
  const textId = useId();
  return (
    <span className={styles.anchor}>
      <Button
        variant="danger"
        aria-haspopup="dialog"
        aria-expanded={asking}
        disabled={stopping}
        onClick={() => {
          setAsking(true);
        }}
      >
        <StopIcon />
        {stopping ? 'Stopping' : 'Stop'}
      </Button>
      {asking && (
        <Pop
          role="alertdialog"
          aria-labelledby={titleId}
          aria-describedby={textId}
          className={styles.confirm}
          onKeyDown={(event) => {
            if (event.key === 'Escape') setAsking(false);
          }}
        >
          <b id={titleId} className={styles.title}>
            Stop this replay?
          </b>
          <span id={textId}>
            Hours that have finished keep their results and get a report. The other hours are not
            replayed. This cannot be undone.
          </span>
          <span className={styles.choices}>
            <Button
              variant="outline"
              autoFocus
              onClick={() => {
                setAsking(false);
              }}
            >
              Keep running
            </Button>
            <Button
              variant="danger"
              onClick={() => {
                setAsking(false);
                onStop();
              }}
            >
              Stop replay
            </Button>
          </span>
        </Pop>
      )}
    </span>
  );
}
