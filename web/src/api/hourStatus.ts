import { z } from 'zod';

export const hourStatusSchema = z.enum(['queued', 'running', 'finished', 'failed', 'stopped']);

export type HourStatus = z.infer<typeof hourStatusSchema>;
