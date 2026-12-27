import { existsSync } from 'node:fs';
import { mkdir, rm } from 'node:fs/promises';
import { resolve } from 'node:path';
import { run } from './command';
import { compose, saveLogs } from './compose';
import { loadMockData, plantedPath, type MockData } from './mockData';
import { stack } from './stack';

/**
 * With E2E_KEEP=1 the stack outlives the tests, to look at after a failure, and the next run with it starts on that
 * stack instead of from nothing. `docker compose --project-name replay-e2e down --volumes` removes it, as does the
 * next run without it.
 */
const keepsStack = process.env.E2E_KEEP === '1';

const scriptEnvironment = { ...stack.environment, COMPOSE_PROJECT_NAME: stack.project };

/** Builds the tool's image and starts the stack, or starts it again over itself: `make up` for this stack. */
export function up(): Promise<string> {
  return run('scripts/up.sh', [], { withinMillis: 20 * 60_000, environment: scriptEnvironment });
}

/** The stack an earlier run kept, with all of these hours in its bucket. */
async function isKept(data: MockData[]): Promise<boolean> {
  if (!keepsStack || !data.every((hours) => existsSync(plantedPath(hours)))) return false;
  return (await compose(['ps', '--quiet'])).trim() !== '';
}

/** Starts the stack, and when `scripts/up.sh` stops at a port another program holds, says how this stack names it. */
async function upOnFreePorts(): Promise<void> {
  await up().catch((error: unknown) => {
    if (!(error instanceof Error && error.message.includes('held by another program'))) throw error;
    throw new Error('For this stack each port variable has E2E_ in front: E2E_TOOL_1_PORT.', {
      cause: error,
    });
  });
}

/**
 * Starts the stack from nothing: no volume of an earlier run survives. Only a stack kept on purpose is started again
 * over itself, with the tool built anew and with the sample images and the hours it has.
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
  if (await isKept(data)) {
    await upOnFreePorts();
    return;
  }
  await compose(['down', '--volumes', '--remove-orphans'], 120_000);
  await rm(stack.files, { recursive: true, force: true });
  await mkdir(stack.files, { recursive: true });

  await upOnFreePorts();
  await run('scripts/build-sample-images.sh', [], {
    withinMillis: 10 * 60_000,
    environment: scriptEnvironment,
  });
  for (const hours of data) await loadMockData(hours);
}

/** Keeps the containers' logs, for a failure that has to be read after the fact, and removes the stack. */
export async function stopStack(): Promise<void> {
  try {
    await saveLogs(resolve(stack.files, 'containers.log'));
  } finally {
    if (!keepsStack) await compose(['down', '--volumes', '--remove-orphans'], 120_000);
  }
}
