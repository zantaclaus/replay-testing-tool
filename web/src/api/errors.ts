import { z } from 'zod';

export const errorWordSchema = z.enum([
  'invalid request',
  'from after to',
  'more than 31 days',
  'invalid image reference',
  'ambiguous commit',
  'not a replay image',
  'handler not in image',
  'adapter-api unsupported',
  'cross-site request',
  'unknown image',
  'unknown replay',
  'unknown source file',
  'unknown speed test',
  'not found',
  'replay already ended',
  'speed test already running',
  'internal error',
  'registry failed',
  'not ready',
]);

export type ErrorWord = z.infer<typeof errorWordSchema>;

export const apiErrorSchema = z.object({
  error: errorWordSchema,
  field: z.string().optional(),
});
