import { z } from 'zod';

export const errorWordSchema = z.enum([
  'invalid request',
  'from after to',
  'more than 31 days',
  'lanes not 1 to 64',
  'invalid image reference',
  'ambiguous commit',
  'handler not in image',
  'adapter-api unsupported',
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
