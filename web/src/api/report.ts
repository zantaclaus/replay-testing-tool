import { z } from 'zod';
import { instantSchema } from './instant';
import { hourSchema } from '../time/hour';
import { totalsSchema } from './totals';

export const verdictSchema = z.enum(['match', 'expected mismatch', 'mismatch', "couldn't replay"]);

const reasonKindSchema = z.enum([
  'out of scope',
  'missing data',
  'bad input',
  'timeout',
  'unit failed',
  'unrecorded call',
  'new-path error',
  'difference',
  'approved rules',
]);

const differenceSchema = z.object({
  path: z.string(),
  kind: z.enum(['missing', 'added', 'changed', 'type']),
});

const groupSchema = z.object({
  verdict: verdictSchema,
  reason: z.object({ kind: reasonKindSchema, detail: z.string() }),
  runs: z.number(),
  share: z.number(),
  firstHour: hourSchema,
  lastHour: hourSchema,
  examples: z.array(z.object({ hour: hourSchema, runId: z.string() })),
  differences: z.object({ kept: z.array(differenceSchema), total: z.number() }).optional(),
});

const ruleRunsSchema = z.object({
  rule: z.object({
    kind: z.enum(['ignore', 'presence', 'mask', 'expected']),
    pattern: z.string(),
    approved: z.boolean(),
    why: z.string(),
  }),
  runs: z.number(),
});

const reportHourSchema = z.object({
  hour: hourSchema,
  status: z.enum(['queued', 'running', 'finished', 'failed', 'stopped']),
  failure: z.string().optional(),
  attempts: z.number(),
  totals: totalsSchema,
  replayMillis: z.number().optional(),
  startedAt: instantSchema.optional(),
  finishedAt: instantSchema.optional(),
});

const lineRangeSchema = z.object({ first: z.number(), last: z.number() });

const lineCountsSchema = z.object({
  covered: z.number(),
  partlyCovered: z.number(),
  missed: z.number(),
});

const coverageFileSchema = z.object({
  path: z.string(),
  lines: lineCountsSchema,
  gaps: z.array(z.object({ lines: lineRangeSchema, kind: z.enum(['missed', 'partly covered']) })),
  coveredLines: z.array(lineRangeSchema),
  sourceSkipped: z.string().optional(),
});

const coverageSchema = z.discriminatedUnion('status', [
  z.object({ status: z.literal('off') }),
  z.object({ status: z.literal('not measured') }),
  z.object({
    status: z.literal('measured'),
    lines: lineCountsSchema,
    classes: z.number(),
    files: z.array(coverageFileSchema),
    skippedSources: z.array(z.object({ reason: z.string(), files: z.number() })),
  }),
]);

const passed = { passed: z.boolean() };

const signOffCheckSchema = z.discriminatedUnion('check', [
  z.object({
    check: z.literal('every hour finished'),
    finished: z.number(),
    total: z.number(),
    ...passed,
  }),
  z.object({ check: z.literal('error share'), share: z.number(), atMost: z.number(), ...passed }),
  z.object({ check: z.literal('full days'), days: z.number(), atLeast: z.number(), ...passed }),
  z.object({ check: z.literal('coverage measured'), measured: z.boolean(), ...passed }),
  z.object({
    check: z.literal('coverage gaps'),
    longestGap: z.number().optional(),
    atMost: z.number(),
    ...passed,
  }),
]);

export const reportSchema = z.object({
  totals: totalsSchema,
  groups: z.array(groupSchema),
  rules: z.array(ruleRunsSchema),
  hours: z.array(reportHourSchema),
  coverage: coverageSchema,
  signOff: z.object({ checks: z.array(signOffCheckSchema), ready: z.boolean() }),
  warnings: z.array(z.string()),
});

export type Verdict = z.infer<typeof verdictSchema>;
export type Difference = z.infer<typeof differenceSchema>;
export type Group = z.infer<typeof groupSchema>;
export type RuleRuns = z.infer<typeof ruleRunsSchema>;
export type ReportHour = z.infer<typeof reportHourSchema>;
export type LineRange = z.infer<typeof lineRangeSchema>;
export type LineCounts = z.infer<typeof lineCountsSchema>;
export type CoverageFile = z.infer<typeof coverageFileSchema>;
export type Coverage = z.infer<typeof coverageSchema>;
export type SignOffCheck = z.infer<typeof signOffCheckSchema>;
export type Report = z.infer<typeof reportSchema>;
