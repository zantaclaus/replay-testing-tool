import type { Image } from '../api/images';
import type { StartReplay } from '../api/replays';
import {
  addHours,
  dateOf,
  hourAt,
  hourOf,
  hourOfDay,
  hoursReplayed,
  type Hour,
} from '../time/hour';
import { isImageReference, pinReference } from './imageReference';
import type { Prefill } from './prefill';

export const MAX_HOURS = 744;
export const MAX_LANES = 64;

/** The New replay form as its fields hold it. The end is the hour after the last one replayed. */
export type ReplayForm = {
  image: string;
  handler: string;
  fromDate: string;
  fromHour: number;
  endDate: string;
  endHour: number;
  /** Empty for the instance's own number of lanes. */
  lanes: string;
  coverage: boolean;
};

/**
 * The form as it opens: filled from "Replay again" where the URL says so, and otherwise set to
 * yesterday in Asia/Bangkok, a full day. Coverage always starts on.
 */
export function initialForm(prefill: Prefill, now: Date): ReplayForm {
  const thisHour = hourAt(now);
  const today = addHours(thisHour, -hourOfDay(thisHour));
  const from = prefill.from ?? addHours(today, -24);
  const end = addHours(prefill.to ?? addHours(from, 23), 1);
  return {
    image: prefill.image ?? '',
    handler: prefill.handler ?? '',
    fromDate: dateOf(from),
    fromHour: hourOfDay(from),
    endDate: dateOf(end),
    endHour: hourOfDay(end),
    lanes: prefill.lanes ?? '',
    coverage: true,
  };
}

export type HourRange = { from: Hour; to: Hour; hours: number };

/** The hours picked, once both dates are complete. `hours` is below 1 when the end is not after the start. */
export function rangeOf(form: ReplayForm): HourRange | undefined {
  const from = hourOf(form.fromDate, form.fromHour);
  const end = hourOf(form.endDate, form.endHour);
  if (!from || !end) return undefined;
  const to = addHours(end, -1);
  return { from, to, hours: hoursReplayed(from, to) };
}

/** The handler picked, if the image has it. */
export const handlerOf = (form: ReplayForm, image: Image | undefined) =>
  image?.handlers.includes(form.handler) ? form.handler : undefined;

function lanesOf(form: ReplayForm): number | undefined | 'invalid' {
  if (form.lanes.trim() === '') return undefined;
  const lanes = Number(form.lanes);
  return Number.isInteger(lanes) && lanes >= 1 && lanes <= MAX_LANES ? lanes : 'invalid';
}

const STEPS = ['image', 'handler', 'hours', 'lanes'] as const;

export type Step = (typeof STEPS)[number];

export type FormCheck = {
  /** What is still wrong or missing, by step. */
  problems: Partial<Record<Step, string>>;
  /** The request to send, once nothing is wrong. */
  request?: StartReplay;
};

/** Checks the form against the image its reference was found to name, if it was found. */
export function checkForm(form: ReplayForm, image: Image | undefined): FormCheck {
  const range = rangeOf(form);
  const handler = handlerOf(form, image);
  const lanes = lanesOf(form);
  const problems = {
    image: imageProblem(form.image.trim(), image),
    handler: handler ? undefined : 'Pick a handler.',
    hours: hoursProblem(range),
    lanes: lanes === 'invalid' ? `Lanes must be a whole number from 1 to ${MAX_LANES}.` : undefined,
  };
  const ready = image && handler && range && lanes !== 'invalid' && !firstProblem({ problems });
  return {
    problems,
    request: ready
      ? {
          image: pinReference(image.pin),
          handler,
          from: range.from,
          to: range.to,
          lanes,
          coverage: form.coverage,
        }
      : undefined,
  };
}

/** The first thing to put right, in the order of the form. */
export const firstProblem = ({ problems }: Pick<FormCheck, 'problems'>) =>
  STEPS.map((step) => problems[step]).find(Boolean);

function imageProblem(reference: string, image: Image | undefined): string | undefined {
  if (reference === '') return 'Type a commit or pick an image.';
  if (!isImageReference(reference))
    return 'An image is a commit of 8 to 40 hex characters, a PR-<n> tag or a pin.';
  return image ? undefined : 'Waiting for the image.';
}

function hoursProblem(range: HourRange | undefined): string | undefined {
  if (!range) return 'Pick the start and the end.';
  if (range.hours < 1) return 'The end must be after the start.';
  if (range.hours > MAX_HOURS) return `A replay covers at most 31 days (${MAX_HOURS} hours).`;
  return undefined;
}
