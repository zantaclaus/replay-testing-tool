import { IconButton } from './IconButton';
import { ChevronLeftIcon, ChevronRightIcon } from './icons';
import styles from './Pagination.module.css';

type Props = {
  /** The first page is 1. */
  page: number;
  pageSize: number;
  total: number;
  onPage: (page: number) => void;
};

export function Pagination({ page, pageSize, total, onPage }: Props) {
  const first = total === 0 ? 0 : (page - 1) * pageSize + 1;
  const last = Math.min(page * pageSize, total);
  return (
    <div className={styles.pagination}>
      <span>
        Rows per page: <b>{pageSize}</b>
      </span>
      <span>
        {first}-{last} of {total}
      </span>
      <span className={styles.buttons}>
        <IconButton
          aria-label="Previous page"
          disabled={page <= 1}
          onClick={() => {
            onPage(page - 1);
          }}
        >
          <ChevronLeftIcon />
        </IconButton>
        <IconButton
          aria-label="Next page"
          disabled={last >= total}
          onClick={() => {
            onPage(page + 1);
          }}
        >
          <ChevronRightIcon />
        </IconButton>
      </span>
    </div>
  );
}
