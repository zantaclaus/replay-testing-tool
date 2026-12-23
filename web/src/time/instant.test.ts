import { ago, localDate, localTime } from './instant';

const now = new Date('2026-12-12T19:15:00Z');
const before = (millis: number) => new Date(now.getTime() - millis);

it('an elapsed time is told in its largest whole unit', () => {
  expect(ago(before(20_000), now)).toBe('just now');
  expect(ago(before(17 * 60_000 + 30_000), now)).toBe('17 min ago');
  expect(ago(before(5 * 3_600_000), now)).toBe('5 h ago');
  expect(ago(before(24 * 3_600_000), now)).toBe('1 day ago');
  expect(ago(before(3 * 24 * 3_600_000), now)).toBe('3 days ago');
});

it('an instant ahead of the clock of the browser is just now', () => {
  expect(ago(new Date(now.getTime() + 5_000), now)).toBe('just now');
});

it('an instant is shown as a date and a time in the zone asked for', () => {
  const instant = new Date('2026-12-12T18:58:02Z');

  expect(localDate(instant, 'Asia/Bangkok')).toBe('13 Dec 2026');
  expect(localTime(instant, { timeZone: 'Asia/Bangkok' })).toBe('01:58');
  expect(localTime(instant, { timeZone: 'UTC', seconds: true })).toBe('18:58:02');
});
