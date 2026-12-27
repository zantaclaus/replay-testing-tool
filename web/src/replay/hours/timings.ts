import type { AttemptTimings, ReplayTimings } from '../../api/replays';
import { durationLabel } from '../../time/duration';
import { localTime } from '../../time/instant';
import type { Tone } from '../../design/tone';
import { short } from '../../words';

/** The steps of an attempt in the order they happen. */
export const STEPS = [
  { key: 'claimMillis', label: 'Queue', means: 'from the hour being queued to its claim' },
  { key: 'imageMillis', label: 'Image', means: 'pulling the image or finding it in the cache' },
  { key: 'jvmStartMillis', label: 'JVM start', means: 'starting the replay JVM' },
  { key: 'waitMillis', label: 'Wait', means: 'from the start of the hour to its first run' },
  { key: 'replayMillis', label: 'Replay', means: 'from the first run to the last' },
  { key: 'saveMillis', label: 'Save', means: 'saving the hour' },
] as const;

export type StepKey = (typeof STEPS)[number]['key'];

export type StepTime = {
  key: StepKey;
  label: string;
  means: string;
  /** No attempt got as far as this step. */
  reached: boolean;
  millis: number;
  /** `1 min 56 s` */
  time: string;
  /** Its part of the time of all steps: `50%`, to the nearest whole percent. */
  percent: string;
};

/** Where the time of some attempts went, step by step. A step no attempt reached has no time. */
export function timeByStep(attempts: AttemptTimings[]): StepTime[] {
  const millisOf = (key: StepKey) =>
    attempts.reduce((sum, attempt) => sum + (attempt[key] ?? 0), 0);
  const all = STEPS.reduce((sum, step) => sum + millisOf(step.key), 0);
  return STEPS.map((step) => {
    const millis = millisOf(step.key);
    const share = all === 0 ? 0 : millis / all;
    return {
      ...step,
      reached: attempts.some((attempt) => attempt[step.key] !== undefined),
      millis,
      time: durationLabel(millis),
      percent: `${Math.round(share * 100)}%`,
    };
  });
}

export const everyAttempt = (timings: ReplayTimings) =>
  timings.hours.flatMap((hour) => hour.attempts);

export type AttemptRow = {
  number: number;
  /** The first eight characters of the instance that tried. */
  instance: string;
  /** `Saved`, `Hour failed: bucket unreachable`, or `In flight` while it has not ended. */
  ending: string;
  tone: Tone;
  /** `09:12:03 to 09:13:05`, in the reader's zone. */
  window: string;
  steps: StepTime[];
};

const endingOf: Record<NonNullable<AttemptTimings['cause']>, { label: string; tone: Tone }> = {
  saved: { label: 'Saved', tone: 'green' },
  'hour failed': { label: 'Hour failed', tone: 'red' },
  'not replayed': { label: 'Not replayed', tone: 'warn' },
  'not saved': { label: 'Not saved', tone: 'red' },
  'jvm lost': { label: 'JVM lost', tone: 'red' },
  'lease lost': { label: 'Lease lost', tone: 'red' },
  released: { label: 'Released', tone: 'warn' },
  stopped: { label: 'Stopped', tone: 'warn' },
};

/** `timeZone` is the reader's own unless a test says otherwise. */
export function attemptRow(attempt: AttemptTimings, timeZone?: string): AttemptRow {
  const at = (instant: Date) => localTime(instant, { seconds: true, timeZone });
  const { cause, failure, endedAt } = attempt;
  return {
    number: attempt.number,
    instance: short(attempt.instance),
    ending: cause ? [endingOf[cause].label, ...(failure ? [failure] : [])].join(': ') : 'In flight',
    tone: cause ? endingOf[cause].tone : 'info',
    window: `${at(attempt.claimedAt)} to ${endedAt ? at(endedAt) : 'now'}`,
    steps: timeByStep([attempt]),
  };
}
