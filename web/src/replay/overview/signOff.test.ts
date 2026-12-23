import { sampleReport } from '../../test/replays';
import { signOffCard } from './signOff';

it('a report where every check passes is ready to sign off', () => {
  const card = signOffCard(sampleReport('done-ready').signOff);

  expect(card).toMatchObject({
    ready: true,
    title: 'Ready to sign off',
    text: 'All 5 checks pass.',
  });
  expect(card.lines.every((line) => line.passed)).toBe(true);
});

it('a report that is not ready counts the checks that fail', () => {
  const card = signOffCard(sampleReport('done-not-ready.coverage-off').signOff);

  expect(card).toMatchObject({
    ready: false,
    title: 'Not ready to sign off',
    text: '4 checks fail. Fix them, then replay again.',
  });
});

it('one failing check is told in the singular', () => {
  const { signOff } = sampleReport('done-ready');
  const [first, ...others] = signOff.checks;

  const card = signOffCard({
    ready: false,
    checks: [...(first ? [{ ...first, passed: false }] : []), ...others],
  });

  expect(card.text).toBe('1 check fails. Fix it, then replay again.');
});

it('each check tells its threshold, what the replay got, and the tab that explains it', () => {
  const { lines } = signOffCard(sampleReport('done-not-ready.coverage-off').signOff);

  expect(lines).toEqual([
    { label: 'Every hour finished', got: '2 of 3 finished', passed: false, tab: 'hours' },
    { label: 'Error share at most 1%', got: '0.013%', passed: true, tab: 'not-a-match' },
    { label: 'At least 3 full days replayed', got: '0 full days', passed: false, tab: 'hours' },
    { label: 'Coverage measured', got: 'Not measured', passed: false, tab: 'coverage' },
    {
      label: 'No coverage gap over 20 lines',
      got: 'Not measured',
      passed: false,
      tab: 'coverage',
    },
  ]);
});

it('measured coverage tells its longest gap', () => {
  const { lines } = signOffCard(sampleReport('done-ready').signOff);

  expect(lines.slice(-2).map((line) => line.got)).toEqual(['Measured', 'Longest gap 3 lines']);
});
