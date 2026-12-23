import { useState, type SubmitEvent } from 'react';
import { speedTestSourceSchema, type StartSpeedTest } from '../api/speedTests';
import { Button } from '../design/Button';
import { SelectField } from '../design/SelectField';
import { TextField } from '../design/TextField';
import { addHours, dateOf, hourAt, hourOf, hourOfDay, hourOfDayLabel } from '../time/hour';
import styles from './SpeedTestForm.module.css';
import { sourceName } from './speedTestRow';

type Props = {
  onStart: (test: StartSpeedTest) => void;
  starting: boolean;
};

const HOURS_OF_DAY = Array.from({ length: 24 }, (_, hour) => hour);

/** Picks a source and one hour in Asia/Bangkok; opens on the start of yesterday. */
export function SpeedTestForm({ onStart, starting }: Props) {
  const [yesterday] = useState(() => {
    const thisHour = hourAt(new Date());
    return addHours(thisHour, -hourOfDay(thisHour) - 24);
  });
  const [source, setSource] = useState<StartSpeedTest['source']>('s3');
  const [date, setDate] = useState(dateOf(yesterday));
  const [ofDay, setOfDay] = useState(0);
  const hour = hourOf(date, ofDay);

  const submit = (event: SubmitEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (hour) onStart({ source, hour });
  };

  return (
    <form className={styles.form} onSubmit={submit} noValidate>
      <SelectField
        id="speed-test-source"
        label="Source"
        className={styles.source}
        value={source}
        onChange={(event) => {
          setSource(speedTestSourceSchema.parse(event.target.value));
        }}
      >
        {speedTestSourceSchema.options.map((option) => (
          <option key={option} value={option}>
            {sourceName[option]}
          </option>
        ))}
      </SelectField>
      <TextField
        id="speed-test-date"
        type="date"
        label="Date"
        className={styles.date}
        value={date}
        invalid={!hour}
        onChange={(event) => {
          setDate(event.target.value);
        }}
      />
      <SelectField
        id="speed-test-hour"
        label="Hour"
        className={styles.hour}
        value={ofDay}
        onChange={(event) => {
          setOfDay(Number(event.target.value));
        }}
      >
        {HOURS_OF_DAY.map((option) => (
          <option key={option} value={option}>
            {hourOfDayLabel(option)}
          </option>
        ))}
      </SelectField>
      <Button type="submit" size="large" disabled={!hour || starting}>
        {starting ? 'Starting…' : 'Start speed test'}
      </Button>
    </form>
  );
}
