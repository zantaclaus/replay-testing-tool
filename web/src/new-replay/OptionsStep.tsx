import { Checkbox } from '../design/Checkbox';
import { TextField } from '../design/TextField';
import { MAX_LANES } from './form';
import { FormStep } from './FormStep';
import styles from './OptionsStep.module.css';

type Props = {
  lanes: string;
  coverage: boolean;
  onLanes: (lanes: string) => void;
  onCoverage: (coverage: boolean) => void;
  problem?: string;
};

export function OptionsStep({ lanes, coverage, onLanes, onCoverage, problem }: Props) {
  return (
    <FormStep
      number={4}
      title="Options"
      lead="How many runs are replayed at once, and whether coverage is measured."
      done={!problem}
    >
      <TextField
        id="lanes"
        type="number"
        min={1}
        max={MAX_LANES}
        label="Lanes"
        placeholder="The instance's setting"
        className={styles.lanes}
        value={lanes}
        invalid={!!problem}
        hint={problem ?? `1 to ${MAX_LANES}. Leave empty to use the instance's setting.`}
        onChange={(event) => {
          onLanes(event.target.value);
        }}
      />
      <Checkbox
        label="Measure coverage"
        hint="Coverage takes about 40% more replay time. A replay without it cannot be signed off."
        checked={coverage}
        onChange={(event) => {
          onCoverage(event.target.checked);
        }}
      />
    </FormStep>
  );
}
