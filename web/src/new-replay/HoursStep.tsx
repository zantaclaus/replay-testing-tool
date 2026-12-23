import { Label } from '../design/Label';
import { Notice } from '../design/Notice';
import { SelectField } from '../design/SelectField';
import text from '../design/text.module.css';
import { TextField } from '../design/TextField';
import { hourOfDayLabel } from '../time/hour';
import { counted } from '../words';
import { MAX_HOURS, type HourRange, type ReplayForm } from './form';
import { FormStep } from './FormStep';
import styles from './HoursStep.module.css';

type HourFields = Pick<ReplayForm, 'fromDate' | 'fromHour' | 'endDate' | 'endHour'>;

type Props = {
  fields: HourFields;
  onChange: (change: Partial<HourFields>) => void;
  range?: HourRange;
  problem?: string;
};

const HOURS_OF_DAY = Array.from({ length: 24 }, (_, hour) => hour);

export function HoursStep({ fields, onChange, range, problem }: Props) {
  return (
    <FormStep
      number={3}
      title="Hours"
      lead={`The end is the hour after the last one replayed. At most ${MAX_HOURS} hours.`}
      done={!problem}
      aside={<Label tone="grey">Asia/Bangkok, UTC+7</Label>}
    >
      <div className={styles.range}>
        <TextField
          id="from-date"
          type="date"
          label="Start date"
          className={styles.date}
          value={fields.fromDate}
          invalid={!!problem}
          onChange={(event) => {
            onChange({ fromDate: event.target.value });
          }}
        />
        <HourOfDayField
          id="from-hour"
          label="Start hour"
          value={fields.fromHour}
          onChange={(fromHour) => {
            onChange({ fromHour });
          }}
        />
        <span className={text.muted}>to</span>
        <TextField
          id="end-date"
          type="date"
          label="End date"
          className={styles.date}
          value={fields.endDate}
          invalid={!!problem}
          onChange={(event) => {
            onChange({ endDate: event.target.value });
          }}
        />
        <HourOfDayField
          id="end-hour"
          label="End hour"
          value={fields.endHour}
          onChange={(endHour) => {
            onChange({ endHour });
          }}
        />
      </div>
      {problem ? (
        <Notice tone="bad">{problem}</Notice>
      ) : (
        range && (
          <span className={text.second}>
            {counted(range.hours, 'hour')}. Each hour is read from the bucket and replayed on its
            own.
          </span>
        )
      )}
    </FormStep>
  );
}

type HourOfDayFieldProps = {
  id: string;
  label: string;
  value: number;
  onChange: (hourOfDay: number) => void;
};

function HourOfDayField({ id, label, value, onChange }: HourOfDayFieldProps) {
  return (
    <SelectField
      id={id}
      label={label}
      className={styles.hour}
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
