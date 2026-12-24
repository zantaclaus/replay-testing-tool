import { execFile, spawn } from 'node:child_process';
import { promisify } from 'node:util';
import { repository } from './stack';

const execute = promisify(execFile);

export interface Limits {
  withinMillis: number;
  environment?: Record<string, string>;
}

/** Runs a program from the repository root and gives its standard output. A failure carries the end of what it printed. */
export async function run(program: string, args: string[], limits: Limits): Promise<string> {
  try {
    const { stdout } = await execute(program, args, {
      cwd: repository,
      env: { ...process.env, ...limits.environment },
      timeout: limits.withinMillis,
      maxBuffer: 64 * 1024 * 1024,
    });
    return stdout;
  } catch (error) {
    const { stdout = '', stderr = '' } = error as { stdout?: string; stderr?: string };
    const printed = `${stdout}\n${stderr}`.trim().split('\n').slice(-40).join('\n');
    throw new Error(`${program} ${args.join(' ')} failed:\n${printed}`, { cause: error });
  }
}

/**
 * Runs a program whose output may be too large to hold and hands each chunk to `read`. Chunks are text; a caller
 * that searches them must allow for a match cut in two.
 */
export async function stream(
  program: string,
  args: string[],
  limits: Limits,
  read: (chunk: string) => void,
): Promise<void> {
  const child = spawn(program, args, {
    cwd: repository,
    env: { ...process.env, ...limits.environment },
    stdio: ['ignore', 'pipe', 'pipe'],
    timeout: limits.withinMillis,
  });
  child.stdout.setEncoding('utf8').on('data', read);
  child.stderr.setEncoding('utf8').on('data', read);
  const status = await new Promise<number | null>((ended, failed) => {
    child.on('error', failed).on('close', ended);
  });
  if (status !== 0) {
    throw new Error(`${program} ${args.join(' ')} ended with status ${status ?? 'none (killed)'}`);
  }
}
