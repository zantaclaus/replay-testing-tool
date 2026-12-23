import { useEffect, useState, type ReactNode } from 'react';
import { Button } from './Button';
import { CheckIcon } from './icons';

const SHOWN_MILLIS = 2_000;

type Props = {
  /** Asked for when the button is pressed, so it is what the page shows at that moment. */
  text: () => string;
  /** `Copy link` */
  label: string;
  /** `Link copied` */
  copied: string;
  icon?: ReactNode;
  size?: 'small' | 'medium';
};

/** Puts a text on the clipboard and says for a moment that it did, or that the browser refused. */
export function CopyButton({ text, label, copied, icon, size }: Props) {
  const [outcome, setOutcome] = useState<'copied' | 'refused'>();

  useEffect(() => {
    if (!outcome) return;
    const timer = setTimeout(() => {
      setOutcome(undefined);
    }, SHOWN_MILLIS);
    return () => {
      clearTimeout(timer);
    };
  }, [outcome]);

  const copy = async () => {
    try {
      // A page served over plain HTTP from another machine has no clipboard at all.
      await navigator.clipboard.writeText(text());
      setOutcome('copied');
    } catch {
      setOutcome('refused');
    }
  };

  return (
    <Button variant="outline" size={size} onClick={() => void copy()}>
      {outcome === 'copied' ? <CheckIcon /> : icon}
      <span role="status">
        {outcome === 'copied' ? copied : outcome === 'refused' ? 'The browser refused' : label}
      </span>
    </Button>
  );
}
