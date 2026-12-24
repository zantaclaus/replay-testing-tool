import { expect, test } from '@playwright/test';
import { compose } from '../../src/stack/compose';
import { up } from '../../src/stack/lifecycle';
import { stack } from '../../src/stack/stack';

const containers = async () =>
  (await compose(['ps', '--all', '--quiet'])).trim().split('\n').sort();

test("the stack's tool image carries the stack's own name, so building it never moves the playground's", async () => {
  const images = await compose(['images', '--format', 'json', 'tool-1', 'tool-2']);

  const named = (JSON.parse(images) as { Repository: string; Tag: string }[]).map(
    ({ Repository, Tag }) => `${Repository}:${Tag}`,
  );
  expect(named).toEqual([`replay-tool:${stack.project}`, `replay-tool:${stack.project}`]);
});

test('starting the healthy stack again from unchanged sources recreates no container', async () => {
  const before = await containers();

  await up();

  expect(before).toHaveLength(7);
  expect(await containers()).toEqual(before);
});
