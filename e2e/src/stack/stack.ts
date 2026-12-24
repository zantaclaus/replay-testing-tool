import { resolve } from 'node:path';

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
 * The stack the tests own. Its project name is fixed and is not the playground's, so starting it from scratch and
 * deleting its volumes never touches a developer's data.
 */
export const stack = {
  project: 'replay-e2e',
  /** What docker compose and the scripts in scripts/ read the host ports from. */
  environment: Object.fromEntries(Object.entries(ports).map(([name, port]) => [name, `${port}`])),
  tool1: `http://localhost:${ports.TOOL_1_PORT}`,
  tool2: `http://localhost:${ports.TOOL_2_PORT}`,
  bucket: `http://localhost:${ports.MINIO_PORT}`,
  /** Planted files, the collected API responses and the container logs of the last run. */
  files: resolve(repository, 'e2e/.stack'),
};
