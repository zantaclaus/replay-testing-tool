import type { Image } from '../api/images';
import type { Hour } from '../time/hour';
import { checkForm, firstProblem, initialForm, rangeOf, type ReplayForm } from './form';

const image: Image = {
  pin: {
    commit: '7d3c0e5a9b1f4c2d8e6a0b3f5c7d9e1a2b4c6d80',
    digest: 'sha256:b7e2d9c4a1f6e3b8d5c0a7f2e9b4d1c6a3f8e5b0d7c2a9f4e1b6d3c8a5f0e7b2',
  },
  tag: 'PR-128',
  builtAt: new Date('2026-12-11T16:02:31Z'),
  adapterApi: 1,
  handlers: ['allocate-order', 'release-order'],
};

const form = (changes: Partial<ReplayForm> = {}): ReplayForm => ({
  image: 'PR-128',
  handler: 'allocate-order',
  fromDate: '2026-12-08',
  fromHour: 0,
  endDate: '2026-12-09',
  endHour: 0,
  lanes: '',
  coverage: true,
  ...changes,
});

const problemOf = (changes: Partial<ReplayForm>, found: Image | undefined = image) =>
  firstProblem(checkForm(form(changes), found));

describe('the form as it opens', () => {
  const now = new Date('2026-12-12T19:15:00Z');

  it('covers yesterday in Asia/Bangkok, with coverage on and nothing else chosen', () => {
    expect(initialForm({}, now)).toEqual({
      image: '',
      handler: '',
      fromDate: '2026-12-12',
      fromHour: 0,
      endDate: '2026-12-13',
      endHour: 0,
      lanes: '',
      coverage: true,
    });
  });

  it('is filled from the replay it repeats, ending the hour after the last one replayed', () => {
    const prefill = {
      image: '7d3c0e5a9b1f4c2d8e6a0b3f5c7d9e1a2b4c6d80',
      handler: 'release-order',
      from: '2026120800' as Hour,
      to: '2026120802' as Hour,
      lanes: '4',
    };

    expect(initialForm(prefill, now)).toEqual({
      image: '7d3c0e5a9b1f4c2d8e6a0b3f5c7d9e1a2b4c6d80',
      handler: 'release-order',
      fromDate: '2026-12-08',
      fromHour: 0,
      endDate: '2026-12-08',
      endHour: 3,
      lanes: '4',
      coverage: true,
    });
  });
});

describe('the hours picked', () => {
  it('end the hour before the end shown, so a day is 24 hours', () => {
    expect(rangeOf(form())).toEqual({ from: '2026120800', to: '2026120823', hours: 24 });
  });

  it('are unknown while a date is incomplete', () => {
    expect(rangeOf(form({ endDate: '' }))).toBeUndefined();
  });
});

describe('a complete form', () => {
  it('asks for the image by its pin, so a tag that moves changes nothing', () => {
    const { request } = checkForm(form(), image);

    expect(request).toEqual({
      image:
        '7d3c0e5a9b1f4c2d8e6a0b3f5c7d9e1a2b4c6d80@sha256:b7e2d9c4a1f6e3b8d5c0a7f2e9b4d1c6a3f8e5b0d7c2a9f4e1b6d3c8a5f0e7b2',
      handler: 'allocate-order',
      from: '2026120800',
      to: '2026120823',
      lanes: undefined,
      coverage: true,
    });
  });

  it('sends the lanes typed and the coverage chosen', () => {
    const { request } = checkForm(form({ lanes: '8', coverage: false }), image);

    expect(request).toMatchObject({ lanes: 8, coverage: false });
  });

  it('has no problem', () => {
    expect(problemOf({})).toBeUndefined();
  });
});

describe('a form with something missing sends nothing and names the first problem', () => {
  it.each<[string, Partial<ReplayForm>, Image | undefined, string]>([
    ['no image', { image: '' }, undefined, 'Type a commit or pick an image.'],
    [
      'a reference that is not one',
      { image: 'main' },
      undefined,
      'An image is a commit of 8 to 40 hex characters, a PR-<n> tag or a pin.',
    ],
    ['an image not found yet', {}, undefined, 'Waiting for the image.'],
    ['no handler', { handler: '' }, image, 'Pick a handler.'],
    ['a handler the image lacks', { handler: 'quote' }, image, 'Pick a handler.'],
    ['an incomplete date', { fromDate: '' }, image, 'Pick the start and the end.'],
    ['an end at the start', { endDate: '2026-12-08' }, image, 'The end must be after the start.'],
    [
      'more than 31 days',
      { endDate: '2027-01-08', endHour: 1 },
      image,
      'A replay covers at most 31 days (744 hours).',
    ],
    ['lanes of 0', { lanes: '0' }, image, 'Lanes must be a whole number from 1 to 64.'],
    ['lanes of 65', { lanes: '65' }, image, 'Lanes must be a whole number from 1 to 64.'],
    ['lanes of 2.5', { lanes: '2.5' }, image, 'Lanes must be a whole number from 1 to 64.'],
  ])('%s', (_, changes, found, problem) => {
    const check = checkForm(form(changes), found);

    expect(firstProblem(check)).toBe(problem);
    expect(check.request).toBeUndefined();
  });
});

it('exactly 31 days is allowed', () => {
  expect(problemOf({ endDate: '2027-01-08' })).toBeUndefined();
});

it('every problem is reported at its own step', () => {
  const { problems } = checkForm(form({ handler: '', lanes: '99' }), image);

  expect(problems).toEqual({
    image: undefined,
    handler: 'Pick a handler.',
    hours: undefined,
    lanes: 'Lanes must be a whole number from 1 to 64.',
  });
});
