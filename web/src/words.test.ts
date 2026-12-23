import { counted, ordinal, sentenceCase, shareLabel, short } from './words';

it('fixed words start a line with a capital and are otherwise unchanged', () => {
  expect(sentenceCase('no hour finished')).toBe('No hour finished');
});

it('a count is written with its noun in the singular or the plural', () => {
  expect(counted(1, 'hour')).toBe('1 hour');
  expect(counted(0, 'hour')).toBe('0 hours');
  expect(counted(1352, 'run')).toBe('1,352 runs');
});

it('a queue position is written as an ordinal', () => {
  expect([1, 2, 3, 4, 11, 12, 13, 21, 22, 103].map(ordinal)).toEqual([
    '1st',
    '2nd',
    '3rd',
    '4th',
    '11th',
    '12th',
    '13th',
    '21st',
    '22nd',
    '103rd',
  ]);
});

it('a commit or an id is named by its first eight characters', () => {
  expect(short('7d3c0e5a9b1f4c2d8e6a0b3f5c7d9e1a2b4c6d80')).toBe('7d3c0e5a');
});

it('a share is a percentage with two decimals, or two digits when it is tiny', () => {
  expect(shareLabel(0.989091)).toBe('98.90%');
  expect(shareLabel(0.29)).toBe('29.00%');
  expect(shareLabel(0.0012)).toBe('0.12%');
  expect(shareLabel(0.000035)).toBe('0.0035%');
});

it('only a full share reads 100% and only an empty one reads 0%', () => {
  expect(shareLabel(1)).toBe('100%');
  expect(shareLabel(0.999999)).toBe('99.99%');
  expect(shareLabel(0)).toBe('0%');
  expect(shareLabel(0.0000001)).toBe('0.00001%');
});
