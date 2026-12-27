import { act, screen, waitFor, within } from '@testing-library/react';
import { sample } from '../test/contract';
import { answer, fakeApi, sampleRoutes } from '../test/fakeApi';
import { renderApp } from '../test/renderApp';

const PR_128_PIN =
  '7d3c0e5a9b1f4c2d8e6a0b3f5c7d9e1a2b4c6d80@sha256:b7e2d9c4a1f6e3b8d5c0a7f2e9b4d1c6a3f8e5b0d7c2a9f4e1b6d3c8a5f0e7b2';
const STARTED = '3f9c2a71-6b1d-4e0a-9c57-2d8e4f6a1b03';
const ONE_DAY = '/replays/new?from=2026120800&to=2026120823';

const summary = () => within(screen.getByRole('region', { name: 'Summary' }));
const startButton = () => screen.getByRole('button', { name: 'Start replay' });
const imageField = () => screen.getByRole('button', { name: /^Image/ });
const imageSearch = () => screen.getByRole('combobox', { name: 'Search images' });
const handlerField = () => screen.getByRole('button', { name: /^Handler/ });
const pr128 = async () => screen.findByRole('option', { name: /PR-128/ });

type User = ReturnType<typeof renderApp>['user'];

async function pickPr128(user: User) {
  await user.click(imageField());
  await user.click(await pr128());
}

async function typeImage(user: User, reference: string) {
  await user.click(imageField());
  await user.type(imageSearch(), reference);
  await user.click(screen.getByRole('option', { name: `Use commit ${reference}` }));
}

it('opens with coverage on, Start off, and the first missing thing named', () => {
  fakeApi();

  renderApp('/replays/new');

  expect(screen.getByRole('heading', { name: 'New replay' })).toBeVisible();
  expect(screen.getByRole('checkbox', { name: /Measure coverage/ })).toBeChecked();
  expect(startButton()).toBeDisabled();
  expect(summary().getByText('Type a commit or pick an image.')).toBeVisible();
  expect(imageField()).toHaveAccessibleName('Image Pick an image or type a commit');
  expect(handlerField()).toBeDisabled();
});

it('lists the pull request images with their commit and when each was built, to the minute', async () => {
  fakeApi();
  const { user } = renderApp('/replays/new');

  await user.click(imageField());

  expect((await pr128()).textContent).toBe('PR-1287d3c0e5a · built 11 Dec 2026 21:32, your time');
  expect(imageSearch()).toHaveAttribute('placeholder', 'Search 2 images or type a commit');
});

it('says the pull request images are being listed until the tool has answered', async () => {
  vi.stubGlobal('fetch', () => new Promise(() => undefined));
  const { user } = renderApp('/replays/new');

  await user.click(imageField());

  expect(screen.getByText('Listing the pull request images…')).toBeVisible();
});

it('says so when there is no pull request image, and still takes a commit', async () => {
  fakeApi({ ...sampleRoutes(), 'GET /images': { images: [] } });
  const { user } = renderApp('/replays/new');

  await user.click(imageField());

  expect(await screen.findByText('No pull request image is listed. Type a commit.')).toBeVisible();
  expect(imageSearch()).toHaveAttribute('placeholder', 'Type a commit');
});

it('takes on Enter the tag that is typed, not a listed image whose tag only starts like it', async () => {
  fakeApi({ ...sampleRoutes(), 'GET /images/PR-12': sample('image') });
  const { user } = renderApp('/replays/new');

  await user.click(imageField());
  await pr128();
  await user.type(imageSearch(), 'PR-12{Enter}');

  expect(imageField()).toHaveAccessibleName('Image PR-12');
});

it('finds a picked pull request image and offers its handlers', async () => {
  fakeApi();
  const { user } = renderApp('/replays/new');

  await pickPr128(user);

  expect(await screen.findByText('Image of 7d3c0e5a found, 2 handlers.')).toBeVisible();
  expect(imageField()).toHaveAccessibleName('Image PR-128');
  expect(handlerField()).toHaveAccessibleName('Handler Pick a handler');
  await user.click(handlerField());
  expect(
    within(screen.getByRole('listbox', { name: 'Handler' }))
      .getAllByRole('option')
      .map((option) => option.textContent),
  ).toEqual(['allocate-order', 'release-order']);
  expect(summary().getByText('Pick a handler.')).toBeVisible();
});

it('starts a replay of the pinned image over the hours picked, then opens it', async () => {
  const { sent } = fakeApi({
    ...sampleRoutes(),
    'POST /replays': answer(202, sample('replays.start.response')),
  });
  const { user, address } = renderApp(ONE_DAY);

  await pickPr128(user);
  await screen.findByText('Image of 7d3c0e5a found, 2 handlers.');
  await user.click(handlerField());
  await user.click(screen.getByRole('option', { name: 'release-order' }));
  expect(summary().getByText('8 Dec 00:00 - 9 Dec 00:00')).toBeVisible();
  expect(summary().getByText('24 hours, Asia/Bangkok')).toBeVisible();
  await user.click(startButton());

  await waitFor(() => {
    expect(address()).toBe(`/replays/${STARTED}/overview`);
  });
  expect(sent).toContainEqual({
    method: 'POST',
    path: '/replays',
    body: {
      image: PR_128_PIN,
      handler: 'release-order',
      from: '2026120800',
      to: '2026120823',
      coverage: true,
    },
  });
});

it('sends coverage off when "Measure coverage" is unticked', async () => {
  const { sent } = fakeApi({
    ...sampleRoutes(),
    'POST /replays': answer(202, sample('replays.start.response')),
  });
  const { user } = renderApp(`${ONE_DAY}&image=PR-128&handler=allocate-order`);
  await screen.findByText('Image of 7d3c0e5a found, 2 handlers.');

  await user.click(screen.getByRole('checkbox', { name: /Measure coverage/ }));
  expect(summary().getByText('Off')).toBeVisible();
  await user.click(startButton());

  await waitFor(() => {
    expect(sent.find((request) => request.method === 'POST')?.body).toEqual({
      image: PR_128_PIN,
      handler: 'allocate-order',
      from: '2026120800',
      to: '2026120823',
      coverage: false,
    });
  });
});

it('refuses a typed reference that is not one without asking the tool', async () => {
  const { sent } = fakeApi();
  const { user } = renderApp('/replays/new');

  await typeImage(user, 'main');

  expect(imageField()).toHaveAccessibleName('Image main');
  expect(imageField()).toHaveAccessibleDescription(
    'An image is a commit of 8 to 40 hex characters, a PR-<n> tag or a pin.',
  );
  expect(screen.getByRole('alert')).toHaveTextContent('An image is a commit of 8 to 40 hex');
  expect(sent.filter((request) => request.path.startsWith('/images/'))).toEqual([]);
});

it('says so when the registry has no image for a typed commit', async () => {
  fakeApi({ ...sampleRoutes(), 'GET /images/0123abcd': answer(404, { error: 'unknown image' }) });
  const { user } = renderApp('/replays/new');

  await typeImage(user, '0123abcd');

  expect(await screen.findByRole('alert')).toHaveTextContent(
    'The registry has no image for this reference.',
  );
  expect(startButton()).toBeDisabled();
  expect(summary().getByText('The image could not be found.')).toBeVisible();
  expect(screen.queryByRole('button', { name: 'Try again' })).not.toBeInTheDocument();
});

it('says so when a typed commit is an image that image-build did not make', async () => {
  fakeApi({
    ...sampleRoutes(),
    'GET /images/0123abcd': answer(400, { error: 'not a replay image' }),
  });
  const { user } = renderApp('/replays/new');

  await typeImage(user, '0123abcd');

  expect(await screen.findByRole('alert')).toHaveTextContent('image-build did not make it');
  expect(screen.queryByRole('button', { name: 'Try again' })).not.toBeInTheDocument();
});

it('asks for the image again on "Try again" after the registry did not answer', async () => {
  const routes = {
    ...sampleRoutes(),
    'GET /images/PR-128': answer(502, { error: 'registry failed' }),
  };
  fakeApi(routes);
  const { user } = renderApp(`${ONE_DAY}&image=PR-128&handler=allocate-order`);
  const tryAgain = await screen.findByRole('button', { name: 'Try again' });
  expect(summary().getByText('The image could not be found.')).toBeVisible();

  Object.assign(routes, { 'GET /images/PR-128': sample('images.latest') });
  await user.click(tryAgain);

  expect(await screen.findByText('Image of 7d3c0e5a found, 2 handlers.')).toBeVisible();
  expect(startButton()).toBeEnabled();
});

it('lets a commit be typed when the pull request images cannot be listed', async () => {
  fakeApi({
    ...sampleRoutes(),
    'GET /images': answer(502, { error: 'registry failed' }),
    'GET /images/81c4a9d2': sample('image'),
  });
  const { user } = renderApp('/replays/new');

  expect(await screen.findByText(/pull request images could not be listed/)).toBeVisible();
  await typeImage(user, '81c4a9d2');

  expect(await screen.findByText('Image of 81c4a9d2 found, 2 handlers.')).toBeVisible();
});

it('refuses hours that end before they start', async () => {
  fakeApi();

  renderApp('/replays/new?image=PR-128&handler=allocate-order&from=2026120805&to=2026120802');

  expect(await screen.findByRole('alert')).toHaveTextContent('The end must be after the start.');
  expect(screen.getByLabelText('End date')).toBeInvalid();
  expect(startButton()).toBeDisabled();
});

it('is filled from the replay it repeats on "Replay again"', async () => {
  const again = '3f9c2a71-6b1d-4e0a-9c57-2d8e4f6a1b03';
  const commit = '7d3c0e5a9b1f4c2d8e6a0b3f5c7d9e1a2b4c6d80';
  fakeApi({ ...sampleRoutes(), [`GET /images/${commit}`]: sample('images.latest') });

  renderApp(
    `/replays/new?image=${commit}&handler=release-order&from=2026120800&to=2026120802&again=${again}`,
  );

  expect(screen.getByRole('heading', { name: 'Replay again' })).toBeVisible();
  expect(screen.getByRole('link', { name: 'release-order on 7d3c0e5a' })).toHaveAttribute(
    'href',
    `/replays/${again}/overview`,
  );
  expect(await screen.findByText('Image of 7d3c0e5a found, 2 handlers.')).toBeVisible();
  expect(imageField()).toHaveAccessibleName(`Image ${commit}`);
  expect(handlerField()).toHaveAccessibleName('Handler release-order');
  expect(within(handlerField()).getByText('Kept')).toBeVisible();
  expect(screen.getByLabelText('Start date')).toHaveValue('2026-12-08');
  expect(screen.getByLabelText('End hour')).toHaveValue('3');
  expect(screen.getByRole('checkbox', { name: /Measure coverage/ })).toBeChecked();
  expect(summary().getByText('Ready. It joins the queue when you start it.')).toBeVisible();
});

it('shows the commit of the earlier replay when "Replay again" moves to another image', async () => {
  fakeApi();
  const { user } = renderApp(
    '/replays/new?image=81c4a9d2e07b5f3a6c1d9e4b2a7f0c8d5e3b1a69&handler=allocate-order&again=d4e8f1a3-2b5c-4d6e-8f70-1a2b3c4d5e6f',
  );

  await pickPr128(user);

  expect(await summary().findByText('was 81c4a9d2')).toBeVisible();
});

it('says why when the tool refuses to start the replay, and can be tried again', async () => {
  fakeApi({ ...sampleRoutes(), 'POST /replays': answer(502, { error: 'registry failed' }) });
  const { user, address } = renderApp(`${ONE_DAY}&image=PR-128&handler=allocate-order`);
  await screen.findByText('Image of 7d3c0e5a found, 2 handlers.');

  await user.click(startButton());

  expect(await summary().findByRole('alert')).toHaveTextContent(
    'The image registry did not answer the tool.',
  );
  expect(startButton()).toBeEnabled();
  expect(address()).toContain('/replays/new');
});

describe('while the tool has not said whether the replay started', () => {
  /** Fills the form in, then has the tool answer the start with `toStart`. */
  async function start(toStart: () => Promise<Response>) {
    const { sent } = fakeApi();
    const { user, address } = renderApp(`${ONE_DAY}&image=PR-128&handler=allocate-order`);
    await screen.findByText('Image of 7d3c0e5a found, 2 handlers.');
    const answerOthers = fetch;
    vi.stubGlobal('fetch', (path: string, init?: RequestInit) => {
      const answered = answerOthers(path, init);
      return init?.method === 'POST' ? toStart() : answered;
    });
    await user.click(startButton());
    return { user, address, starts: () => sent.filter(({ method }) => method === 'POST') };
  }

  it('Start is off, so a second click does not start a second replay', async () => {
    const { user, starts } = await start(() => new Promise(() => undefined));

    const starting = screen.getByRole('button', { name: 'Starting…' });
    expect(starting).toBeDisabled();
    await user.click(starting);

    expect(starts()).toHaveLength(1);
  });

  it('a reader who went to another page is left there when the replay has started', async () => {
    let answerStart: (response: Response) => void = () => undefined;
    const started = new Promise<Response>((resolve) => {
      answerStart = resolve;
    });
    const { user, address } = await start(() => started);
    await user.click(screen.getByRole('link', { name: /^Service/ }));
    await screen.findByRole('heading', { name: 'Service' });

    await act(async () => {
      answerStart(Response.json(sample('replays.start.response'), { status: 202 }));
      await started;
    });

    expect(address()).toBe('/service');
  });

  it('says that the replay may have started when no answer comes, and leads to the list', async () => {
    await start(() => Promise.reject(new DOMException('The operation timed out.', 'TimeoutError')));

    const alert = within(await summary().findByRole('alert'));
    expect(alert.getByText(/^The tool did not say whether the replay started\./)).toBeVisible();
    expect(alert.getByRole('link', { name: 'the list of replays' })).toHaveAttribute(
      'href',
      '/replays',
    );
  });
});

it('is empty again when "New replay" is opened from a form filled from a replay', async () => {
  fakeApi();
  const { user } = renderApp(
    '/replays/new?image=PR-128&handler=allocate-order&again=d4e8f1a3-2b5c-4d6e-8f70-1a2b3c4d5e6f',
  );
  await screen.findByText('Image of 7d3c0e5a found, 2 handlers.');

  const navigation = within(screen.getByRole('complementary', { name: 'Navigation' }));
  await user.click(navigation.getByRole('link', { name: 'New replay' }));

  expect(screen.getByRole('heading', { name: 'New replay' })).toBeVisible();
  expect(imageField()).toHaveAccessibleName('Image Pick an image or type a commit');
});
