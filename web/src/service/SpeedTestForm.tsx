import { useState, type SubmitEvent } from 'react';
import { speedTestSourceSchema, type StartSpeedTest } from '../api/speedTests';
import { Button } from '../design/Button';
import { SelectField } from '../design/SelectField';
import { HourOfDayField } from '../time/HourOfDayField';
import { TextField } from '../design/TextField';
import { dateOf, hourOf, startOfYesterday } from '../time/hour';
import styles from './SpeedTestForm.module.css';
import { sourceName } from './speedTestRow';

type Props = {
  onStart: (test: StartSpeedTest) => void;
  starting: boolean;
};

/** Picks a source and one hour in Asia/Bangkok; opens on the start of yesterday. */
export function SpeedTestForm({ onStart, starting }: Props) {
  const [yesterday] = useState(() => startOfYesterday(new Date()));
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
      <HourOfDayField
        id="speed-test-hour"
        label="Hour"
        className={styles.hour}
        value={ofDay}
        onChange={setOfDay}
      />
      <Button type="submit" size="large" disabled={!hour || starting}>
        {starting ? 'Starting…' : 'Start speed test'}
      </Button>
    </form>
  );
}
