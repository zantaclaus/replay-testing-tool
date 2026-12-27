import { z } from 'zod';
import { hourSchema } from '../time/hour';
import { hourStatusSchema } from './hourStatus';
import { instantSchema } from './instant';
import { getJson, post, postJson, REGISTRY_TIMEOUT_MILLIS } from './http';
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

export const replayListSchema = z.object({
  replays: z.array(replaySummarySchema),
  /** Older replays are left out of the list. */
  more: z.boolean(),
});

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
  coverage: z.boolean().optional(),
});

export const replayStartedSchema = z.object({ id: z.uuid() });

const attemptTimingsSchema = z.object({
  number: z.number(),
  instance: z.uuid(),
  claimedAt: instantSchema,
  endedAt: instantSchema.optional(),
  cause: z
    .enum([
      'saved',
      'hour failed',
      'not replayed',
      'not saved',
      'jvm lost',
      'lease lost',
      'released',
      'stopped',
    ])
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
  postJson('/replays', replay, replayStartedSchema, REGISTRY_TIMEOUT_MILLIS);
export const stopReplay = (id: string) => post(`${replayPath(id)}/stop`);

/** A replay whose hours or report are being worked on. */
export type LiveReplay = ReplaySummary & { status: 'queued' | 'running' | 'finalizing' };

export const isLive = (replay: ReplaySummary): replay is LiveReplay =>
  replay.status === 'queued' || replay.status === 'running' || replay.status === 'finalizing';

/**
 * Nothing of the replay changes any more. The status alone does not tell: Stop sets `stopped` at
 * once, and the report of the hours that finished comes later, together with `finishedAt`.
 */
export const hasEnded = (replay: ReplaySummary) => replay.finishedAt !== undefined;

/** How many hours will not run again, whichever way they ended. */
export const hoursEnded = ({ hours }: ReplaySummary) =>
  hours.finished + hours.failed + hours.stopped;
