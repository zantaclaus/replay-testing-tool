import { z } from 'zod';

export const totalsSchema = z.object({
  matched: z.number(),
  expectedMismatch: z.number(),
  mismatch: z.number(),
  couldNotReplay: z.number(),
  replayErrors: z.number(),
  runs: z.number(),
  errorShare: z.number(),
});

export type Totals = z.infer<typeof totalsSchema>;
