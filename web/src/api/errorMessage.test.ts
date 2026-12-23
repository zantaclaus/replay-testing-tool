import { errorMessage } from './errorMessage';
import { ApiError, UnexpectedResponseError, UnreachableError } from './http';

it('an API error is told in a sentence for its fixed words', () => {
  expect(errorMessage(new ApiError(400, 'more than 31 days', 'to'))).toBe(
    'A replay covers at most 31 days.',
  );
});

it('an invalid request names the field at fault', () => {
  expect(errorMessage(new ApiError(400, 'invalid request', 'handler'))).toBe(
    'The tool did not accept the request. Check "handler".',
  );
});

it('no answer is told as the tool not answering', () => {
  expect(errorMessage(new UnreachableError())).toMatch(/did not answer/);
});

it('an answer of an unknown shape is told without repeating it', () => {
  expect(errorMessage(new UnexpectedResponseError(['replays.0.id']))).toBe(
    'The tool answered in a way these pages do not understand.',
  );
});
