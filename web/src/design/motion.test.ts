import { entranceDelay } from './motion';

it('the first parts of a list enter one after the other', () => {
  expect([0, 1, 2].map(entranceDelay)).toEqual([0, 0.035, 0.07]);
});

it('the last row of the longest list enters within half a second', () => {
  const HOURS_OF_31_DAYS = 744;

  expect(entranceDelay(HOURS_OF_31_DAYS - 1)).toBeLessThan(0.5);
});
