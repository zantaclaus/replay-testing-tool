import type { DependencyState, ServiceReadiness } from '../api/service';
import type { Tone } from '../design/tone';

export const DEPENDENCIES = [
  { key: 'database', name: 'Database', holds: 'Replays, hours and reports' },
  { key: 'registry', name: 'Registry', holds: 'The replay images' },
  { key: 'bucket', name: 'Bucket', holds: 'The recorded runs' },
] as const satisfies { key: keyof ServiceReadiness; name: string; holds: string }[];

export const toneOfDependency: Record<DependencyState, Tone> = {
  ok: 'green',
  slow: 'warn',
  down: 'red',
};

export type ServiceState = { label: string; tone: Tone };

type ReadinessAnswer = { data?: ServiceReadiness; isError: boolean };

/** The whole service in two words: as bad as its worst dependency, and down when it does not answer. */
export function serviceState({ data, isError }: ReadinessAnswer): ServiceState | undefined {
  if (isError) return { label: 'Service down', tone: 'red' };
  if (!data) return undefined;
  const states = DEPENDENCIES.map(({ key }) => data[key]);
  if (states.includes('down')) return { label: 'Service down', tone: 'red' };
  if (states.includes('slow')) return { label: 'Service slow', tone: 'warn' };
  return { label: 'Service OK', tone: 'green' };
}
