import { test as base } from '@playwright/test';
import { responses } from './api/responses';

const formatted = new Intl.NumberFormat('en-US');

/** A count as the pages write it: 1,113. */
export const counted = (count: number) => formatted.format(count);

/** A page test whose API answers are kept with the suite's others, for the canary search. */
export const test = base.extend<{ keptResponses: undefined }>({
  keptResponses: [
    async ({ page }, use) => {
      const kept: Promise<void>[] = [];
      page.on('response', (response) => {
        if (response.headers()['content-type']?.startsWith('application/json') !== true) return;
        const request = `${response.request().method()} ${new URL(response.url()).pathname}`;
        kept.push(
          response.text().then(
            (body) => {
              responses.keep(request, response.status(), body);
            },
            // The page moved on before the body was read. The same endpoint is read by the API tests.
            () => undefined,
          ),
        );
      });
      await use(undefined);
      await Promise.all(kept);
    },
    { auto: true },
  ],
});

export { expect } from '@playwright/test';
