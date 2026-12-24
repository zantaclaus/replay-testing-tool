import { createWriteStream } from 'node:fs';
import { run, stream } from './command';
import { stack } from './stack';

const composeArgs = (args: string[]) => ['compose', '--project-name', stack.project, ...args];
const limits = (withinMillis: number) => ({ withinMillis, environment: stack.environment });

export type ToolService = 'tool-1' | 'tool-2';
export const toolServices: ToolService[] = ['tool-1', 'tool-2'];

export function compose(args: string[], withinMillis = 60_000): Promise<string> {
  return run('docker', composeArgs(args), limits(withinMillis));
}

/** Runs a command inside a service's container, as the user its image runs as or as another, and gives what it printed. */
export function inService(service: string, command: string[], user?: string): Promise<string> {
  const asUser = user === undefined ? [] : ['--user', user];
  return compose(['exec', '--no-TTY', ...asUser, service, ...command]);
}

/** How often each marker appears in what a compose command prints, without holding the output. */
export async function occurrences<Marker extends string>(
  args: string[],
  markers: Marker[],
): Promise<Record<Marker, number>> {
  const found = markers.map((marker) => ({ marker, count: 0, tail: '' }));
  await stream('docker', composeArgs(args), limits(120_000), (chunk) => {
    for (const each of found) {
      const text = each.tail + chunk;
      each.count += text.split(each.marker).length - 1;
      // A marker cut in two by the chunk border is found with the next chunk; a whole one cannot fit in the tail.
      each.tail = text.slice(Math.max(0, text.length - each.marker.length + 1));
    }
  });
  return Object.fromEntries(found.map(({ marker, count }) => [marker, count])) as Record<
    Marker,
    number
  >;
}

export async function saveLogs(file: string): Promise<void> {
  const log = createWriteStream(file);
  await stream(
    'docker',
    composeArgs(['logs', '--no-color', '--timestamps']),
    limits(120_000),
    (chunk) => log.write(chunk),
  );
  await new Promise((closed) => log.end(closed));
}
