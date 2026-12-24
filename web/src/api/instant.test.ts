import { instantSchema } from './instant';

it('reads an instant written in UTC, with or without a fraction of a second', () => {
  expect(instantSchema.parse('2026-12-23T23:19:10Z')).toEqual(
    new Date(Date.UTC(2026, 11, 23, 23, 19, 10)),
  );
  expect(instantSchema.parse('2026-12-23T23:19:10.250417Z').getTime()).toBe(
    Date.UTC(2026, 11, 23, 23, 19, 10, 250),
  );
});

it.each([null, 0, true, '', '2026-12-23', '2026-12-24T06:19:10+07:00'])(
  'does not read %j as an instant',
  (value) => {
    expect(instantSchema.safeParse(value).success).toBe(false);
  },
);
