import type { HourRange, MockData } from './stack/mockData';

/**
 * The suite's recorded runs, all from the loader's seed 42. The first six hours of a day hold clean
 * `allocate-order` runs only; hour 13 is a working hour with every kind of run the loader plants.
 */
export const workingDay: MockData = {
  from: '2026120100',
  to: '2026120113',
  peak: 10_000,
  warehouse: true,
  plantedFile: 'planted.json',
};

export const cleanHours: HourRange = { from: '2026120100', to: '2026120102' };
export const anomalousHour = '2026120113';
/** The hour after the last one loaded: the bucket holds no export of it. */
export const hourWithoutExport = '2026120114';

/** The hours of the bench: twelve of 30,000 to 50,000 runs, enough for their replay time to say something. */
export const busyHours: MockData = {
  from: '2026120809',
  to: '2026120820',
  peak: 50_000,
  warehouse: false,
  plantedFile: 'planted-busy-hours.json',
};

/** The busiest of the busy hours: 49,658 runs. */
export const busiestHour = '2026120813';

/**
 * Three days at up to 50,000 runs an hour, about 1.7 million runs: the volume replay of the requirement, and for the
 * end-to-end tests a replay that is still running when they stop it or kill an instance.
 */
export const threeDays: MockData = {
  from: '2026120500',
  to: '2026120723',
  peak: 50_000,
  warehouse: false,
  // Spaces in the name: the loader's script has to pass on a path that holds them.
  plantedFile: 'planted three days.json',
};
