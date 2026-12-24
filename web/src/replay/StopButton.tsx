import { useState } from 'react';
import { Button } from '../design/Button';
import { StopIcon } from '../design/icons';
import { StopQuestion } from '../replays/StopQuestion';

type Props = {
  /** The request to stop is on its way. */
  stopping: boolean;
  onStop: () => void;
};

/** Stop, which asks once before it does it. */
export function StopButton({ stopping, onStop }: Props) {
  const [asking, setAsking] = useState(false);
  return (
    <>
      <Button
        variant="danger"
        aria-haspopup="dialog"
        // Not `disabled`: a browser takes the focus from a button that becomes disabled.
        aria-disabled={stopping}
        onClick={() => {
          if (!stopping) setAsking(true);
        }}
      >
        <StopIcon />
        {stopping ? 'Stopping' : 'Stop'}
      </Button>
      {asking && (
        <StopQuestion
          onKeep={() => {
            setAsking(false);
          }}
          onStop={() => {
            setAsking(false);
            onStop();
          }}
        />
      )}
    </>
  );
}
