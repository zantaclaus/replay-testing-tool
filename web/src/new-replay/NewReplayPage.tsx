import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useState, type SubmitEvent } from 'react';
import { useNavigate, useSearchParams } from 'react-router';
import { errorMessage } from '../api/errorMessage';
import { replaysQuery } from '../api/queries';
import { startReplay } from '../api/replays';
import { paths } from '../app/paths';
import { Card } from '../design/Card';
import { Page } from '../design/Page';
import { PageHeader, type Crumb } from '../design/PageHeader';
import { short } from '../words';
import { checkForm, firstProblem, handlerOf, initialForm, rangeOf, type ReplayForm } from './form';
import { HandlerStep } from './HandlerStep';
import { HoursStep } from './HoursStep';
import { ImageStep } from './ImageStep';
import styles from './NewReplayPage.module.css';
import { OptionsStep } from './OptionsStep';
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
  const { problems, request } = checkForm(form, lookup.image);

  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const start = useMutation({
    mutationFn: startReplay,
    onSuccess: async ({ id }) => {
      await queryClient.invalidateQueries({ queryKey: replaysQuery.queryKey });
      await navigate(paths.replay(id));
    },
  });

  const submit = (event: SubmitEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (request) start.mutate(request);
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
          <OptionsStep
            lanes={form.lanes}
            coverage={form.coverage}
            onLanes={(lanes) => {
              change({ lanes });
            }}
            onCoverage={(coverage) => {
              change({ coverage });
            }}
            problem={problems.lanes}
          />
        </Card>
        <Summary
          image={lookup.image}
          earlierCommit={prefill.again ? prefill.image : undefined}
          handler={handlerOf(form, lookup.image)}
          range={rangeOf(form)}
          lanes={form.lanes}
          coverage={form.coverage}
          problem={firstProblem({ problems })}
          starting={start.isPending}
          failure={start.error ? errorMessage(start.error) : undefined}
        />
      </form>
    </Page>
  );
}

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
