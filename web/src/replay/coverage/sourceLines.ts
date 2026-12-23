import type { CoverageFile, LineRange } from '../../api/report';
import type { LineMark } from './coverage';

export type SourceLine = {
  number: number;
  text: string;
  /** Nothing for a line that holds no code to run: a blank, a comment, a brace. */
  mark?: LineMark;
};

const within = (line: number, { first, last }: LineRange) => line >= first && line <= last;

/** The text of a file, line by line, each with how the replay ran it. */
export function sourceLines(text: string, file: CoverageFile): SourceLine[] {
  const lines = text.split('\n');
  if (lines.at(-1) === '') lines.pop();
  return lines.map((line, index) => {
    const number = index + 1;
    const gap = file.gaps.find((candidate) => within(number, candidate.lines));
    const covered = file.coveredLines.some((range) => within(number, range));
    return { number, text: line, mark: gap?.kind ?? (covered ? 'covered' : undefined) };
  });
}

export type GapPlace = {
  /** Counted from 1, or nothing when the line is in no gap. */
  number?: number;
  previous?: number;
  next?: number;
};

/** Where a line stands among the gaps of its file: the gap it is in, and the lines of its neighbours. */
export function gapPlace(file: CoverageFile, line: number | undefined): GapPlace {
  const starts = file.gaps.map((gap) => gap.lines.first);
  if (line === undefined) return { next: starts[0] };
  const at = file.gaps.findIndex((gap) => within(line, gap.lines));
  return {
    number: at === -1 ? undefined : at + 1,
    previous: starts.findLast((start) => start < (at === -1 ? line : (starts[at] ?? line))),
    next: starts.find((start) => start > line),
  };
}
