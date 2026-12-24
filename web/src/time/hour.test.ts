import {
  addHours,
  dateOf,
  hourAt,
  hourDayLabel,
  hourLabel,
  hourOf,
  hourOfDay,
  hourRangeLabel,
  hourSpanLabel,
  hoursReplayed,
  parseHour,
  startOfYesterday,
  type Hour,
} from './hour';

const hour = (text: string) => text as Hour;

describe.each(['Asia/Bangkok', 'America/Los_Angeles', 'Pacific/Kiritimati', 'UTC'])(
  'with the process time zone set to %s',
  (zone) => {
    beforeEach(() => {
      vi.stubEnv('TZ', zone);
    });

    it('the process really is in that zone', () => {
      expect(new Intl.DateTimeFormat().resolvedOptions().timeZone).toBe(zone);
    });

    it('an instant falls in the Asia/Bangkok hour that holds it', () => {
      expect(hourAt(new Date('2026-12-07T17:00:00Z'))).toBe('2026120800');
      expect(hourAt(new Date('2026-12-07T16:59:59Z'))).toBe('2026120723');
    });

    it('an hour is labelled with its Asia/Bangkok day and time', () => {
      expect(hourLabel(hour('2026120800'))).toBe('8 Dec 00:00');
      expect(hourLabel(hour('2026113023'))).toBe('30 Nov 23:00');
      expect(hourDayLabel(hour('2026120800'))).toBe('8 Dec');
    });

    it('a span of hours names its day once when it stays within one day', () => {
      expect(hourSpanLabel(hour('2026120808'), hour('2026120819'))).toBe('8 Dec 08:00 to 19:00');
      expect(hourSpanLabel(hour('2026120822'), hour('2026120903'))).toBe(
        '8 Dec 22:00 to 9 Dec 03:00',
      );
      expect(hourSpanLabel(hour('2026120808'), hour('2026120808'))).toBe('8 Dec 08:00');
    });

    it('a range is labelled from the start of its first hour to the end of its last', () => {
      expect(hourRangeLabel(hour('2026120800'), hour('2026120823'))).toBe(
        '8 Dec 00:00 - 9 Dec 00:00',
      );
    });

    it('adding hours crosses days, months and years', () => {
      expect(addHours(hour('2026120823'), 1)).toBe('2026120900');
      expect(addHours(hour('2026113023'), 1)).toBe('2026120100');
      expect(addHours(hour('2026123123'), 1)).toBe('2027010100');
      expect(addHours(hour('2026030100'), -1)).toBe('2026022823');
    });

    it('a replay counts both its first and its last hour', () => {
      expect(hoursReplayed(hour('2026120800'), hour('2026120800'))).toBe(1);
      expect(hoursReplayed(hour('2026120800'), hour('2026120802'))).toBe(3);
      expect(hoursReplayed(hour('2026120100'), hour('2026123123'))).toBe(744);
    });

    it('a picked date and hour of the day make an hour, and an hour gives them back', () => {
      const picked = hourOf('2026-12-08', 7);

      expect(picked).toBe('2026120807');
      expect(dateOf(hour('2026120807'))).toBe('2026-12-08');
      expect(hourOfDay(hour('2026120807'))).toBe(7);
    });
  },
);

it('yesterday starts at 00:00 of the Asia/Bangkok day before the one an instant falls in', () => {
  expect(startOfYesterday(new Date('2026-12-08T16:59:59Z'))).toBe('2026120700');
  expect(startOfYesterday(new Date('2026-12-08T17:00:00Z'))).toBe('2026120800');
});

it('an incomplete date makes no hour', () => {
  expect(hourOf('', 0)).toBeUndefined();
});

it('text that is not ten digits of a real date and hour is not an hour', () => {
  expect(parseHour('2026120800')).toBe('2026120800');
  expect(parseHour('20261208')).toBeUndefined();
  expect(parseHour('2026120824')).toBeUndefined();
  expect(parseHour('2026023000')).toBeUndefined();
  expect(parseHour(null)).toBeUndefined();
});
