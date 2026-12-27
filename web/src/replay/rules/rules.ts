import type { Report, RuleRuns } from '../../api/report';
import type { Chip } from '../../design/FilterChips';

const FILTERS = {
  '': { label: 'All', tone: 'dark', keeps: () => true },
  approved: { label: 'Approved', tone: 'green', keeps: ({ rule }) => rule.approved },
  proposed: { label: 'Proposed', tone: 'info', keeps: ({ rule }) => !rule.approved },
  'never-used': { label: 'Never used', tone: 'warn', keeps: ({ runs }) => runs === 0 },
} as const satisfies Record<
  string,
  { label: string; tone: Chip<string>['tone']; keeps: (rule: RuleRuns) => boolean }
>;

export type RuleFilter = keyof typeof FILTERS;

export const isRuleFilter = (text: string): text is RuleFilter => Object.hasOwn(FILTERS, text);

export const filterRules = (rules: RuleRuns[], show: RuleFilter) =>
  rules.filter(FILTERS[show].keeps);

/** The adapter could not be asked for its rules, so the report lists none. */
export const rulesUnknown = ({ warnings }: Report) => warnings.includes('rules unknown');

/** What a report without rules says in their place. */
export const whyNoRules = (report: Report) =>
  rulesUnknown(report)
    ? 'The adapter could not be described, so its rules are not known. They were applied.'
    : 'The adapter has no rules.';

export function ruleChips(rules: RuleRuns[]): Chip<RuleFilter>[] {
  return (Object.keys(FILTERS) as RuleFilter[]).map((value) => ({
    value,
    label: FILTERS[value].label,
    tone: FILTERS[value].tone,
    count: filterRules(rules, value).length,
  }));
}
