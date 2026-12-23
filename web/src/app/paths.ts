export const REPLAY_TABS = ['overview', 'not-a-match', 'coverage', 'rules', 'hours'] as const;

export type ReplayTab = (typeof REPLAY_TABS)[number];

export const paths = {
  replays: '/replays',
  newReplay: '/replays/new',
  service: '/service',
  replay: (id: string, tab: ReplayTab = 'overview') => `/replays/${id}/${tab}`,
} as const;
