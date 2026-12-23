import type { Group, Verdict } from '../../api/report';
import type { Chip } from '../../design/FilterChips';
import { verdictLabel, verdictTone } from '../../replays/verdicts';
import { hourSpanLabel } from '../../time/hour';

/** The verdicts a group can have, the one that most needs a look first. */
export const GROUP_VERDICTS = ['mismatch', "couldn't replay", 'expected mismatch'] as const;

export type GroupVerdict = (typeof GROUP_VERDICTS)[number];

/** A group is its reason, so its reason is what a link to it carries. */
export const groupKey = ({ reason }: Group) => `${reason.kind}:${reason.detail}`;

/** Mismatch first, then Couldn't replay, then Expected mismatch; within a verdict the largest first. */
export function sortGroups(groups: Group[]): Group[] {
  const rank = (verdict: Verdict) => GROUP_VERDICTS.findIndex((known) => known === verdict);
  return [...groups].sort(
    (a, b) =>
      rank(a.verdict) - rank(b.verdict) ||
      b.runs - a.runs ||
      groupKey(a).localeCompare(groupKey(b)),
  );
}

export type GroupFilter = { verdict: string; q: string };

/** The groups of a verdict whose reason, hours or differences hold the search. */
export function filterGroups(groups: Group[], { verdict, q }: GroupFilter): Group[] {
  const wanted = q.trim().toLowerCase();
  return groups.filter(
    (group) =>
      (verdict === '' || group.verdict === verdict) &&
      searchable(group).some((words) => words.toLowerCase().includes(wanted)),
  );
}

const searchable = (group: Group) => [
  group.reason.kind,
  group.reason.detail,
  verdictLabel(group.verdict),
  groupSpan(group),
  ...(group.differences?.kept.map((difference) => difference.path) ?? []),
];

/** `8 Dec 08:00 to 19:00`, in Asia/Bangkok. */
export const groupSpan = (group: Group) => hourSpanLabel(group.firstHour, group.lastHour);

export function verdictChips(groups: Group[]): Chip<string>[] {
  return [
    { value: '', label: 'All', count: groups.length, tone: 'dark' },
    ...GROUP_VERDICTS.map((verdict) => ({
      value: verdict,
      label: verdictLabel(verdict),
      count: groups.filter((group) => group.verdict === verdict).length,
      tone: verdictTone(verdict),
    })),
  ];
}
