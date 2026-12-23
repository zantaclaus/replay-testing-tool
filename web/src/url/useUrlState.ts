import { useCallback, useMemo } from 'react';
import { useSearchParams } from 'react-router';

/**
 * The search parameters after some state changed. A value equal to its default leaves the URL,
 * so a link to the page as it first opens stays clean. Parameters the state does not own are kept.
 */
export function withUrlState<Key extends string>(
  search: URLSearchParams,
  defaults: Readonly<Record<Key, string>>,
  changes: Partial<Record<Key, string>>,
): URLSearchParams {
  const next = new URLSearchParams(search);
  for (const [key, value] of Object.entries(changes) as [Key, string][]) {
    if (value === defaults[key]) next.delete(key);
    else next.set(key, value);
  }
  return next;
}

export function readUrlState<Key extends string>(
  search: URLSearchParams,
  defaults: Readonly<Record<Key, string>>,
): Record<Key, string> {
  const keys = Object.keys(defaults) as Key[];
  return Object.fromEntries(keys.map((key) => [key, search.get(key) ?? defaults[key]])) as Record<
    Key,
    string
  >;
}

/**
 * State that lives in the search parameters, so every filter can be linked.
 * `defaults` must be the same object on every render.
 */
export function useUrlState<Key extends string>(
  defaults: Readonly<Record<Key, string>>,
): [Record<Key, string>, (changes: Partial<Record<Key, string>>) => void] {
  const [search, setSearch] = useSearchParams();
  const state = useMemo(() => readUrlState(search, defaults), [search, defaults]);
  const change = useCallback(
    (changes: Partial<Record<Key, string>>) => {
      setSearch((current) => withUrlState(current, defaults, changes), { replace: true });
    },
    [setSearch, defaults],
  );
  return [state, change];
}
