import type { ReplaySummary } from '../../api/replays';
import type { Report } from '../../api/report';
import { Card, CardTitle } from '../../design/Card';
import { Entrance } from '../../design/motion';
import { useUrlState } from '../../url/useUrlState';
import { CoverageMissing } from './CoverageMissing';
import { CoverageSummary } from './CoverageSummary';
import styles from './CoverageTab.module.css';
import { fileRows, filterFiles, filterGaps, gapRows } from './coverage';
import { FileList } from './FileList';
import { SourceCard } from './SourceCard';

const DEFAULTS = { view: 'files', q: '', gaps: '', file: '', line: '' };

type Props = {
  replay: ReplaySummary;
  report: Report;
};

/**
 * Which lines of the handler the replay ran. The view, the search, the file and the line
 * live in the URL, so a gap can be linked.
 */
export function CoverageTab({ replay, report }: Props) {
  const [state, change] = useUrlState(DEFAULTS);
  const { coverage } = report;

  if (coverage.status !== 'measured')
    return (
      <Card aria-labelledby="no-coverage">
        <CardTitle id="no-coverage">
          {coverage.status === 'off' ? 'Coverage off' : 'Coverage was not measured'}
        </CardTitle>
        <CoverageMissing replay={replay} status={coverage.status} />
      </Card>
    );

  const rows = fileRows(coverage.files);
  const chosenPath = coverage.files.some((file) => file.path === state.file)
    ? state.file
    : rows[0]?.path;
  const chosen = coverage.files.find((file) => file.path === chosenPath);
  const line = Number(state.line);
  const gaps = gapRows(coverage.files);
  return (
    <>
      <CoverageSummary coverage={coverage} />
      <div className={styles.panes}>
        <FileList
          view={state.view === 'gaps' ? 'gaps' : 'files'}
          files={filterFiles(rows, { q: state.q, onlyGaps: state.gaps === 'only' })}
          gaps={filterGaps(gaps, state.q)}
          fileCount={rows.length}
          gapCount={gaps.length}
          filesWithGap={rows.filter((row) => row.gapLines > 0).length}
          chosen={{ path: chosenPath, line }}
          q={state.q}
          onlyGaps={state.gaps === 'only'}
          onFilter={change}
        />
        {chosen && (
          <Entrance key={chosen.path} className={styles.source}>
            <SourceCard
              replayId={replay.id}
              file={chosen}
              line={Number.isInteger(line) && line > 0 ? line : undefined}
            />
          </Entrance>
        )}
      </div>
    </>
  );
}
