import { screen, waitFor, within } from '@testing-library/react';
import { sample } from '../test/contract';
import { answer, fakeApi, sampleRoutes } from '../test/fakeApi';
import { renderApp } from '../test/renderApp';

const card = (name: string) => within(screen.getByRole('region', { name }));

it('shows each dependency with its state', async () => {
  fakeApi();

  renderApp('/service');

  const readiness = card('Readiness');
  expect(await readiness.findByText('Slow')).toBeVisible();
  expect(readiness.getAllByText('OK')).toHaveLength(2);
  expect(readiness.getByText(/^Checked \d\d:\d\d:\d\d, every 30 s$/)).toBeVisible();
  for (const name of ['Database', 'Registry', 'Bucket'])
    expect(readiness.getByText(name)).toBeVisible();
});

it('shows the workers, how many are busy and how many hours wait', async () => {
  fakeApi();

  renderApp('/service');

  const queue = card('Queue');
  expect(await queue.findByText('3 of 4 workers busy')).toBeVisible();
  expect(queue.getByText('17')).toBeVisible();
  expect(queue.getByRole('progressbar', { name: 'Workers busy' })).toHaveAttribute(
    'aria-valuenow',
    '75',
  );
});

it('shows the heap and the non-heap memory of the instance that answered', async () => {
  fakeApi();

  renderApp('/service');

  const memory = screen.getByRole('region', { name: 'Memory' });
  await waitFor(() => {
    expect(memory).toHaveTextContent('179 MiB of 1,024 MiB heap used');
  });
  expect(memory).toHaveTextContent('92 MiB non-heap');
  expect(within(memory).getByRole('progressbar', { name: 'Heap used' })).toHaveAttribute(
    'aria-valuenow',
    '17',
  );
});

it('says what went wrong when readiness cannot be asked', async () => {
  fakeApi({
    ...sampleRoutes(),
    'GET /service/readiness': answer(500, { error: 'internal error' }),
  });

  renderApp('/service');

  expect(await screen.findByText('The tool failed to answer. Its log says why.')).toBeVisible();
});

it('lists the speed tests with what they read and how long each step took', async () => {
  fakeApi();

  renderApp('/service');

  const speedTests = card('Speed test');
  const [running, s3, warehouse, failed] = (await speedTests.findAllByRole('row')).slice(1);
  expect(running).toHaveTextContent('Warehouse');
  expect(running).toHaveTextContent('Running');
  expect(s3).toHaveTextContent('41,627 rows');
  expect(s3).toHaveTextContent('187.3 MB');
  expect(s3).toHaveTextContent('list 41 ms · download 6.1 s · decode 2.5 s');
  expect(warehouse).toHaveTextContent('connect 85 ms · query 1.3 s · fetch 29.8 s');
  expect(failed).toHaveTextContent('File larger than memory budget (SPEED_TEST_MEMORY_BUDGET)');
});

it('says so when no speed test has run', async () => {
  fakeApi({ ...sampleRoutes(), 'GET /pull-tests': { speedTests: [] } });

  renderApp('/service');

  expect(await screen.findByText('No speed test has run yet.')).toBeVisible();
});

it('starts a speed test of the source and the Asia/Bangkok hour picked', async () => {
  const { sent } = fakeApi({
    ...sampleRoutes(),
    'POST /pull-tests': answer(202, sample('pull-tests.start.response')),
  });
  const { user } = renderApp('/service');

  await user.selectOptions(screen.getByRole('combobox', { name: 'Source' }), 'Warehouse');
  await user.clear(screen.getByLabelText('Date'));
  await user.type(screen.getByLabelText('Date'), '2026-12-08');
  await user.selectOptions(screen.getByRole('combobox', { name: 'Hour' }), '07:00');
  await user.click(screen.getByRole('button', { name: 'Start speed test' }));

  await waitFor(() => {
    expect(sent).toContainEqual({
      method: 'POST',
      path: '/pull-tests',
      body: { source: 'warehouse', hour: '2026120807' },
    });
  });
});

it('says that one is already running when the tool refuses a second speed test', async () => {
  fakeApi({
    ...sampleRoutes(),
    'POST /pull-tests': answer(409, { error: 'speed test already running' }),
  });
  const { user } = renderApp('/service');

  await user.click(screen.getByRole('button', { name: 'Start speed test' }));

  expect(await card('Speed test').findByRole('alert')).toHaveTextContent(
    'A speed test is already running. One runs at a time.',
  );
});

it('does not start a speed test without a date', async () => {
  fakeApi();
  const { user } = renderApp('/service');

  await user.clear(screen.getByLabelText('Date'));

  expect(screen.getByRole('button', { name: 'Start speed test' })).toBeDisabled();
});
