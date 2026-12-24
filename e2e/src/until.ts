import { setTimeout as pause } from 'node:timers/promises';

const pollMillis = 200;

/**
 * Reads until what was read satisfies `reached`, and gives that reading. Past the deadline it fails, naming what was
 * awaited and the last reading.
 */
export async function until<Reading>(
  awaited: string,
  withinMillis: number,
  read: () => Promise<Reading>,
  reached: (reading: Reading) => boolean,
): Promise<Reading> {
  const deadline = Date.now() + withinMillis;
  for (;;) {
    const reading = await read();
    if (reached(reading)) return reading;
    if (Date.now() >= deadline) {
      throw new Error(
        `${awaited} did not happen within ${withinMillis} ms. Last read: ${JSON.stringify(reading).slice(0, 2_000)}`,
      );
    }
    await pause(pollMillis);
  }
}
