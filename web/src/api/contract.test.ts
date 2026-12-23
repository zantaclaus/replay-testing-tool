import type { z } from 'zod';
import { contractSamples } from '../test/contract';
import { apiErrorSchema } from './errors';
import { imageListSchema, imageSchema } from './images';
import {
  replayDetailSchema,
  replayListSchema,
  replayStartedSchema,
  replayTimingsSchema,
  sourceTextSchema,
  startReplaySchema,
} from './replays';
import { serviceReadinessSchema } from './service';
import {
  speedTestListSchema,
  speedTestSchema,
  speedTestStartedSchema,
  startSpeedTestSchema,
} from './speedTests';

const schemaOfSample: Record<string, z.ZodType> = {
  'error.not-found': apiErrorSchema,
  'error.validation': apiErrorSchema,
  image: imageSchema,
  'images.latest': imageSchema,
  'images.list': imageListSchema,
  'pull-test.done': speedTestSchema,
  'pull-test.failed': speedTestSchema,
  'pull-test.running': speedTestSchema,
  'pull-tests.list': speedTestListSchema,
  'pull-tests.start.request': startSpeedTestSchema,
  'pull-tests.start.response': speedTestStartedSchema,
  'replay.done-not-ready.coverage-off': replayDetailSchema,
  'replay.done-ready': replayDetailSchema,
  'replay.failed': replayDetailSchema,
  'replay.queued': replayDetailSchema,
  'replay.running': replayDetailSchema,
  'replay.source': sourceTextSchema,
  'replay.stopped': replayDetailSchema,
  'replay.timings': replayTimingsSchema,
  'replay.timings.in-flight': replayTimingsSchema,
  'replays.list': replayListSchema,
  'replays.start.request': startReplaySchema,
  'replays.start.request.minimal': startReplaySchema,
  'replays.start.response': replayStartedSchema,
  'service.readiness': serviceReadinessSchema,
};

it('the contract folder has samples', () => {
  expect(contractSamples.size).toBeGreaterThan(0);
});

it.each([...contractSamples.keys()])('the sample %s has a schema', (name) => {
  expect(Object.keys(schemaOfSample)).toContain(name);
});

it.each(Object.entries(schemaOfSample))('the sample %s is read by its schema', (name, schema) => {
  const parsed = schema.safeParse(contractSamples.get(name));

  expect(parsed.error?.issues ?? []).toEqual([]);
});

/** Every key path of a JSON value, with list indexes dropped: `report.groups.reason.kind`. */
function keyPaths(value: unknown, prefix = ''): string[] {
  if (Array.isArray(value)) return value.flatMap((item) => keyPaths(item, prefix));
  if (typeof value !== 'object' || value === null) return [];
  return Object.entries(value).flatMap(([key, child]) => {
    const path = prefix ? `${prefix}.${key}` : key;
    return [path, ...keyPaths(child, path)];
  });
}

const withDatesAsJson = (value: unknown): unknown => JSON.parse(JSON.stringify(value));

it.each(Object.entries(schemaOfSample))(
  'no field of the sample %s is dropped by its schema',
  (name, schema) => {
    const body = contractSamples.get(name);

    const read = withDatesAsJson(schema.parse(body));

    expect(new Set(keyPaths(read))).toEqual(new Set(keyPaths(body)));
  },
);
