import { z } from 'zod';

/**
 * An hour of recorded runs, `yyyyMMddHH` in Asia/Bangkok.
 *
 * Bangkok has no daylight saving, so every sum here is done on the wall clock with UTC
 * arithmetic and never touches the zone of the browser.
 */
export const hourSchema = z
  .string()
  .regex(/^\d{10}$/)
  .refine((text) => formatWallClock(wallClockOf(text)) === text)
  .brand('Hour');

export type Hour = z.infer<typeof hourSchema>;

export const HOUR_ZONE = 'Asia/Bangkok';

const BANGKOK_OFFSET_MILLIS = 7 * 3_600_000;
const HOUR_MILLIS = 3_600_000;
const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

const pad = (value: number, length = 2) => String(value).padStart(length, '0');

/** The Bangkok wall clock of an hour, held as the UTC instant with the same digits. */
function wallClockOf(hour: string): Date {
  return new Date(
    Date.UTC(
      Number(hour.slice(0, 4)),
      Number(hour.slice(4, 6)) - 1,
      Number(hour.slice(6, 8)),
      Number(hour.slice(8, 10)),
    ),
  );
}

function formatWallClock(wallClock: Date): string {
  return (
    pad(wallClock.getUTCFullYear(), 4) +
    pad(wallClock.getUTCMonth() + 1) +
    pad(wallClock.getUTCDate()) +
    pad(wallClock.getUTCHours())
  );
}

const hourOfWallClock = (wallClock: Date) => formatWallClock(wallClock) as Hour;

export function parseHour(text: string | null | undefined): Hour | undefined {
  const parsed = hourSchema.safeParse(text);
  return parsed.success ? parsed.data : undefined;
}

/** The hour that holds an instant. */
export function hourAt(instant: Date): Hour {
  return hourOfWallClock(new Date(instant.getTime() + BANGKOK_OFFSET_MILLIS));
}

/** 00:00 of the day before the one that holds an instant. */
export function startOfYesterday(now: Date): Hour {
  const thisHour = hourAt(now);
  return addHours(thisHour, -hourOfDay(thisHour) - 24);
}

export function addHours(hour: Hour, count: number): Hour {
  return hourOfWallClock(new Date(wallClockOf(hour).getTime() + count * HOUR_MILLIS));
}

/** How many hours a replay of `from` to `to` covers; both ends are replayed. */
export function hoursReplayed(from: Hour, to: Hour): number {
  return (wallClockOf(to).getTime() - wallClockOf(from).getTime()) / HOUR_MILLIS + 1;
}

/** The value of a date input, `yyyy-MM-dd`. */
export function dateOf(hour: Hour): string {
  return `${hour.slice(0, 4)}-${hour.slice(4, 6)}-${hour.slice(6, 8)}`;
}

export function hourOfDay(hour: Hour): number {
  return Number(hour.slice(8, 10));
}

/** The hour picked with a date input and an hour of the day, or nothing while the date is incomplete. */
export function hourOf(date: string, hourOfDay: number): Hour | undefined {
  return parseHour(date.replaceAll('-', '') + pad(hourOfDay));
}

export const hourOfDayLabel = (hourOfDay: number) => `${pad(hourOfDay)}:00`;

/** `8 Dec 00:00` */
export function hourLabel(hour: Hour): string {
  const wallClock = wallClockOf(hour);
  return `${dayLabel(wallClock)} ${hourOfDayLabel(wallClock.getUTCHours())}`;
}

/** `8 Dec` */
export function hourDayLabel(hour: Hour): string {
  return dayLabel(wallClockOf(hour));
}

/** `8 Dec 00:00 - 9 Dec 00:00`: from the start of the first hour to the end of the last. */
export function hourRangeLabel(from: Hour, to: Hour): string {
  return `${hourLabel(from)} - ${hourLabel(addHours(to, 1))}`;
}

/** `8 Dec 08:00 to 19:00`, `8 Dec 22:00 to 9 Dec 03:00` or, for one hour, `8 Dec 08:00`. */
export function hourSpanLabel(first: Hour, last: Hour): string {
  if (first === last) return hourLabel(first);
  const end = dateOf(first) === dateOf(last) ? hourOfDayLabel(hourOfDay(last)) : hourLabel(last);
  return `${hourLabel(first)} to ${end}`;
}

function dayLabel(wallClock: Date): string {
  return `${wallClock.getUTCDate()} ${MONTHS[wallClock.getUTCMonth()] ?? ''}`;
}
