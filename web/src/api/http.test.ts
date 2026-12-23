import { z } from 'zod';
import { ApiError, UnexpectedResponseError, UnreachableError, getJson, postJson } from './http';

const answerSchema = z.object({ id: z.string() });

function answerWith(status: number, body: unknown) {
  const fetched = vi.fn<typeof fetch>(() => Promise.resolve(Response.json(body, { status })));
  vi.stubGlobal('fetch', fetched);
  return fetched;
}

it('a request asks for JSON, so the tool does not answer with the page', async () => {
  const fetched = answerWith(200, { id: 'a' });

  await getJson('/replays', answerSchema);

  expect(fetched.mock.calls[0]?.[1]?.headers).toMatchObject({ Accept: 'application/json' });
});

it('a request carries a timeout', async () => {
  const fetched = answerWith(200, { id: 'a' });

  await getJson('/replays', answerSchema);

  expect(fetched.mock.calls[0]?.[1]?.signal).toBeInstanceOf(AbortSignal);
});

it('a posted body is sent as JSON', async () => {
  const fetched = answerWith(202, { id: 'a' });

  await postJson('/replays', { handler: 'allocate-order' }, answerSchema);

  expect(fetched.mock.calls[0]?.[1]).toMatchObject({
    method: 'POST',
    body: '{"handler":"allocate-order"}',
    headers: { 'Content-Type': 'application/json' },
  });
});

it('an error answer becomes an ApiError with its status, fixed words and field', async () => {
  answerWith(400, { error: 'from after to', field: 'from' });

  const failure = await getJson('/replays', answerSchema).catch((error: unknown) => error);

  expect(failure).toBeInstanceOf(ApiError);
  expect(failure).toMatchObject({ status: 400, word: 'from after to', field: 'from' });
});

it('no answer becomes an UnreachableError', async () => {
  vi.stubGlobal('fetch', () => Promise.reject(new TypeError('Failed to fetch')));

  await expect(getJson('/replays', answerSchema)).rejects.toBeInstanceOf(UnreachableError);
});

it('an answer of another shape names the path at fault and never what was there', async () => {
  answerWith(200, { id: 41627 });

  const failure = await getJson('/replays', answerSchema).catch((error: unknown) => error);

  expect(failure).toBeInstanceOf(UnexpectedResponseError);
  expect(failure).toMatchObject({ paths: ['id'] });
  expect((failure as Error).message).not.toContain('41627');
});

it('an answer that is not JSON is an UnexpectedResponseError', async () => {
  vi.stubGlobal('fetch', () => Promise.resolve(new Response('<html>', { status: 200 })));

  await expect(getJson('/replays', answerSchema)).rejects.toBeInstanceOf(UnexpectedResponseError);
});
