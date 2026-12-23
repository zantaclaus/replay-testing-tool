import type { Hour } from '../time/hour';
import { aReplay } from '../test/replays';
import { initialsOf, replayRow } from './replayRow';

const now = new Date('2026-12-12T19:15:00Z');

it('a row names the replay by handler, commit, id and its hours in Asia/Bangkok', () => {
  const replay = aReplay('done', {
    id: '3f9c2a71-6b1d-4e0a-9c57-2d8e4f6a1b03',
    handler: 'allocate-order',
    image: { commit: '7d3c0e5a9b1f4c2d8e6a0b3f5c7d9e1a2b4c6d80', digest: 'sha256:b7e2' },
    from: '2026120800' as Hour,
    to: '2026120823' as Hour,
  });

  const row = replayRow(replay, now, 'UTC');

  expect(row).toMatchObject({
    shortId: '3f9c2a71',
    handler: 'allocate-order',
    initials: 'AO',
    commit: '7d3c0e5a',
    hours: '24 hours',
    range: '8 Dec 00:00 - 9 Dec 00:00',
  });
});

it('a started replay shows when it started, in the zone of the reader', () => {
  const replay = aReplay('running', { startedAt: new Date('2026-12-12T18:58:02Z') });

  const row = replayRow(replay, now, 'Asia/Bangkok');

  expect(row.started).toEqual(['13 Dec 2026', '01:58, 16 min ago']);
});

it('a replay that has not started shows when it was requested', () => {
  const replay = aReplay('queued', { requestedAt: new Date('2026-12-12T19:13:04Z') });

  const row = replayRow(replay, now, 'UTC');

  expect(row.started).toEqual(['Not started', 'Requested 1 min ago']);
});

it('the same handler always has the same colour', () => {
  const first = replayRow(aReplay('queued'), now).tone;
  const second = replayRow(aReplay('done'), now).tone;

  expect(first).toBe(second);
});

it('initials come from the first two words of a handler, however it is written', () => {
  expect(initialsOf('allocate-order')).toBe('AO');
  expect(initialsOf('PricingAgent')).toBe('PA');
  expect(initialsOf('release_order_v2')).toBe('RO');
  expect(initialsOf('quote')).toBe('QU');
});
