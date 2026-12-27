import { createWriteStream } from 'node:fs';
import { run, stream } from './command';
import { stack } from './stack';

const composeArgs = (args: string[]) => ['compose', '--project-name', stack.project, ...args];
const limits = (withinMillis: number, environment: Record<string, string> = {}) => ({
  withinMillis,
  environment: { ...stack.environment, ...environment },
});

export type ToolService = 'tool-1' | 'tool-2';
export const toolServices: ToolService[] = ['tool-1', 'tool-2'];

export function compose(
  args: string[],
  withinMillis = 60_000,
  environment?: Record<string, string>,
): Promise<string> {
  return run('docker', composeArgs(args), limits(withinMillis, environment));
}

/**
 * Creates tool-1 again with a lane count. A replay takes the lanes of the instance that starts it, and an instance
 * reads REPLAY_LANES once, when it starts.
 */
export async function startTool1WithLanes(lanes: number): Promise<void> {
  await compose(['up', '--detach', '--wait', 'tool-1'], 120_000, { TOOL_1_LANES: `${lanes}` });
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
