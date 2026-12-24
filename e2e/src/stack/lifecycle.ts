import { mkdir, rm } from 'node:fs/promises';
import { resolve } from 'node:path';
import { run } from './command';
import { compose, saveLogs } from './compose';
import { loadMockData, type MockData } from './mockData';
import { stack } from './stack';

const scriptEnvironment = { ...stack.environment, COMPOSE_PROJECT_NAME: stack.project };

/** Builds the tool's image and starts the stack, or starts it again over itself: `make up` for this stack. */
export function up(): Promise<string> {
  return run('scripts/up.sh', [], { withinMillis: 20 * 60_000, environment: scriptEnvironment });
}

/**
 * Starts the stack from nothing: no volume of an earlier run survives. `scripts/up.sh` stops at once, naming the
 * port, when another program holds one the stack publishes.
 */
export async function startStack(...data: MockData[]): Promise<void> {
  const dockerCpus = await run('docker', ['info', '--format', '{{.NCPU}}'], {
    withinMillis: 30_000,
  }).catch(() => {
    throw new Error('Docker is not running: the end-to-end tests need it.');
  });
  if (stack.cpus !== undefined && stack.cpus > Number(dockerCpus)) {
    throw new Error(
      `The stack is to share ${stack.cpus} CPUs and Docker has ${dockerCpus.trim()}. ` +
        'Give Docker more, or name fewer in E2E_CPUS and read the figures as measured on that many.',
    );
  }
  await compose(['down', '--volumes', '--remove-orphans'], 120_000);
  await rm(stack.files, { recursive: true, force: true });
  await mkdir(stack.files, { recursive: true });

  await up().catch((error: unknown) => {
    throw new Error('For this stack each port variable has E2E_ in front: E2E_TOOL_1_PORT.', {
      cause: error,
    });
  });
  await run('scripts/build-sample-images.sh', [], {
    withinMillis: 10 * 60_000,
    environment: scriptEnvironment,
  });
  for (const hours of data) await loadMockData(hours);
}

/** Keeps the containers' logs, for a failure that has to be read after the fact, and removes the stack. */
export async function stopStack(): Promise<void> {
  await saveLogs(resolve(stack.files, 'containers.log'));
  await compose(['down', '--volumes', '--remove-orphans'], 120_000);
}
