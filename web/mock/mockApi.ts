import { readFileSync } from 'node:fs';
import type { ServerResponse } from 'node:http';
import { fileURLToPath } from 'node:url';
import type { Plugin } from 'vite';

const contract = fileURLToPath(new URL('../../contract/', import.meta.url));

type Json = Record<string, unknown>;

const sample = (name: string): Json =>
  JSON.parse(readFileSync(`${contract}${name}.json`, 'utf8')) as Json;

const replaySamples = [
  'replay.queued',
  'replay.running',
  'replay.done-ready',
  'replay.done-not-ready.coverage-off',
  'replay.failed',
  'replay.stopped',
];

function replayDetail(id: string): Json | undefined {
  return replaySamples.map(sample).find((detail) => (detail.replay as Json).id === id);
}

/** The sample's few lines, repeated until they are as long as the files the coverage samples speak of. */
function sourceText(): Json {
  const source = sample('replay.source');
  const lines = (source.text as string).trimEnd().split('\n');
  const text = Array.from({ length: 72 }, (_, index) => lines[index % lines.length]).join('\n');
  return { ...source, text: `${text}\n` };
}

function image(reference: string): Json | undefined {
  const images = [...(sample('images.list').images as Json[]), sample('image')];
  return images.find(
    (candidate) =>
      candidate.tag === reference ||
      ((candidate.pin as Json).commit as string).startsWith(reference.split('@')[0] ?? reference),
  );
}

function respond(method: string, path: string): { status: number; body?: Json } {
  const notFound = (error: string) => ({ status: 404, body: { error } });
  const found = (body: Json | undefined, error: string) =>
    body ? { status: 200, body } : notFound(error);
  const [, resource, id, action] = path.split('/');

  if (resource === 'replays') {
    if (method === 'POST')
      return action === 'stop'
        ? { status: 204 }
        : { status: 202, body: sample('replays.start.response') };
    if (!id) return { status: 200, body: sample('replays.list') };
    if (action === 'timings') return { status: 200, body: sample('replay.timings') };
    if (action === 'source') return { status: 200, body: sourceText() };
    return found(replayDetail(id), 'unknown replay');
  }
  if (resource === 'images') {
    if (!id) return { status: 200, body: sample('images.list') };
    if (id === 'latest') return { status: 200, body: sample('images.latest') };
    return found(image(decodeURIComponent(id)), 'unknown image');
  }
  if (resource === 'pull-tests') {
    if (method === 'POST') return { status: 202, body: sample('pull-tests.start.response') };
    if (!id) return { status: 200, body: sample('pull-tests.list') };
    return { status: 200, body: sample('pull-test.done') };
  }
  if (path === '/service/readiness') return { status: 200, body: sample('service.readiness') };
  return notFound('not found');
}

function send(response: ServerResponse, status: number, body?: Json): void {
  response.statusCode = status;
  if (!body) {
    response.end();
    return;
  }
  response.setHeader('Content-Type', 'application/json');
  response.end(JSON.stringify(body));
}

/** Answers the API paths from the samples in contract/, so the pages can be looked at without the tool. */
export function mockApi(apiPaths: string[]): Plugin {
  return {
    name: 'mock-api',
    configureServer(server) {
      server.middlewares.use((request, response, next) => {
        const path = (request.url ?? '').split('?')[0] ?? '';
        const isApi = apiPaths.some((prefix) => path === prefix || path.startsWith(`${prefix}/`));
        if (!isApi || request.headers.accept?.includes('text/html')) {
          next();
          return;
        }
        const { status, body } = respond(request.method ?? 'GET', path);
        send(response, status, body);
      });
    },
  };
}
