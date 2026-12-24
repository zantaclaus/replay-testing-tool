import { delimiter, resolve } from 'node:path';

function hostPort(variable: string, fallback: number): number {
  const written = process.env[variable];
  if (written === undefined) return fallback;
  const port = Number(written);
  if (!Number.isInteger(port) || port < 1 || port > 65535) {
    throw new Error(`${variable} must be a port from 1 to 65535`);
  }
  return port;
}

const ports = {
  TOOL_1_PORT: hostPort('E2E_TOOL_1_PORT', 18081),
  TOOL_2_PORT: hostPort('E2E_TOOL_2_PORT', 18082),
  MINIO_PORT: hostPort('E2E_MINIO_PORT', 19000),
  MINIO_CONSOLE_PORT: hostPort('E2E_MINIO_CONSOLE_PORT', 19001),
  REGISTRY_PORT: hostPort('E2E_REGISTRY_PORT', 15050),
  MYSQL_PORT: hostPort('E2E_MYSQL_PORT', 13306),
};

export const repository = resolve(import.meta.dirname, '../../..');

/**
 * How many CPUs the whole stack shares, when the run names a number in E2E_CPUS: the bench and the volume replay
 * name 8, the cores of the laptop the requirement's targets are for. Without it the stack has all Docker has.
 */
function sharedCpus(): number | undefined {
  const written = process.env.E2E_CPUS;
  if (written === undefined || written === '') return undefined;
  const count = Number(written);
  if (!Number.isInteger(count) || count < 1)
    throw new Error('E2E_CPUS must be a whole number of CPUs');
  return count;
}

const cpus = sharedCpus();
const onSharedCpus: Record<string, string> =
  cpus === undefined
    ? {}
    : {
        COMPOSE_FILE: [
          resolve(repository, 'docker-compose.yml'),
          resolve(repository, 'e2e/compose.cpus.yml'),
        ].join(delimiter),
        STACK_CPUSET: cpus === 1 ? '0' : `0-${cpus - 1}`,
      };

/**
 * The stack the tests own. Its project name is fixed and is not the playground's, so starting it from scratch and
 * deleting its volumes never touches a developer's data.
 */
export const stack = {
  project: 'replay-e2e',
  /** What docker compose and the scripts in scripts/ read the host ports from. */
  environment: {
    ...Object.fromEntries(Object.entries(ports).map(([name, port]) => [name, `${port}`])),
    ...onSharedCpus,
  },
  /** Absent when the stack has every CPU Docker has. */
  cpus,
  tool1: `http://localhost:${ports.TOOL_1_PORT}`,
  tool2: `http://localhost:${ports.TOOL_2_PORT}`,
  bucket: `http://localhost:${ports.MINIO_PORT}`,
  /** Planted files, the collected API responses and the container logs of the last run. */
  files: resolve(repository, 'e2e/.stack'),
};
