import { classNames } from './classNames';
import styles from './FilterChips.module.css';
import { Label } from './Label';
import type { Tone } from './tone';

export type Chip<Value extends string> = {
  value: Value;
  label: string;
  count: number;
  tone: Tone | 'dark';
};

type Props<Value extends string> = {
  /** What the chips filter, for screen readers: `Filter by verdict`. */
  label: string;
  chips: Chip<Value>[];
  chosen: Value;
  onChoose: (value: Value) => void;
};

/** A row of filters of which one is on, each with the count it would leave. */
export function FilterChips<Value extends string>({
  label,
  chips,
  chosen,
  onChoose,
}: Props<Value>) {
  return (
    <div role="group" aria-label={label} className={styles.chips}>
      {chips.map((chip) => (
        <button
          key={chip.value}
          type="button"
          aria-pressed={chip.value === chosen}
          className={classNames(styles.chip, chip.value === chosen && styles.chosen)}
          onClick={() => {
            onChoose(chip.value);
          }}
        >
          {chip.label}{' '}
          <Label tone={chip.tone} size="small">
            {chip.count}
          </Label>
        </button>
      ))}
    </div>
  );
}
