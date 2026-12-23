import type { ErrorWord } from './errors';
import { ApiError, UnreachableError } from './http';

const sentenceOf: Record<ErrorWord, string> = {
  'invalid request': 'The tool did not accept the request.',
  'from after to': 'The first hour is after the last hour.',
  'more than 31 days': 'A replay covers at most 31 days.',
  'lanes not 1 to 64': 'Lanes must be a whole number from 1 to 64.',
  'invalid image reference':
    'An image is a commit of 8 to 40 hex characters, a PR-<n> tag or a pin.',
  'ambiguous commit': 'Several images start with this commit. Type more of it.',
  'handler not in image': 'This image does not have that handler.',
  'adapter-api unsupported': 'This image was built against a newer adapter-api than the tool has.',
  'unknown image': 'The registry has no image for this reference.',
  'unknown replay': 'There is no such replay.',
  'unknown source file': 'The source text of this file was not kept.',
  'unknown speed test': 'There is no such speed test.',
  'not found': 'The tool has no such endpoint.',
  'replay already ended': 'The replay had already ended.',
  'speed test already running': 'A speed test is already running. One runs at a time.',
  'internal error': 'The tool failed to answer. Its log says why.',
  'registry failed': 'The image registry did not answer the tool.',
  'not ready': 'The tool is not ready yet.',
};

/** What went wrong with a request, as one sentence for the page. */
export function errorMessage(error: unknown): string {
  if (error instanceof ApiError) {
    const sentence = sentenceOf[error.word];
    return error.word === 'invalid request' && error.field
      ? `${sentence} Check "${error.field}".`
      : sentence;
  }
  if (error instanceof UnreachableError)
    return 'The tool did not answer. Check that it is running, then try again.';
  return 'The tool answered in a way these pages do not understand.';
}
