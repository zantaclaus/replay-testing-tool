const files = import.meta.glob<unknown>('../../../contract/*.json', {
  eager: true,
  import: 'default',
});

/** Every sample of contract/, by its file name without `.json`. */
export const contractSamples: ReadonlyMap<string, unknown> = new Map(
  Object.entries(files).map(([path, body]) => [path.replace(/^.*\/|\.json$/g, ''), body]),
);

export function sample(name: string): unknown {
  if (!contractSamples.has(name)) throw new Error(`no contract sample named ${name}`);
  return structuredClone(contractSamples.get(name));
}
