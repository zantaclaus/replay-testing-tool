import { busyHours, workingDay } from './data';
import { startStack } from './stack/lifecycle';

export default async function setup(): Promise<void> {
  await startStack(workingDay, busyHours);
}
