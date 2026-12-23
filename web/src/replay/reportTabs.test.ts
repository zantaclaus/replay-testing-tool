import { sampleReport } from '../test/replays';
import { reportTabs } from './reportTabs';

const marksOf = (name: string) =>
  Object.fromEntries(reportTabs(sampleReport(name)).map(({ label, mark }) => [label, mark]));

it('a report that is ready shows its counts in grey and its covered share', () => {
  expect(marksOf('done-ready')).toEqual({
    Overview: undefined,
    'Not a Match': { text: '0', tone: 'grey' },
    Coverage: { text: '97.76%', tone: 'grey' },
    Rules: { text: '1', tone: 'grey' },
    Hours: { text: '3', tone: 'grey' },
  });
});

it('Mismatch groups and failed hours turn their tabs red', () => {
  const marks = marksOf('done-not-ready.coverage-off');

  expect(marks['Not a Match']).toEqual({ text: '6', tone: 'red' });
  expect(marks.Hours).toEqual({ text: '1 failed', tone: 'red' });
});

it('the Coverage tab says when coverage was off or not measured', () => {
  expect(marksOf('done-not-ready.coverage-off').Coverage).toEqual({ text: 'Off', tone: 'warn' });
  expect(marksOf('stopped').Coverage).toEqual({ text: 'Not measured', tone: 'warn' });
});
