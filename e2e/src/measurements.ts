import { readFile, writeFile } from 'node:fs/promises';
import { cpus, totalmem } from 'node:os';
import { resolve } from 'node:path';
import { run } from './stack/command';
import { repository, stack } from './stack/stack';

const document = resolve(repository, 'docs/measurements.md');
const begin = '<!-- bench:begin -->';
const end = '<!-- bench:end -->';

const gigabytes = (bytes: number) => `${Math.round(bytes / 1024 ** 3)} GB`;

/** The laptop and the machine Docker runs the containers on, which on a Mac is a VM with a size of its own. */
export async function machine(): Promise<string> {
  const docker = await run('docker', ['info', '--format', '{{.NCPU}} {{.MemTotal}}'], {
    withinMillis: 30_000,
  });
  const [dockerCpus, dockerMemory] = docker.trim().split(' ').map(Number);
  const share =
    stack.cpus === undefined ? '' : `, of which the stack's containers share ${stack.cpus} CPUs`;
  return (
    `${cpus()[0]?.model ?? 'unknown CPU'}, ${cpus().length} cores, ${gigabytes(totalmem())}; ` +
    `Docker has ${dockerCpus} CPUs and ${gigabytes(dockerMemory ?? 0)}${share}`
  );
}

/** Replaces what the bench wrote last time, between its two markers, and leaves the rest of the document alone. */
export async function writeBench(markdown: string): Promise<void> {
  const text = await readFile(document, 'utf8');
  const from = text.indexOf(begin);
  const to = text.indexOf(end);
  if (from < 0 || to < from) throw new Error(`docs/measurements.md lacks ${begin} and ${end}`);
  await writeFile(
    document,
    `${text.slice(0, from + begin.length)}\n${markdown}\n${text.slice(to)}`,
  );
}
