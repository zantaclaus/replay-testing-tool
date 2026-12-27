import { z } from 'zod';
import { instantSchema } from './instant';
import { getJson, REGISTRY_TIMEOUT_MILLIS } from './http';

export const imagePinSchema = z.object({ commit: z.string(), digest: z.string() });

export const imageSchema = z.object({
  pin: imagePinSchema,
  tag: z.string().optional(),
  builtAt: instantSchema,
  adapterApi: z.number(),
  handlers: z.array(z.string()),
});

export const imageListSchema = z.object({ images: z.array(imageSchema) });

export type ImagePin = z.infer<typeof imagePinSchema>;
export type Image = z.infer<typeof imageSchema>;

export const listImages = () => getJson('/images', imageListSchema, REGISTRY_TIMEOUT_MILLIS);

/** The reference is a commit, a `PR-<n>` tag or a pin. */
export const getImage = (reference: string) =>
  getJson(`/images/${encodeURIComponent(reference)}`, imageSchema, REGISTRY_TIMEOUT_MILLIS);
