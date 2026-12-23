import { aReplay } from '../test/replays';
import { readPrefill, replayAgainPath } from './prefill';

const searchOf = (path: string) => new URLSearchParams(path.split('?')[1]);

it('"Replay again" carries the image, handler, hours and lanes of a replay, and its id', () => {
  const replay = aReplay('done');

  const prefill = readPrefill(searchOf(replayAgainPath(replay)));

  expect(prefill).toEqual({
    image: replay.image.commit,
    handler: replay.handler,
    from: replay.from,
    to: replay.to,
    lanes: String(replay.lanes),
    again: replay.id,
  });
});

it('"Replay again" opens the New replay page', () => {
  expect(replayAgainPath(aReplay('done'))).toMatch(/^\/replays\/new\?/);
});

it('a URL with no parameters fills nothing', () => {
  expect(readPrefill(new URLSearchParams())).toEqual({});
});

it('an hour in the URL that is not an hour is left out', () => {
  const prefill = readPrefill(new URLSearchParams('from=yesterday&to=2026120802'));

  expect(prefill).toEqual({ to: '2026120802' });
});

it('coverage is not carried, so a repeat of a replay without coverage measures it', () => {
  const path = replayAgainPath(aReplay('done', { coverage: false }));

  expect(path).not.toContain('coverage');
});
