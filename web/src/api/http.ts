import type { z } from 'zod';
import { apiErrorSchema, type ErrorWord } from './errors';

const TIMEOUT_MILLIS = 10_000;

/**
 * For a request the tool answers only after it has asked the image registry. It gives the registry
 * 60 s before it answers `registry failed`, and the pages must not give up before it does.
 */
export const REGISTRY_TIMEOUT_MILLIS = 100_000;

/** The tool answered, and the answer was not a success. */
export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly word: ErrorWord,
    readonly field?: string,
  ) {
    super(word);
    this.name = 'ApiError';
  }
}

/** No whole answer within the timeout, or no connection at all. */
export class UnreachableError extends Error {
  constructor() {
    super('the tool did not answer');
    this.name = 'UnreachableError';
  }
}

/** An answer that is not what docs/api.md says. Carries the paths at fault, never what was there. */
export class UnexpectedResponseError extends Error {
  constructor(readonly paths: string[]) {
    super(`unexpected response at ${paths.join(', ') || 'the body'}`);
    this.name = 'UnexpectedResponseError';
  }
}

export async function getJson<Schema extends z.ZodType>(
  path: string,
  schema: Schema,
  timeoutMillis = TIMEOUT_MILLIS,
): Promise<z.infer<Schema>> {
  return parse(schema, await bodyOf(await send('GET', path, { timeoutMillis })));
}

export async function postJson<Schema extends z.ZodType>(
  path: string,
  body: unknown,
  schema: Schema,
  timeoutMillis = TIMEOUT_MILLIS,
): Promise<z.infer<Schema>> {
  const json = JSON.stringify(body);
  return parse(schema, await bodyOf(await send('POST', path, { json, timeoutMillis })));
}

export async function post(path: string): Promise<void> {
  await send('POST', path);
}

async function send(
  method: 'GET' | 'POST',
  path: string,
  { json, timeoutMillis = TIMEOUT_MILLIS }: { json?: string; timeoutMillis?: number } = {},
): Promise<Response> {
  const response = await fetch(path, {
    method,
    body: json,
    headers: {
      // The pages live on the same paths as the API; this header is what tells the two apart.
      Accept: 'application/json',
      ...(json === undefined ? {} : { 'Content-Type': 'application/json' }),
    },
    signal: AbortSignal.timeout(timeoutMillis),
  }).catch(() => {
    throw new UnreachableError();
  });
  if (response.ok) return response;
  const { error, field } = parse(apiErrorSchema, await bodyOf(response));
  throw new ApiError(response.status, error, field);
}

function bodyOf(response: Response): Promise<unknown> {
  return response.json().catch((error: unknown) => {
    // Anything but a syntax error means that the rest of the body never came: a timeout, a lost connection.
    throw error instanceof SyntaxError ? new UnexpectedResponseError([]) : new UnreachableError();
  });
}

function parse<Schema extends z.ZodType>(schema: Schema, body: unknown): z.infer<Schema> {
  const parsed = schema.safeParse(body);
  if (parsed.success) return parsed.data;
  throw new UnexpectedResponseError(parsed.error.issues.map((issue) => issue.path.join('.')));
}
