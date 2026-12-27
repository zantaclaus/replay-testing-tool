import { Checkbox } from '../design/Checkbox';
import { FormStep } from './FormStep';

type Props = {
  coverage: boolean;
  onCoverage: (coverage: boolean) => void;
};

export function CoverageStep({ coverage, onCoverage }: Props) {
  return (
    <FormStep
      number={4}
      title="Coverage"
      lead="Which lines of the handler's code the replay ran."
      done
    >
      <Checkbox
        label="Measure coverage"
        hint="Coverage takes about 40% more replay time. A replay without it reports verdicts only."
        checked={coverage}
        onChange={(event) => {
          onCoverage(event.target.checked);
        }}
      />
    </FormStep>
  );
}
