import { SelectField } from '../design/SelectField';
import { hourOfDayLabel } from './hour';

const HOURS_OF_DAY = Array.from({ length: 24 }, (_, hour) => hour);

type Props = {
  id: string;
  label: string;
  value: number;
  onChange: (hourOfDay: number) => void;
  className?: string;
};

/** Picks an hour of the day, `00:00` to `23:00`. */
export function HourOfDayField({ id, label, value, onChange, className }: Props) {
  return (
    <SelectField
      id={id}
      label={label}
      className={className}
      value={value}
      onChange={(event) => {
        onChange(Number(event.target.value));
      }}
    >
      {HOURS_OF_DAY.map((hour) => (
        <option key={hour} value={hour}>
          {hourOfDayLabel(hour)}
        </option>
      ))}
    </SelectField>
  );
}
