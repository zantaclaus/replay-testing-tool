import { ApiError, UnexpectedResponseError, UnreachableError } from '../api/http';
import { newQueryClient } from './App';

const retry = newQueryClient().getDefaultOptions().queries?.retry as (
  failures: number,
  error: Error,
) => boolean;

it('a request that got no answer is tried twice more', () => {
  expect(retry(0, new UnreachableError())).toBe(true);
  expect(retry(1, new UnreachableError())).toBe(true);
  expect(retry(2, new UnreachableError())).toBe(false);
});

it('an answer is final, whether the tool refused or answered in a way the pages cannot read', () => {
  expect(retry(0, new ApiError(500, 'internal error'))).toBe(false);
  expect(retry(0, new UnexpectedResponseError(['replays.0.startedAt']))).toBe(false);
});
