import { z } from 'zod';
import { getJson } from './http';

export const dependencyStateSchema = z.enum(['ok', 'slow', 'down']);

export const serviceReadinessSchema = z.object({
  database: dependencyStateSchema,
  registry: dependencyStateSchema,
  bucket: dependencyStateSchema,
  queue: z.object({ workers: z.number(), busy: z.number(), waiting: z.number() }),
  /** Of the tool's own JVM; its replay JVM is another process. */
  memory: z.object({
    heapUsedBytes: z.number(),
    heapMaxBytes: z.number(),
    nonHeapUsedBytes: z.number(),
  }),
});

export type DependencyState = z.infer<typeof dependencyStateSchema>;
export type ServiceReadiness = z.infer<typeof serviceReadinessSchema>;

export const getServiceReadiness = () => getJson('/service/readiness', serviceReadinessSchema);
