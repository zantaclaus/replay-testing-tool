import { sample } from './contract';

type Answer = { status: number; body?: unknown };

export type SentRequest = { method: string; path: string; body?: unknown };

/** An answer with a status of its own; a route given a bare body answers 200. */
export const answer = (status: number, body?: unknown): Answer => ({ status, body });

const isAnswer = (value: unknown): value is Answer =>
  typeof value === 'object' && value !== null && 'status' in value;

/** What the tool would answer, sample by sample, when every page of the app is opened. */
export const sampleRoutes = (): Record<string, unknown> => ({
  'GET /replays': sample('replays.list'),
  'GET /images': sample('images.list'),
  'GET /images/PR-128': sample('images.latest'),
  'GET /service/readiness': sample('service.readiness'),
  'GET /pull-tests': sample('pull-tests.list'),
});

/**
 * Stands in for the tool: answers each `METHOD /path` from `routes`, anything else with
 * 404 `not found`, and keeps what was sent.
 */
export function fakeApi(routes: Record<string, unknown> = sampleRoutes()): { sent: SentRequest[] } {
  const sent: SentRequest[] = [];
  vi.stubGlobal('fetch', (input: string, init: RequestInit = {}) => {
    const method = init.method ?? 'GET';
    const path = decodeURIComponent(input);
    sent.push({
      method,
      path,
      body: typeof init.body === 'string' ? (JSON.parse(init.body) as unknown) : undefined,
    });
    const route = routes[`${method} ${path}`] ?? answer(404, { error: 'not found' });
    const { status, body } = isAnswer(route) ? route : answer(200, route);
    return Promise.resolve(
      body === undefined ? new Response(null, { status }) : Response.json(body, { status }),
    );
  });
  return { sent };
}

/** `sampleRoutes` and one replay: the `contract/replay.<name>.json` sample, asked for by its own id. */
export function replayRoutes(name: string): { id: string; routes: Record<string, unknown> } {
  const detail = sample(`replay.${name}`) as { replay: { id: string } };
  const { id } = detail.replay;
  return {
    id,
    routes: {
      ...sampleRoutes(),
      [`GET /replays/${id}`]: detail,
      [`GET /replays/${id}/timings`]: sample('replay.timings'),
    },
  };
}
