import type { Report, SignOffCheck } from '../../api/report';
import type { ReplayTab } from '../../app/paths';
import { counted, shareLabel } from '../../words';

export type SignOffLine = {
  /** What must hold, with its threshold: `Error share at most 1%`. */
  label: string;
  /** What the replay got: `0.012%`. */
  got: string;
  passed: boolean;
  /** The tab that shows why. */
  tab: ReplayTab;
};

export type SignOffCard = {
  ready: boolean;
  title: string;
  text: string;
  lines: SignOffLine[];
};

/** The report's judgement, check by check, in the words of the page. */
export function signOffCard({ checks, ready }: Report['signOff']): SignOffCard {
  const failing = checks.filter((check) => !check.passed).length;
  return {
    ready,
    title: ready ? 'Ready to sign off' : 'Not ready to sign off',
    text: ready
      ? `All ${counted(checks.length, 'check')} pass.`
      : `${counted(failing, 'check')} ${failing === 1 ? 'fails' : 'fail'}. Fix ${failing === 1 ? 'it' : 'them'}, then replay again.`,
    lines: checks.map(lineOf),
  };
}

function lineOf(check: SignOffCheck): SignOffLine {
  const { passed } = check;
  switch (check.check) {
    case 'every hour finished':
      return {
        label: 'Every hour finished',
        got: `${check.finished} of ${check.total} finished`,
        passed,
        tab: 'hours',
      };
    case 'error share':
      return {
        label: `Error share at most ${limitLabel(check.atMost)}`,
        got: shareLabel(check.share),
        passed,
        tab: 'not-a-match',
      };
    case 'full days':
      return {
        label: `At least ${counted(check.atLeast, 'full day')} replayed`,
        got: counted(check.days, 'full day'),
        passed,
        tab: 'hours',
      };
    case 'coverage measured':
      return {
        label: 'Coverage measured',
        got: check.measured ? 'Measured' : 'Not measured',
        passed,
        tab: 'coverage',
      };
    case 'coverage gaps':
      return {
        label: `No coverage gap over ${counted(check.atMost, 'line')}`,
        got: longestGap(check.longestGap),
        passed,
        tab: 'coverage',
      };
  }
}

/** A threshold is a setting, so it is shown as it was set: `1%`, `0.5%`. */
const limitLabel = (share: number) => `${Number((share * 100).toPrecision(6))}%`;

function longestGap(lines: number | undefined): string {
  if (lines === undefined) return 'Not measured';
  return lines === 0 ? 'No gap' : `Longest gap ${counted(lines, 'line')}`;
}
