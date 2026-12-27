import { useQuery } from '@tanstack/react-query';
import { useMemo, type ReactNode } from 'react';
import { useSearchParams } from 'react-router';
import { errorMessage } from '../../api/errorMessage';
import { sourceTextQuery } from '../../api/queries';
import type { CoverageFile } from '../../api/report';
import { ButtonLink } from '../../design/Button';
import { Card } from '../../design/Card';
import { ChevronLeftIcon, ChevronRightIcon } from '../../design/icons';
import { Notice } from '../../design/Notice';
import { Skeleton } from '../../design/Skeleton';
import text from '../../design/text.module.css';
import { withUrlState } from '../../url/useUrlState';
import { counted } from '../../words';
import { gapLabel } from './coverage';
import styles from './CoverageTab.module.css';
import { GapList } from './GapList';
import { gapPlace, sourceLines } from './sourceLines';
import { SourceView } from './SourceView';

type Props = {
  replayId: string;
  file: CoverageFile;
  /** The line a link pointed at. */
  line?: number;
};

/** One measured file: its text with a mark on every line, or only its gaps when the text was not kept. */
export function SourceCard({ replayId, file, line }: Props) {
  const source = useQuery({
    ...sourceTextQuery(replayId, file.path),
    enabled: file.sourceSkipped === undefined,
  });
  const sourceText = source.data?.text;
  const lines = useMemo(
    () => (sourceText === undefined ? undefined : sourceLines(sourceText, file)),
    [sourceText, file],
  );
  const [search] = useSearchParams();
  const place = gapPlace(file, line);
  const gap = place.number === undefined ? undefined : file.gaps[place.number - 1];
  const toLine = (target: number) => ({
    search: withUrlState(search, { line: '' }, { line: String(target) }).toString(),
  });

  return (
    <Card flush aria-labelledby="source-file">
      <div className={styles.sourceHead}>
        <div className={styles.sourceName}>
          <h2 id="source-file" className={styles.path}>
            {file.path}
          </h2>
          <span className={text.second}>
            {gap && place.number !== undefined
              ? `Gap ${place.number} of ${file.gaps.length}: ${gapLabel(gap.lines).toLowerCase()}. `
              : ''}
            {counted(file.lines.missed, 'line')} missed, {file.lines.partlyCovered} partly covered.
          </span>
        </div>
        {file.gaps.length > 0 && (
          <div className={styles.steps}>
            <GapStep to={place.previous === undefined ? undefined : toLine(place.previous)}>
              <ChevronLeftIcon size={14} />
              Previous gap
            </GapStep>
            <GapStep to={place.next === undefined ? undefined : toLine(place.next)}>
              Next gap
              <ChevronRightIcon size={14} />
            </GapStep>
          </div>
        )}
      </div>
      {file.sourceSkipped !== undefined && (
        <Unkept file={file}>
          The source text of this file was not kept: {file.sourceSkipped}.
        </Unkept>
      )}
      {source.error && <Unkept file={file}>{errorMessage(source.error)}</Unkept>}
      {source.isLoading && <SourceSkeleton />}
      {lines && <SourceView lines={lines} line={line} />}
    </Card>
  );
}

function GapStep({ to, children }: { to?: { search: string }; children: ReactNode }) {
  return to ? (
    <ButtonLink variant="outline" size="small" replace to={to}>
      {children}
    </ButtonLink>
  ) : (
    <span className={styles.noStep}>{children}</span>
  );
}

function Unkept({ file, children }: { file: CoverageFile; children: ReactNode }) {
  return (
    <div className={styles.unkept}>
      <Notice tone="neutral">{children} The gaps are listed without the code.</Notice>
      <GapList gaps={file.gaps} />
    </div>
  );
}

function SourceSkeleton() {
  return (
    <div role="status" aria-label="Loading the source text" className={styles.loading}>
      {[62, 40, 78, 55, 70, 30, 66, 48].map((width) => (
        <Skeleton key={width} width={`${width}%`} />
      ))}
    </div>
  );
}
