import { Link, NavLink, type To } from 'react-router';
import { classNames } from './classNames';
import { Label } from './Label';
import styles from './Sidebar.module.css';
import { Skeleton } from './Skeleton';
import text from './text.module.css';
import type { Tone } from './tone';
import tones from './tone.module.css';

export type SidebarReplay = {
  id: string;
  to: To;
  handler: string;
  commit: string;
  /** `24 h` */
  hours: string;
  state: { label: string; tone: Tone };
};

type Props = {
  /** Where the brand and the three entries of the navigation lead. */
  links: { replays: To; newReplay: To; service: To };
  /** Nothing while the list is loading, or when it could not be loaded. */
  replays?: { total: number; latest: SidebarReplay[] };
  /** The list could not be loaded, so there is nothing to wait for. */
  replaysFailed?: boolean;
  /** The colour of the dot beside Service; nothing until readiness is known. */
  serviceTone?: Tone;
  /** The id of the replay on screen, which is marked as the current page. */
  currentReplayId?: string;
};

export function Sidebar({
  links,
  replays,
  replaysFailed = false,
  serviceTone,
  currentReplayId,
}: Props) {
  return (
    <aside aria-label="Navigation" className={styles.sidebar}>
      <Link to={links.replays} className={styles.brand}>
        <Logo />
        <span>Replay Tool</span>
      </Link>

      <div className={styles.section}>OVERVIEW</div>
      <NavLink to={links.replays} end className={styles.nav}>
        <ReplaysIcon />
        <span className={styles.grow}>Replays</span>{' '}
        {replays && (
          <Label tone="grey" size="small">
            {replays.total}
          </Label>
        )}
      </NavLink>
      <NavLink to={links.newReplay} className={styles.nav}>
        <NewReplayIcon />
        <span className={styles.grow}>New replay</span>
      </NavLink>
      <NavLink to={links.service} className={styles.nav}>
        <ServiceIcon />
        <span className={styles.grow}>Service</span>
        {serviceTone && <span className={classNames(styles.serviceDot, tones[serviceTone])} />}
      </NavLink>

      <div className={styles.section}>LATEST REPLAYS</div>
      {replays ? (
        <>
          {replays.latest.map((replay) => (
            <Link
              key={replay.id}
              to={replay.to}
              aria-current={replay.id === currentReplayId ? 'page' : undefined}
              className={styles.replay}
            >
              <span className={styles.replayWords}>
                <span className={classNames(text.ellipsis, styles.replayHandler)}>
                  {replay.handler}
                </span>
                <span className={styles.replayDetail}>
                  <span className={styles.replayCommit}>{replay.commit}</span> · {replay.hours}
                </span>
              </span>
              <Label tone={replay.state.tone} size="small">
                {replay.state.label}
              </Label>
            </Link>
          ))}
          <Link to={links.replays} className={styles.all}>
            All {replays.total} replays
          </Link>
        </>
      ) : replaysFailed ? (
        <p className={styles.failed}>The replays could not be loaded.</p>
      ) : (
        <div className={styles.loading} aria-busy="true" aria-label="Loading the latest replays">
          <Skeleton height={40} radius={8} />
          <Skeleton height={40} radius={8} />
          <Skeleton height={40} radius={8} />
        </div>
      )}
    </aside>
  );
}

function Logo() {
  return (
    <svg width="32" height="32" viewBox="0 0 32 32" aria-hidden="true" className={styles.logo}>
      <circle cx="16" cy="16" r="8" fill="var(--accent-light)" opacity="0.35" />
      <path
        d="M26 16a10 10 0 1 1-2.93-7.07"
        fill="none"
        stroke="var(--accent-fill)"
        strokeWidth="2.6"
        strokeLinecap="round"
      />
      <path
        d="M18.3 8.93h4.77V4.16"
        fill="none"
        stroke="var(--accent-fill)"
        strokeWidth="2.6"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
      <path d="M14 12.2v7.6l6-3.8z" fill="var(--accent-fill)" />
    </svg>
  );
}

function ReplaysIcon() {
  return (
    <svg width="24" height="24" viewBox="0 0 24 24" aria-hidden="true">
      <rect x="3" y="4" width="18" height="16" rx="4" fill="currentColor" opacity="0.32" />
      <path
        d="M7.5 9h9M7.5 12h9M7.5 15h5"
        stroke="currentColor"
        strokeWidth="1.8"
        strokeLinecap="round"
      />
    </svg>
  );
}

function NewReplayIcon() {
  return (
    <svg width="24" height="24" viewBox="0 0 24 24" aria-hidden="true">
      <circle cx="12" cy="12" r="9" fill="currentColor" opacity="0.32" />
      <path d="M12 8v8M8 12h8" stroke="currentColor" strokeWidth="1.9" strokeLinecap="round" />
    </svg>
  );
}

function ServiceIcon() {
  return (
    <svg width="24" height="24" viewBox="0 0 24 24" aria-hidden="true">
      <rect x="3.5" y="4" width="17" height="7" rx="2.5" fill="currentColor" opacity="0.32" />
      <rect x="3.5" y="13" width="17" height="7" rx="2.5" fill="currentColor" />
      <circle cx="7.5" cy="16.5" r="1.2" fill="var(--color-on-fill)" />
    </svg>
  );
}
