import type { Report } from './api/types';

/**
 * What a report says about the runs: everything in it but how long the hours took and when. Two replays of the same
 * hours on the same image must agree on all of it, whatever their lanes and whichever instance replayed which hour.
 */
export function withoutTimes(report: Report) {
  return {
    totals: report.totals,
    groups: report.groups,
    rules: report.rules,
    hours: report.hours.map(({ hour, status, totals }) => ({ hour, status, totals })),
    coverage: report.coverage,
    signOff: report.signOff,
    warnings: report.warnings,
  };
}
