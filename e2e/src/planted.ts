import { readFileSync } from 'node:fs';
import type { Group, Report, Verdict } from '../../web/src/api/report';
import { plantedPath, type HourRange, type MockData } from './stack/mockData';

/** The sample handler images as the loader's planted file names them, and the tag each is pushed under. */
export const tags = { v1: 'PR-1', v2: 'PR-2', 'v2-approved': 'PR-3' } as const;
export type SampleImage = keyof typeof tags;

export interface Outcome {
  verdict: Verdict;
  /** Absent for Match. */
  reason?: Group['reason'];
  runs: number;
}

interface PlantedFile {
  hours: {
    hour: string;
    runs: number;
    expected: { image: SampleImage; handler: string; outcomes: Outcome[] }[];
  }[];
}

const keyOf = ({ verdict, reason }: Outcome) =>
  [verdict, reason?.kind ?? '', reason?.detail ?? ''].join('|');

function summed(outcomes: Outcome[]): Outcome[] {
  const byKey = new Map<string, Outcome>();
  for (const outcome of outcomes) {
    const sum = byKey.get(keyOf(outcome));
    byKey.set(keyOf(outcome), { ...outcome, runs: outcome.runs + (sum?.runs ?? 0) });
  }
  return [...byKey.values()]
    .filter((outcome) => outcome.runs > 0)
    .sort((one, other) => keyOf(one).localeCompare(keyOf(other)));
}

function hoursOf(data: MockData, range: HourRange): PlantedFile['hours'] {
  const file = JSON.parse(readFileSync(plantedPath(data), 'utf8')) as PlantedFile;
  return file.hours.filter(({ hour }) => range.from <= hour && hour <= range.to);
}

export const plantedRuns = (data: MockData, range: HourRange): number =>
  hoursOf(data, range).reduce((sum, hour) => sum + hour.runs, 0);

/** What the loader says a replay of `allocate-order` on this image reports for these hours, summed over them. */
export function plantedOutcomes(data: MockData, image: SampleImage, range: HourRange): Outcome[] {
  return summed(
    hoursOf(data, range)
      .flatMap((hour) => hour.expected)
      .filter((expected) => expected.image === image && expected.handler === 'allocate-order')
      .flatMap((expected) => expected.outcomes),
  );
}

/** A report's groups and its Match runs in the planted file's form, so the two compare with `toEqual`. */
export function reportedOutcomes(report: Report): Outcome[] {
  return summed([
    { verdict: 'match', runs: report.totals.matched },
    ...report.groups.map(({ verdict, reason, runs }) => ({ verdict, reason, runs })),
  ]);
}
