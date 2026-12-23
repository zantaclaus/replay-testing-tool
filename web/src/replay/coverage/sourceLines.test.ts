import type { CoverageFile } from '../../api/report';
import { gapPlace, sourceLines } from './sourceLines';

const file: CoverageFile = {
  path: 'com/example/Allocator.scala',
  lines: { covered: 4, partlyCovered: 1, missed: 2 },
  gaps: [
    { lines: { first: 4, last: 4 }, kind: 'partly covered' },
    { lines: { first: 6, last: 7 }, kind: 'missed' },
  ],
  coveredLines: [
    { first: 2, last: 3 },
    { first: 5, last: 5 },
    { first: 9, last: 9 },
  ],
};

const TEXT = ['package x', 'a', 'b', 'if c', 'd', 'e', 'f', '', 'g'].join('\n');

it('every line of the text gets its number and how the replay ran it', () => {
  expect(sourceLines(`${TEXT}\n`, file).map(({ number, mark }) => [number, mark])).toEqual([
    [1, undefined],
    [2, 'covered'],
    [3, 'covered'],
    [4, 'partly covered'],
    [5, 'covered'],
    [6, 'missed'],
    [7, 'missed'],
    [8, undefined],
    [9, 'covered'],
  ]);
});

it('the text of a line is kept as it is, indentation included', () => {
  expect(sourceLines('  a\n\tb', file).map((line) => line.text)).toEqual(['  a', '\tb']);
});

it('the newline that ends a file adds no line', () => {
  expect(sourceLines('a\nb\n', file)).toHaveLength(2);
  expect(sourceLines('a\nb', file)).toHaveLength(2);
});

it('with no line pointed at, the next gap is the first one', () => {
  expect(gapPlace(file, undefined)).toEqual({ next: 4 });
});

it('a line inside a gap tells which gap it is and where its neighbours start', () => {
  expect(gapPlace(file, 4)).toEqual({ number: 1, previous: undefined, next: 6 });
  expect(gapPlace(file, 7)).toEqual({ number: 2, previous: 4, next: undefined });
});

it('a line between gaps is in none, and still has neighbours', () => {
  expect(gapPlace(file, 5)).toEqual({ number: undefined, previous: 4, next: 6 });
});
