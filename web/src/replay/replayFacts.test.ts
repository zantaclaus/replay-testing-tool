import { aReplay } from '../test/replays';
import { replayFacts } from './replayFacts';

const at = (instant: string) => new Date(instant);

it('a finished replay tells its hours, its lanes, when it started and how long it took', () => {
  const replay = aReplay('done', {
    startedAt: at('2026-12-12T02:12:03Z'),
    finishedAt: at('2026-12-12T02:15:47Z'),
  });

  expect(replayFacts(replay, 'Asia/Bangkok')).toEqual([
    { value: '8 Dec 00:00 - 8 Dec 03:00', after: 'Asia/Bangkok' },
    { value: '3', after: 'hours' },
    { value: '8', after: 'lanes' },
    { before: 'Started', value: '12 Dec 2026, 09:12' },
    { before: 'Took', value: '3 min 44 s' },
  ]);
});

it('a running replay counts the time since it started', () => {
  const startedAt = at('2026-12-12T18:58:02Z');

  const facts = replayFacts(aReplay('running', { startedAt }), 'UTC');

  expect(facts.at(-1)).toEqual({ before: 'Running for', since: startedAt });
});

it('a queued replay tells when it was requested and counts the time it has waited', () => {
  const requestedAt = at('2026-12-12T19:13:04Z');

  const facts = replayFacts(aReplay('queued', { requestedAt }), 'UTC');

  expect(facts.slice(-2)).toEqual([
    { before: 'Requested', value: '12 Dec 2026, 19:13' },
    { before: 'Waiting for', since: requestedAt },
  ]);
});

it('a replay started without coverage says so', () => {
  expect(replayFacts(aReplay('done', { coverage: false }))).toContainEqual({
    value: 'Coverage off',
  });
});

it('one hour on one lane is told in the singular', () => {
  const replay = aReplay('done', { to: aReplay('done').from, lanes: 1 });

  expect(replayFacts(replay)).toEqual(
    expect.arrayContaining([
      { value: '1', after: 'hour' },
      { value: '1', after: 'lane' },
    ]),
  );
});

it('a stopped replay whose report is still being built runs no clock', () => {
  const stopped = aReplay('stopped', { finishedAt: undefined });

  expect(replayFacts(stopped, 'UTC').at(-1)).toMatchObject({ before: 'Started' });
});

it('a replay stopped before it started took no time worth telling', () => {
  const stopped = aReplay('stopped', {
    startedAt: undefined,
    finishedAt: at('2026-12-12T18:24:40Z'),
  });

  expect(replayFacts(stopped).map((fact) => fact.before)).not.toContain('Took');
});
