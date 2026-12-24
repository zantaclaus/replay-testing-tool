import type { ServiceReadiness } from '../api/service';
import { serviceState } from './serviceState';

const readiness = (states: Partial<ServiceReadiness> = {}): ServiceReadiness => ({
  database: 'ok',
  registry: 'ok',
  bucket: 'ok',
  queue: { workers: 4, busy: 0, waiting: 0 },
  memory: { heapUsedBytes: 187_432_960, heapMaxBytes: 536_870_912, nonHeapUsedBytes: 96_468_992 },
  ...states,
});

it('the service is OK when every dependency is', () => {
  expect(serviceState({ data: readiness(), isError: false })).toEqual({
    label: 'Service OK',
    tone: 'green',
  });
});

it('one slow dependency makes the service slow', () => {
  expect(serviceState({ data: readiness({ registry: 'slow' }), isError: false })).toEqual({
    label: 'Service slow',
    tone: 'warn',
  });
});

it('a dependency that is down outweighs one that is slow', () => {
  const state = serviceState({
    data: readiness({ registry: 'slow', bucket: 'down' }),
    isError: false,
  });

  expect(state).toEqual({ label: 'Service down', tone: 'red' });
});

it('the service is down when readiness cannot be asked', () => {
  expect(serviceState({ isError: true })).toEqual({ label: 'Service down', tone: 'red' });
});

it('nothing is said before the first answer', () => {
  expect(serviceState({ isError: false })).toBeUndefined();
});
