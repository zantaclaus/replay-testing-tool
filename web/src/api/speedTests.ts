import { z } from 'zod';
import { instantSchema } from './instant';
import { hourSchema } from '../time/hour';
import { getJson, postJson } from './http';

export const speedTestSourceSchema = z.enum(['warehouse', 's3']);

export const speedTestSchema = z.object({
  id: z.uuid(),
  source: speedTestSourceSchema,
  hour: hourSchema,
  status: z.enum(['running', 'done', 'failed']),
  failure: z.string().optional(),
  requestedAt: instantSchema,
  finishedAt: instantSchema.optional(),
  rows: z.number().optional(),
  bytes: z.number().optional(),
  steps: z.array(
    z.object({
      step: z.enum(['connect', 'query', 'fetch', 'list', 'download', 'decode']),
      millis: z.number(),
    }),
  ),
});

export const speedTestListSchema = z.object({ speedTests: z.array(speedTestSchema) });

export const startSpeedTestSchema = z.object({ source: speedTestSourceSchema, hour: hourSchema });

export const speedTestStartedSchema = z.object({ id: z.uuid() });

export type SpeedTestSource = z.infer<typeof speedTestSourceSchema>;
export type SpeedTest = z.infer<typeof speedTestSchema>;
export type StartSpeedTest = z.infer<typeof startSpeedTestSchema>;

export const listSpeedTests = () => getJson('/pull-tests', speedTestListSchema);
export const startSpeedTest = (test: StartSpeedTest) =>
  postJson('/pull-tests', test, speedTestStartedSchema);
