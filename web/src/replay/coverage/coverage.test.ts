import type { CoverageFile } from '../../api/report';
import { sampleReport } from '../../test/replays';
import {
  coveredShare,
  fileRows,
  filterFiles,
  filterGaps,
  gapLabel,
  gapRows,
  gapSentence,
  lineSlices,
  type MeasuredCoverage,
} from './coverage';

function measured(): MeasuredCoverage {
  const { coverage } = sampleReport('done');
  if (coverage.status !== 'measured') throw new Error('the sample must have measured coverage');
  return coverage;
}

const aFile = (path: string, covered: number, missed: number): CoverageFile => ({
  path,
  lines: { covered, partlyCovered: 0, missed },
  gaps: missed === 0 ? [] : [{ lines: { first: 1, last: missed }, kind: 'missed' }],
  coveredLines: [],
});

it('the covered share is the fully covered lines out of all lines', () => {
  expect(coveredShare({ covered: 219, partlyCovered: 2, missed: 3 })).toBeCloseTo(0.9777, 4);
  expect(coveredShare({ covered: 0, partlyCovered: 0, missed: 0 })).toBe(1);
});

it('files are listed with the most gap lines first, then by path', () => {
  const rows = fileRows([
    aFile('b/Two.scala', 9, 1),
    aFile('a/One.scala', 10, 0),
    aFile('c/Three.scala', 5, 5),
    aFile('a/Zero.scala', 10, 0),
  ]);

  expect(rows.map((row) => `${row.gapLines} ${row.path}`)).toEqual([
    '5 c/Three.scala',
    '1 b/Two.scala',
    '0 a/One.scala',
    '0 a/Zero.scala',
  ]);
});

it('a file is shown by its name, with its folder beside it', () => {
  expect(fileRows(measured().files)[0]).toMatchObject({
    path: 'com/example/allocation/LineAllocator.scala',
    name: 'LineAllocator.scala',
    folder: 'com/example/allocation',
    coveredShare: 41 / 46,
    gapLines: 5,
  });
  expect(fileRows([aFile('Root.scala', 1, 0)])[0]).toMatchObject({
    name: 'Root.scala',
    folder: '',
  });
});

it('files can be narrowed by a search and to those with a gap', () => {
  const rows = fileRows(measured().files);

  expect(filterFiles(rows, { q: 'GENERATED', onlyGaps: false }).map((row) => row.name)).toEqual([
    'Codecs.scala',
  ]);
  expect(filterFiles(rows, { q: '', onlyGaps: true }).map((row) => row.name)).toEqual([
    'LineAllocator.scala',
  ]);
});

it('every gap is listed with its lines, its kind and the line a link lands on', () => {
  expect(
    gapRows(fileRows(measured().files)).map(({ label, kind, line, name }) => [
      label,
      kind,
      line,
      name,
    ]),
  ).toEqual([
    ['Line 27', 'partly covered', 27, 'LineAllocator.scala'],
    ['Lines 28-30', 'missed', 28, 'LineAllocator.scala'],
    ['Line 44', 'partly covered', 44, 'LineAllocator.scala'],
  ]);
  expect(gapLabel({ first: 7, last: 7 })).toBe('Line 7');
});

it('a search of the gaps keeps the gaps of the files whose path has the text', () => {
  const gaps = gapRows(fileRows(measured().files));

  expect(filterGaps(gaps, 'lineALLOCATOR')).toEqual(gaps);
  expect(filterGaps(gaps, 'Codecs')).toEqual([]);
});

it('the summary says how many lines have a gap and in how many files', () => {
  expect(gapSentence(measured())).toBe(
    '5 lines were missed or only partly covered (3 missed, 2 partly), in 1 of 3 files.',
  );
});

it('the summary says so when every line was covered', () => {
  const all: MeasuredCoverage = {
    ...measured(),
    lines: { covered: 20, partlyCovered: 0, missed: 0 },
    files: [aFile('a/One.scala', 20, 0)],
  };

  expect(gapSentence(all)).toBe('Every line of 1 file was covered.');
});

it('the ring has a slice per mark, as large as its share of the lines', () => {
  expect(
    lineSlices({ covered: 6, partlyCovered: 1, missed: 3 }).map((slice) => slice.share),
  ).toEqual([0.6, 0.1, 0.3]);
});
