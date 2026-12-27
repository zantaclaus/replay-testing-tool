import type { Report } from '../api/report';
import { sampleReport } from '../test/replays';
import { reportTabs } from './reportTabs';

const marksIn = (report: Report) =>
  Object.fromEntries(reportTabs(report).map(({ label, mark }) => [label, mark]));

const marksOf = (name: string) => marksIn(sampleReport(name));

it('a report of a replay whose every hour finished shows its counts in grey and its covered share', () => {
  expect(marksOf('done')).toEqual({
    Overview: undefined,
    'Not a Match': { text: '0', tone: 'grey' },
    Coverage: { text: '97.76%', tone: 'grey' },
    Rules: { text: '1', tone: 'grey' },
    Hours: { text: '3', tone: 'grey' },
  });
});

it('Mismatch groups and failed hours turn their tabs red', () => {
  const marks = marksOf('done.coverage-off');

  expect(marks['Not a Match']).toEqual({ text: '6', tone: 'red' });
  expect(marks.Hours).toEqual({ text: '1 failed', tone: 'red' });
});

it('the Coverage tab says when coverage was off or not measured', () => {
  expect(marksOf('done.coverage-off').Coverage).toEqual({ text: 'Off', tone: 'warn' });
  expect(marksOf('stopped').Coverage).toEqual({ text: 'Not measured', tone: 'warn' });
});

it('the Rules tab does not count the rules of an adapter that could not be described', () => {
  const report: Report = { ...sampleReport('done'), rules: [], warnings: ['rules unknown'] };

  expect(marksIn(report).Rules).toEqual({ text: 'Unknown', tone: 'warn' });
});
