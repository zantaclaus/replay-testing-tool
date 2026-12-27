import type { Report } from '../api/report';
import type { ReplayTab } from '../app/paths';
import type { Tone } from '../design/tone';
import { shareLabel } from '../words';
import { coveredShare } from './coverage/coverage';
import { rulesUnknown } from './rules/rules';

export type ReportTab = {
  tab: ReplayTab;
  label: string;
  /** The count or the word beside the name. */
  mark?: { text: string; tone: Tone };
};

/** The tabs of a report, each with the one number that says whether it is worth opening. */
export function reportTabs(report: Report): ReportTab[] {
  const failedHours = report.hours.filter((hour) => hour.status === 'failed').length;
  const hasMismatch = report.groups.some((group) => group.verdict === 'mismatch');
  return [
    { tab: 'overview', label: 'Overview' },
    {
      tab: 'not-a-match',
      label: 'Not a Match',
      mark: { text: String(report.groups.length), tone: hasMismatch ? 'red' : 'grey' },
    },
    { tab: 'coverage', label: 'Coverage', mark: coverageMark(report.coverage) },
    {
      tab: 'rules',
      label: 'Rules',
      mark: rulesUnknown(report)
        ? { text: 'Unknown', tone: 'warn' }
        : { text: String(report.rules.length), tone: 'grey' },
    },
    {
      tab: 'hours',
      label: 'Hours',
      mark:
        failedHours > 0
          ? { text: `${failedHours} failed`, tone: 'red' }
          : { text: String(report.hours.length), tone: 'grey' },
    },
  ];
}

function coverageMark(coverage: Report['coverage']): ReportTab['mark'] {
  switch (coverage.status) {
    case 'measured':
      return { text: shareLabel(coveredShare(coverage.lines)), tone: 'grey' };
    case 'off':
      return { text: 'Off', tone: 'warn' };
    case 'not measured':
      return { text: 'Not measured', tone: 'warn' };
  }
}
