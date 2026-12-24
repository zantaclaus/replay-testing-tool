import { useEffect, useId, useRef, type KeyboardEvent } from 'react';
import { createPortal } from 'react-dom';
import { Button } from '../design/Button';
import { Pop } from '../design/motion';
import styles from './StopQuestion.module.css';

type Props = {
  /** Which replay, as the title names it: `this replay`, `replay 5c1d9e0b`. */
  replay?: string;
  onKeep: () => void;
  onStop: () => void;
};

/**
 * Stop cannot be undone, so it is asked once before it is done. The question holds the keyboard
 * while it is open and gives the focus back to what opened it.
 */
export function StopQuestion({ replay = 'this replay', onKeep, onStop }: Props) {
  const keep = useRef<HTMLButtonElement>(null);
  const stop = useRef<HTMLButtonElement>(null);
  const titleId = useId();
  const textId = useId();

  useEffect(() => {
    const opener = document.activeElement;
    keep.current?.focus();
    return () => {
      if (opener instanceof HTMLElement) opener.focus();
    };
  }, []);

  const onKeyDown = (event: KeyboardEvent) => {
    if (event.key === 'Escape') onKeep();
    if (event.key !== 'Tab') return;
    event.preventDefault();
    const other = document.activeElement === keep.current ? stop : keep;
    other.current?.focus();
  };

  return createPortal(
    <div
      className={styles.scrim}
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) onKeep();
      }}
    >
      <Pop
        role="alertdialog"
        aria-modal="true"
        aria-labelledby={titleId}
        aria-describedby={textId}
        // Focusable, so that a click on its text keeps the keyboard in the question.
        tabIndex={-1}
        className={styles.question}
        onKeyDown={onKeyDown}
      >
        <b id={titleId} className={styles.title}>
          Stop {replay}?
        </b>
        <span id={textId}>
          Hours that have finished keep their results and get a report. The other hours are not
          replayed. This cannot be undone.
        </span>
        <span className={styles.choices}>
          <Button ref={keep} variant="outline" onClick={onKeep}>
            Keep running
          </Button>
          <Button ref={stop} variant="danger" onClick={onStop}>
            Stop replay
          </Button>
        </span>
      </Pop>
    </div>,
    document.body,
  );
}
