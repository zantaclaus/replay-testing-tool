import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useState, type ReactNode, type SubmitEvent } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router';
import { errorMessage } from '../api/errorMessage';
import { ApiError } from '../api/http';
import { replaysQuery } from '../api/queries';
import { startReplay } from '../api/replays';
import { paths } from '../app/paths';
import { Card } from '../design/Card';
import { Page } from '../design/Page';
import { PageHeader, type Crumb } from '../design/PageHeader';
import { short } from '../words';
import { CoverageStep } from './CoverageStep';
import { checkForm, firstProblem, handlerOf, initialForm, rangeOf, type ReplayForm } from './form';
import { HandlerStep } from './HandlerStep';
import { HoursStep } from './HoursStep';
import { ImageStep } from './ImageStep';
import styles from './NewReplayPage.module.css';
import { readPrefill, type Prefill } from './prefill';
import { Summary } from './Summary';
import { useImageLookup } from './useImageLookup';

export function NewReplayPage() {
  const [search] = useSearchParams();
  const [prefill] = useState(() => readPrefill(search));
  const [form, setForm] = useState(() => initialForm(prefill, new Date()));
  const change = (changes: Partial<ReplayForm>) => {
    setForm((current) => ({ ...current, ...changes }));
  };

  const lookup = useImageLookup(form.image);
  const { problems, request } = checkForm(form, lookup);

  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const start = useMutation({
    mutationFn: startReplay,
    // Also after a start that got no answer: the replay may be in the list all the same.
    onSettled: () => {
      void queryClient.invalidateQueries({ queryKey: replaysQuery.queryKey });
    },
  });

  const submit = (event: SubmitEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!request) return;
    start.mutate(request, {
      // Given here and not above, so that it does not run once the reader has left the page.
      onSuccess: ({ id }) => {
        void navigate(paths.replay(id));
      },
    });
  };

  const title = prefill.again ? 'Replay again' : 'New replay';
  return (
    <Page>
      <PageHeader title={title} crumbs={crumbsOf(prefill, title)} />
      <form className={styles.layout} onSubmit={submit} noValidate>
        <Card flush aria-label="Replay settings" className={styles.settings}>
          <ImageStep
            reference={form.image}
            onReference={(image) => {
              change({ image });
            }}
            lookup={lookup}
            problem={problems.image}
          />
          <HandlerStep
            image={lookup.image}
            handler={handlerOf(form, lookup.image)}
            kept={prefill.handler}
            onHandler={(handler) => {
              change({ handler });
            }}
          />
          <HoursStep
            fields={form}
            onChange={change}
            range={rangeOf(form)}
            problem={problems.hours}
          />
          <CoverageStep
            coverage={form.coverage}
            onCoverage={(coverage) => {
              change({ coverage });
            }}
          />
        </Card>
        <Summary
          image={lookup.image}
          earlierCommit={prefill.again ? prefill.image : undefined}
          handler={handlerOf(form, lookup.image)}
          range={rangeOf(form)}
          coverage={form.coverage}
          problem={firstProblem({ problems })}
          starting={start.isPending || start.isSuccess}
          failure={start.error && whyNotStarted(start.error)}
        />
      </form>
    </Page>
  );
}

/** Only an answer from the tool says that no replay was started; without one it may have been. */
const whyNotStarted = (error: Error): ReactNode =>
  error instanceof ApiError ? (
    errorMessage(error)
  ) : (
    <>
      The tool did not say whether the replay started. Look for it in{' '}
      <Link to={paths.replays}>the list of replays</Link> before you start it again.
    </>
  );

function crumbsOf(prefill: Prefill, title: string): Crumb[] {
  const earlier: Crumb[] =
    prefill.again && prefill.handler && prefill.image
      ? [
          {
            label: `${prefill.handler} on ${short(prefill.image)}`,
            to: paths.replay(prefill.again),
          },
        ]
      : [];
  return [{ label: 'Replays', to: paths.replays }, ...earlier, { label: title }];
}
