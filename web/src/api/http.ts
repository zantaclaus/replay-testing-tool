import type { z } from 'zod';
import { apiErrorSchema, type ErrorWord } from './errors';

const TIMEOUT_MILLIS = 10_000;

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

/** No answer within the timeout, or no connection at all. */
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
): Promise<z.infer<Schema>> {
  return parse(schema, await bodyOf(await send('GET', path)));
}

export async function postJson<Schema extends z.ZodType>(
  path: string,
  body: unknown,
  schema: Schema,
): Promise<z.infer<Schema>> {
  return parse(schema, await bodyOf(await send('POST', path, JSON.stringify(body))));
}

export async function post(path: string): Promise<void> {
  await send('POST', path);
}

async function send(method: 'GET' | 'POST', path: string, json?: string): Promise<Response> {
  const response = await fetch(path, {
    method,
    body: json,
    headers: {
      // The pages live on the same paths as the API; this header is what tells the two apart.
      Accept: 'application/json',
      ...(json === undefined ? {} : { 'Content-Type': 'application/json' }),
    },
    signal: AbortSignal.timeout(TIMEOUT_MILLIS),
  }).catch(() => {
    throw new UnreachableError();
  });
  if (response.ok) return response;
  const { error, field } = parse(apiErrorSchema, await bodyOf(response));
  throw new ApiError(response.status, error, field);
}

function bodyOf(response: Response): Promise<unknown> {
  return response.json().catch(() => {
    throw new UnexpectedResponseError([]);
  });
}

function parse<Schema extends z.ZodType>(schema: Schema, body: unknown): z.infer<Schema> {
  const parsed = schema.safeParse(body);
  if (parsed.success) return parsed.data;
  throw new UnexpectedResponseError(parsed.error.issues.map((issue) => issue.path.join('.')));
}
