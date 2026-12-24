import { useEffect, useState, type ReactNode } from 'react';
import { Button } from './Button';
import { CheckIcon } from './icons';
import typography from './text.module.css';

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

  const said = outcome === 'copied' ? copied : outcome === 'refused' ? 'The browser refused' : '';
  return (
    <>
      <Button variant="outline" size={size} onClick={() => void copy()}>
        {outcome === 'copied' ? <CheckIcon /> : icon}
        {said || label}
      </Button>
      {/* Outside the button, so the button keeps a plain name and the outcome is still announced. */}
      <span role="status" className={typography.visuallyHidden}>
        {said}
      </span>
    </>
  );
}
