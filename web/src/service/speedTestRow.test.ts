import { speedTestSchema } from '../api/speedTests';
import { sample } from '../test/contract';
import { speedTestRow } from './speedTestRow';

const now = new Date('2026-12-12T03:15:00Z');
const rowOf = (name: string) => speedTestRow(speedTestSchema.parse(sample(name)), now);

it('a done speed test shows what it read, how long each step took and how fast it was', () => {
  expect(rowOf('pull-test.done')).toMatchObject({
    source: 'S3',
    hour: '8 Dec 00:00',
    status: { label: 'Done', tone: 'green', running: false },
    rows: '41,627',
    size: '187.3 MB',
    steps: ['list 41 ms', 'download 6.1 s', 'decode 2.5 s'],
    took: '8.6 s',
    speed: '21.7 MB/s',
    requested: '5 min ago',
  });
});

it('a running speed test has nothing to show yet', () => {
  const row = rowOf('pull-test.running');

  expect(row).toMatchObject({
    source: 'Warehouse',
    status: { label: 'Running', tone: 'info', running: true },
    steps: [],
  });
  expect([row.rows, row.size, row.speed, row.took, row.failure]).toEqual([
    undefined,
    undefined,
    undefined,
    undefined,
    undefined,
  ]);
});

it('a failed speed test gives its failure and the steps it got through', () => {
  expect(rowOf('pull-test.failed')).toMatchObject({
    status: { label: 'Failed', tone: 'red' },
    failure: 'File larger than memory budget (SPEED_TEST_MEMORY_BUDGET)',
    steps: ['list 38 ms'],
    took: '38 ms',
  });
});
