import type { ReactNode } from 'react';
import { Link, type To } from 'react-router';
import { classNames } from './classNames';
import styles from './Tabs.module.css';

export type Tab = {
  to: To;
  label: string;
  current: boolean;
  /** A count label or any other mark after the name. */
  mark?: ReactNode;
};

type Props = {
  /** What the tabs choose between, for screen readers. */
  label: string;
  tabs: Tab[];
  /** On the page itself, not inside a card, so the tabs start at the left edge. */
  bare?: boolean;
};

export function Tabs({ label, tabs, bare = false }: Props) {
  return (
    <nav aria-label={label} className={classNames(styles.tabs, bare && styles.bare)}>
      {tabs.map((tab) => (
        <Link
          key={tab.label}
          to={tab.to}
          replace
          aria-current={tab.current ? 'page' : undefined}
          className={classNames(styles.tab, tab.current && styles.current)}
        >
          {tab.label} {tab.mark}
        </Link>
      ))}
    </nav>
  );
}
