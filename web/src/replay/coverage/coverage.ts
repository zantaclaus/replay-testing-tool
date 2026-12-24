import type { Coverage, CoverageFile, LineCounts } from '../../api/report';
import type { DonutSlice } from '../../design/Donut';
import type { Tone } from '../../design/tone';
import { counted } from '../../words';

export type MeasuredCoverage = Extract<Coverage, { status: 'measured' }>;

export type LineMark = 'covered' | 'partly covered' | 'missed';

/** The three marks in the order every ring, legend and count shows them. */
export const LINE_MARKS = [
  { mark: 'covered', label: 'Covered', key: 'covered', tone: 'green', glyph: '✓' },
  {
    mark: 'partly covered',
    label: 'Partly covered',
    key: 'partlyCovered',
    tone: 'warn',
    glyph: '~',
  },
  { mark: 'missed', label: 'Missed', key: 'missed', tone: 'red', glyph: '✕' },
] as const satisfies {
  mark: LineMark;
  label: string;
  key: keyof LineCounts;
  tone: Tone;
  glyph: string;
}[];

/** The slices of a ring of line counts, in the colours of the marks. */
export function lineSlices(lines: LineCounts): DonutSlice[] {
  const total = lineTotal(lines);
  return LINE_MARKS.map(({ key, tone }) => ({
    colour: `var(--tone-${tone}-fill)`,
    share: total === 0 ? 0 : lines[key] / total,
  }));
}

export const lineTotal = (lines: LineCounts) => lines.covered + lines.partlyCovered + lines.missed;

/** Lines that were missed or only partly covered. */
export const gapLines = (lines: LineCounts) => lines.partlyCovered + lines.missed;

/** From 0 to 1; a file with no lines counts as covered. */
export function coveredShare(lines: LineCounts): number {
  const total = lineTotal(lines);
  return total === 0 ? 1 : lines.covered / total;
}

export type FileRow = {
  path: string;
  /** `LineAllocator.scala` */
  name: string;
  /** `com/example/allocation` */
  folder: string;
  coveredShare: number;
  gapLines: number;
};

/** The measured files, the ones with the most gap lines first. */
export function fileRows(files: CoverageFile[]): FileRow[] {
  return files
    .map((file) => {
      const cut = file.path.lastIndexOf('/');
      return {
        path: file.path,
        name: file.path.slice(cut + 1),
        folder: file.path.slice(0, Math.max(cut, 0)),
        coveredShare: coveredShare(file.lines),
        gapLines: gapLines(file.lines),
      };
    })
    .sort((a, b) => b.gapLines - a.gapLines || a.path.localeCompare(b.path));
}

export type FileFilter = { q: string; onlyGaps: boolean };

const pathHas = (q: string) => {
  const wanted = q.trim().toLowerCase();
  return ({ path }: { path: string }) => path.toLowerCase().includes(wanted);
};

export const filterFiles = (rows: FileRow[], { q, onlyGaps }: FileFilter): FileRow[] =>
  rows.filter((row) => !onlyGaps || row.gapLines > 0).filter(pathHas(q));

export type GapRow = {
  path: string;
  name: string;
  /** The first line of the gap, which is where a link to it lands. */
  line: number;
  /** `Line 27` or `Lines 28-30` */
  label: string;
  kind: 'missed' | 'partly covered';
};

export const gapLabel = ({ first, last }: { first: number; last: number }) =>
  first === last ? `Line ${first}` : `Lines ${first}-${last}`;

/** Every gap of every file: files with the most gap lines first, then down each file. */
export function gapRows(files: CoverageFile[]): GapRow[] {
  const byPath = new Map(files.map((file) => [file.path, file]));
  return fileRows(files).flatMap((row) =>
    (byPath.get(row.path)?.gaps ?? []).map((gap) => ({
      path: row.path,
      name: row.name,
      line: gap.lines.first,
      label: gapLabel(gap.lines),
      kind: gap.kind,
    })),
  );
}

/** The gaps of the files whose path has the search text. */
export const filterGaps = (rows: GapRow[], q: string): GapRow[] => rows.filter(pathHas(q));

/** `5 lines were missed or only partly covered (3 missed, 2 partly), in 1 of 3 files.` */
export function gapSentence({ lines, files }: MeasuredCoverage): string {
  const gaps = gapLines(lines);
  if (gaps === 0) return `Every line of ${counted(files.length, 'file')} was covered.`;
  const withGap = files.filter((file) => gapLines(file.lines) > 0).length;
  return `${counted(gaps, 'line')} ${gaps === 1 ? 'was' : 'were'} missed or only partly covered (${lines.missed} missed, ${lines.partlyCovered} partly), in ${withGap} of ${counted(files.length, 'file')}.`;
}
