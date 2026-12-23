import { durationLabel } from './duration';

it('a duration is told in the unit a reader would say it in', () => {
  expect(durationLabel(41)).toBe('41 ms');
  expect(durationLabel(6_120)).toBe('6.1 s');
  expect(durationLabel(59_949)).toBe('59.9 s');
  expect(durationLabel(84_210)).toBe('1 min 24 s');
  expect(durationLabel(120_000)).toBe('2 min 0 s');
  expect(durationLabel(4_920_000)).toBe('1 h 22 min');
});
