import type { ReactNode } from 'react';
import { Link, type To } from 'react-router';
import styles from './PageHeader.module.css';

export type Crumb = { label: string; to?: To };

type Props = {
  title: ReactNode;
  /** A label beside the title, such as the status of what the page shows. */
  mark?: ReactNode;
  /** One line under the title. */
  lead?: ReactNode;
  /** The way back; the last crumb is the page itself and has no link. */
  crumbs?: Crumb[];
  actions?: ReactNode;
};

export function PageHeader({ title, mark, lead, crumbs, actions }: Props) {
  return (
    <header className={styles.header}>
      <div className={styles.words}>
        <div className={styles.heading}>
          <h1 className={styles.title}>{title}</h1>
          {mark}
        </div>
        {crumbs && (
          <nav aria-label="Breadcrumb" className={styles.crumbs}>
            {crumbs.map((crumb, index) => (
              <span key={crumb.label} className={styles.crumb}>
                {index > 0 && <span className={styles.dot} aria-hidden="true" />}
                {crumb.to ? (
                  <Link to={crumb.to}>{crumb.label}</Link>
                ) : (
                  <span className={styles.here} aria-current="page">
                    {crumb.label}
                  </span>
                )}
              </span>
            ))}
          </nav>
        )}
        {lead && <p className={styles.lead}>{lead}</p>}
      </div>
      {actions && <div className={styles.actions}>{actions}</div>}
    </header>
  );
}
