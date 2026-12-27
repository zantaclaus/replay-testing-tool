import { inService, toolServices } from './stack/compose';

export interface Jvm {
  commandLine: string[];
  /** The largest core file the process may write, as the limit it can raise itself and the one it cannot: `0 0`. */
  coreLimits: string;
}

/** The JVMs alive in a tool's container. */
async function jvmsOf(service: string): Promise<Jvm[]> {
  const processes = await inService(service, [
    'sh',
    '-c',
    `for process in /proc/[0-9]*; do
       echo "$(grep 'Max core file size' $process/limits | tr -s ' ' | cut -d ' ' -f 5,6) $(tr '\\0' ' ' < $process/cmdline)"
     done 2>/dev/null`,
  ]);
  return processes
    .split('\n')
    .map((line) => line.trim().split(' '))
    .filter(([, , program]) => program?.endsWith('java'))
    .map(([soft, hard, ...commandLine]) => ({ commandLine, coreLimits: `${soft} ${hard}` }));
}

export const mainClassOf = (jvm: Jvm): string | undefined =>
  jvm.commandLine.find((argument) => argument.endsWith('.Main'));

/** The JVMs of both instances: the tools' own and the replay JVMs they run. */
export async function runningJvms(): Promise<Jvm[]> {
  return (await Promise.all(toolServices.map(jvmsOf))).flat();
}
