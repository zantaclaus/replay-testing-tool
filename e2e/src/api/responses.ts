import { appendFileSync, readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { stack } from '../stack/stack';

const file = resolve(stack.files, 'api-responses.log');

/** Every body the tool answered with during the suite, so that one test can search all of them for a recorded value. */
export const responses = {
  keep(request: string, status: number, body: string): void {
    appendFileSync(file, `${request} ${status}\n${body}\n`);
  },
  all(): string {
    return readFileSync(file, 'utf8');
  },
};
