import { sampleReport } from '../../test/replays';
import { filterRules, isRuleFilter, ruleChips } from './rules';

const rules = () => [
  ...sampleReport('done-not-ready.coverage-off').rules,
  {
    rule: {
      kind: 'mask' as const,
      pattern: 'state:/member/email',
      approved: true,
      why: 'Personal.',
    },
    runs: 0,
  },
];

const patterns = (show: Parameters<typeof filterRules>[1]) =>
  filterRules(rules(), show).map(({ rule }) => rule.pattern);

it('approved and proposed rules can be told apart', () => {
  expect(patterns('proposed')).toEqual(['state:/lines/*/total']);
  expect(patterns('approved')).toHaveLength(4);
});

it('a rule no run hit is never used', () => {
  expect(patterns('never-used')).toEqual(['state:/member/email']);
});

it('the filters count the rules each would leave', () => {
  expect(ruleChips(rules()).map(({ label, count }) => `${label} ${count}`)).toEqual([
    'All 5',
    'Approved 4',
    'Proposed 1',
    'Never used 1',
  ]);
});

it('only the filters of the page are taken from a URL', () => {
  expect(isRuleFilter('proposed')).toBe(true);
  expect(isRuleFilter('')).toBe(true);
  expect(isRuleFilter('deleted')).toBe(false);
});
