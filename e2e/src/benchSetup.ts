import { busyHours } from './data';
import { compose } from './stack/compose';
import { startStack } from './stack/lifecycle';

/** One instance replays alone, so that lanes are the only thing that replays runs side by side. */
export default async function setup(): Promise<void> {
  await startStack(busyHours);
  await compose(['stop', 'tool-2']);
}
