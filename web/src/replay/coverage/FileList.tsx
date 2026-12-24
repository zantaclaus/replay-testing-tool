import { Link, useSearchParams } from 'react-router';
import { Card } from '../../design/Card';
import { Checkbox } from '../../design/Checkbox';
import { classNames } from '../../design/classNames';
import { SearchIcon } from '../../design/icons';
import { StaggerItem, StaggerList } from '../../design/motion';
import { ProgressBar } from '../../design/ProgressBar';
import { Segmented } from '../../design/Segmented';
import { TextField } from '../../design/TextField';
import text from '../../design/text.module.css';
import { withUrlState } from '../../url/useUrlState';
import { shareLabel } from '../../words';
import type { FileRow, GapRow } from './coverage';
import styles from './CoverageTab.module.css';
import { GapKind } from './GapKind';

const NOT_CHOSEN = { file: '', line: '', view: 'files' };

type Props = {
  view: 'files' | 'gaps';
  /** The files the search and the checkbox leave, and the gaps the search leaves. */
  files: FileRow[];
  gaps: GapRow[];
  fileCount: number;
  gapCount: number;
  filesWithGap: number;
  chosen: { path?: string; line: number };
  q: string;
  onlyGaps: boolean;
  onFilter: (changes: { q?: string; gaps?: string }) => void;
};

function footOfGaps(gaps: GapRow[], gapCount: number) {
  if (gapCount === 0) return 'No gap: every measured line was covered.';
  if (gaps.length === 0) return 'No gap is in a file that matches this search.';
  return 'Files with the most gap lines first, then down each file';
}

const footOfFiles = (files: FileRow[]) =>
  files.length === 0 ? 'No file matches these filters.' : 'Most gap lines first';

/** The measured files, or every gap in them; picking one opens it on the right. */
export function FileList(props: Props) {
  const { view, files, gaps, chosen } = props;
  const [search] = useSearchParams();
  const to = (changes: Partial<typeof NOT_CHOSEN>) => ({
    search: withUrlState(search, NOT_CHOSEN, changes).toString(),
  });
  return (
    <Card flush aria-label={view === 'files' ? 'Files' : 'Gaps'} className={styles.list}>
      <div className={styles.filters}>
        <Segmented
          label="View"
          segments={[
            {
              to: to({ view: 'files' }),
              label: 'Files',
              count: props.fileCount,
              current: view === 'files',
            },
            {
              to: to({ view: 'gaps' }),
              label: 'Gaps',
              count: props.gapCount,
              current: view === 'gaps',
            },
          ]}
        />
        <TextField
          id="file-search"
          type="search"
          label="Search files"
          placeholder="Search files..."
          leading={<SearchIcon size={18} />}
          value={props.q}
          onChange={(event) => {
            props.onFilter({ q: event.target.value });
          }}
        />
        {view === 'files' && (
          <Checkbox
            label={`Only files with a gap, ${props.filesWithGap}`}
            checked={props.onlyGaps}
            onChange={(event) => {
              props.onFilter({ gaps: event.target.checked ? 'only' : '' });
            }}
          />
        )}
        <div className={styles.columns}>
          {view === 'files' ? (
            <>
              <span>File</span>
              <span>Covered · Gap lines</span>
            </>
          ) : (
            <>
              <span>Lines and file</span>
              <span>Kind</span>
            </>
          )}
        </div>
      </div>
      {view === 'files' ? (
        <StaggerList key="files" role="list" className={styles.rows}>
          {files.map((file) => (
            <StaggerItem key={file.path} role="listitem">
              <Link
                to={to({ file: file.path, line: '' })}
                replace
                aria-current={file.path === chosen.path ? 'true' : undefined}
                className={classNames(styles.file, file.path === chosen.path && styles.chosen)}
              >
                <span className={styles.name}>
                  <span className={classNames(text.mono, text.ellipsis)}>{file.name}</span>
                  <span className={classNames(text.second, text.ellipsis)}>{file.folder}</span>
                </span>
                <span title={`${shareLabel(file.coveredShare)} covered`}>
                  <ProgressBar
                    label={`Covered lines of ${file.name}`}
                    share={file.coveredShare}
                    tone="green"
                  />
                </span>
                <b className={classNames(styles.gapCount, file.gapLines > 0 && styles.hasGaps)}>
                  {file.gapLines}
                </b>
              </Link>
            </StaggerItem>
          ))}
        </StaggerList>
      ) : (
        <StaggerList key="gaps" role="list" className={styles.rows}>
          {gaps.map((gap) => {
            const isChosen = gap.path === chosen.path && gap.line === chosen.line;
            return (
              <StaggerItem key={`${gap.path} ${gap.line}`} role="listitem">
                <Link
                  to={to({ file: gap.path, line: String(gap.line), view: 'gaps' })}
                  replace
                  aria-current={isChosen ? 'true' : undefined}
                  className={classNames(styles.gap, isChosen && styles.chosen)}
                >
                  <span className={styles.gapLines}>{gap.label}</span>
                  <GapKind kind={gap.kind} />
                  <span className={classNames(text.mono, styles.gapFile)} title={gap.path}>
                    {gap.name}
                  </span>
                </Link>
              </StaggerItem>
            );
          })}
        </StaggerList>
      )}
      <div role="status" className={styles.foot}>
        {view === 'gaps' ? footOfGaps(gaps, props.gapCount) : footOfFiles(files)}
      </div>
    </Card>
  );
}
