/** The parts of the API's bodies the tests read. The exact shapes are the samples in `contract/`. */

export type Verdict = 'match' | 'expected mismatch' | 'mismatch' | "couldn't replay";
export type ReplayStatus = 'queued' | 'running' | 'finalizing' | 'done' | 'failed' | 'stopped';
export type HourStatus = 'queued' | 'running' | 'finished' | 'failed' | 'stopped';

export interface StartReplay {
  image: string;
  handler: string;
  from: string;
  to: string;
  lanes?: number;
  coverage?: boolean;
}

export interface Totals {
  matched: number;
  expectedMismatch: number;
  mismatch: number;
  couldNotReplay: number;
  replayErrors: number;
  runs: number;
  errorShare: number;
}

export interface Reason {
  kind: string;
  detail: string;
}

export interface Group {
  verdict: Verdict;
  reason: Reason;
  runs: number;
  share: number;
  firstHour: string;
  lastHour: string;
  examples: { hour: string; runId: string }[];
  differences?: { kept: { path: string; kind: string }[]; total: number };
}

export interface RuleRuns {
  rule: { kind: string; pattern: string; approved: boolean; why: string };
  runs: number;
}

export interface ReportHour {
  hour: string;
  status: HourStatus;
  attempts: number;
  totals: Totals;
  replayMillis?: number;
}

export interface LineRange {
  first: number;
  last: number;
}

export interface CoverageFile {
  path: string;
  lines: { covered: number; partlyCovered: number; missed: number };
  gaps: { lines: LineRange; kind: 'missed' | 'partly covered' }[];
  coveredLines: LineRange[];
}

export type Coverage =
  | { status: 'off' | 'not measured' }
  | { status: 'measured'; lines: CoverageFile['lines']; classes: number; files: CoverageFile[] };

export interface SignOffCheck {
  check: string;
  passed: boolean;
}

export interface Report {
  totals: Totals;
  groups: Group[];
  rules: RuleRuns[];
  hours: ReportHour[];
  coverage: Coverage;
  signOff: { checks: SignOffCheck[]; ready: boolean };
  warnings: string[];
}

export interface ReplaySummary {
  id: string;
  handler: string;
  image: { commit: string; digest: string };
  from: string;
  to: string;
  lanes: number;
  coverage: boolean;
  status: ReplayStatus;
  hours: Record<'total' | HourStatus, number>;
  totals: Totals;
  readyToSignOff?: boolean;
}

export interface ReplayDetail {
  replay: ReplaySummary;
  hours: { hour: string; status: HourStatus; attempt: number }[];
  report?: Report;
}

export interface Attempt {
  number: number;
  instance: string;
  /** Absent while the attempt is in flight. */
  cause?: 'saved' | 'hour failed' | 'jvm lost' | 'lease lost' | 'released' | 'stopped';
  replayMillis?: number;
}

export interface ReplayTimings {
  hours: { hour: string; attempts: Attempt[] }[];
}

export interface Image {
  pin: { commit: string; digest: string };
  tag?: string;
  handlers: string[];
}

export interface SpeedTest {
  id: string;
  source: 'warehouse' | 's3';
  hour: string;
  status: 'running' | 'done' | 'failed';
  rows?: number;
  bytes?: number;
}

export interface ServiceReadiness {
  database: string;
  registry: string;
  bucket: string;
  queue: { workers: number; busy: number; waiting: number };
  /** Of the instance that answers, not of its replay JVM. */
  memory: { heapUsedBytes: number; heapMaxBytes: number; nonHeapUsedBytes: number };
}
