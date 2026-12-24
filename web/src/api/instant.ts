import { z } from 'zod';

/** An instant as docs/api.md writes it: ISO-8601 in UTC. Anything else, `null` included, does not read. */
export const instantSchema = z.iso.datetime().transform((text) => new Date(text));
