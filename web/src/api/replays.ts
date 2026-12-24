import { z } from 'zod';
import { instantSchema } from './instant';
import { hourSchema } from '../time/hour';
import { getJson, post, postJson } from './http';
import { imagePinSchema } from './images';
import { reportSchema } from './report';
import { totalsSchema } from './totals';

export const replayStatusSchema = z.enum([
  'queued',
  'running',
  'finalizing',
  'done',
  'failed',
  'stopped',
]);

export const hourStatusSchema = z.enum(['queued', 'running', 'finished', 'failed', 'stopped']);

const hourStatusCountsSchema = z.object({
  total: z.number(),
  queued: z.number(),
  running: z.number(),
  finished: z.number(),
  failed: z.number(),
  stopped: z.number(),
});

export const replaySummarySchema = z.object({
  id: z.uuid(),
  handler: z.string(),
  image: imagePinSchema,
  from: hourSchema,
  to: hourSchema,
  lanes: z.number(),
  coverage: z.boolean(),
  status: replayStatusSchema,
  failure: z.string().optional(),
  requestedAt: instantSchema,
  startedAt: instantSchema.optional(),
  finishedAt: instantSchema.optional(),
  queuePosition: z.number().optional(),
  readyToSignOff: z.boolean().optional(),
  hours: hourStatusCountsSchema,
  totals: totalsSchema,
});

const hourProgressSchema = z.object({
  hour: hourSchema,
  status: hourStatusSchema,
  failure: z.string().optional(),
  attempt: z.number(),
  runsDone: z.number(),
  runsTotal: z.number().optional(),
  totals: totalsSchema,
  claimedAt: instantSchema.optional(),
  finishedAt: instantSchema.optional(),
});

export const replayListSchema = z.object({ replays: z.array(replaySummarySchema) });

export const replayDetailSchema = z.object({
  replay: replaySummarySchema,
  hours: z.array(hourProgressSchema),
  report: reportSchema.optional(),
});

export const startReplaySchema = z.object({
  image: z.string(),
  handler: z.string(),
  from: hourSchema,
  to: hourSchema,
  lanes: z.number().optional(),
  coverage: z.boolean().optional(),
});

export const replayStartedSchema = z.object({ id: z.uuid() });

const attemptTimingsSchema = z.object({
  number: z.number(),
  instance: z.uuid(),
  claimedAt: instantSchema,
  endedAt: instantSchema.optional(),
  cause: z
    .enum(['saved', 'hour failed', 'jvm lost', 'lease lost', 'released', 'stopped'])
    .optional(),
  failure: z.string().optional(),
  claimMillis: z.number().optional(),
  imageMillis: z.number().optional(),
  jvmStartMillis: z.number().optional(),
  waitMillis: z.number().optional(),
  replayMillis: z.number().optional(),
  saveMillis: z.number().optional(),
});

export const replayTimingsSchema = z.object({
  hours: z.array(z.object({ hour: hourSchema, attempts: z.array(attemptTimingsSchema) })),
});

export const sourceTextSchema = z.object({ path: z.string(), text: z.string() });

export type ReplayStatus = z.infer<typeof replayStatusSchema>;
export type HourStatus = z.infer<typeof hourStatusSchema>;
export type ReplaySummary = z.infer<typeof replaySummarySchema>;
export type HourProgress = z.infer<typeof hourProgressSchema>;
export type ReplayDetail = z.infer<typeof replayDetailSchema>;
export type StartReplay = z.infer<typeof startReplaySchema>;
export type AttemptTimings = z.infer<typeof attemptTimingsSchema>;
export type ReplayTimings = z.infer<typeof replayTimingsSchema>;

const replayPath = (id: string) => `/replays/${encodeURIComponent(id)}`;
const sourcePath = (path: string) => path.split('/').map(encodeURIComponent).join('/');

export const listReplays = () => getJson('/replays', replayListSchema);
export const getReplay = (id: string) => getJson(replayPath(id), replayDetailSchema);
export const getReplayTimings = (id: string) =>
  getJson(`${replayPath(id)}/timings`, replayTimingsSchema);
export const getSourceText = (id: string, path: string) =>
  getJson(`${replayPath(id)}/source/${sourcePath(path)}`, sourceTextSchema);
export const startReplay = (replay: StartReplay) =>
  postJson('/replays', replay, replayStartedSchema);
export const stopReplay = (id: string) => post(`${replayPath(id)}/stop`);

/** A replay that has not ended can still change, so its pages poll. */
export const hasEnded = (status: ReplayStatus) =>
  status === 'done' || status === 'failed' || status === 'stopped';
