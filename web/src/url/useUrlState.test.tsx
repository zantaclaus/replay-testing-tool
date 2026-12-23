import { act, renderHook } from '@testing-library/react';
import type { ReactNode } from 'react';
import { MemoryRouter, useLocation } from 'react-router';
import { readUrlState, useUrlState, withUrlState } from './useUrlState';

const defaults = { status: 'all', q: '' } as const;

it('a parameter that is not in the URL has its default', () => {
  const state = readUrlState(new URLSearchParams('q=7d3c'), defaults);

  expect(state).toEqual({ status: 'all', q: '7d3c' });
});

it('a changed value is written to the URL', () => {
  const next = withUrlState(new URLSearchParams(), defaults, { status: 'failed' });

  expect(next.toString()).toBe('status=failed');
});

it('a value changed back to its default leaves the URL', () => {
  const next = withUrlState(new URLSearchParams('status=failed&q=7d3c'), defaults, {
    status: 'all',
  });

  expect(next.toString()).toBe('q=7d3c');
});

it('parameters the state does not own are kept', () => {
  const next = withUrlState(new URLSearchParams('group=3'), defaults, { q: 'allocate' });

  expect(next.toString()).toBe('group=3&q=allocate');
});

function renderUrlState(url: string) {
  const wrapper = ({ children }: { children: ReactNode }) => (
    <MemoryRouter initialEntries={[url]}>{children}</MemoryRouter>
  );
  return renderHook(() => ({ urlState: useUrlState(defaults), location: useLocation() }), {
    wrapper,
  });
}

it('the hook reads its state from the URL of the page', () => {
  const { result } = renderUrlState('/replays?status=done');

  expect(result.current.urlState[0]).toEqual({ status: 'done', q: '' });
});

it('a change through the hook lands in the URL and in the state', () => {
  const { result } = renderUrlState('/replays?status=done');

  act(() => {
    result.current.urlState[1]({ q: 'allocate' });
  });

  expect(result.current.location.search).toBe('?status=done&q=allocate');
  expect(result.current.urlState[0]).toEqual({ status: 'done', q: 'allocate' });
});
