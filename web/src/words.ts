/** `no hour finished` becomes `No hour finished`: the API's fixed words, ready to start a line. */
export const sentenceCase = (words: string) => words.charAt(0).toUpperCase() + words.slice(1);

/** `41,627`: every count the pages show, whatever the language of the browser. */
export const formatCount = (count: number) => count.toLocaleString('en-US');

/** `1 hour`, `24 hours`, `1,352 runs`. */
export const counted = (count: number, noun: string) =>
  `${formatCount(count)} ${noun}${count === 1 ? '' : 's'}`;

/** `1st`, `2nd`, `3rd`, `11th`. */
export function ordinal(position: number): string {
  const lastTwo = position % 100;
  const suffix =
    lastTwo >= 11 && lastTwo <= 13 ? 'th' : (['th', 'st', 'nd', 'rd'][position % 10] ?? 'th');
  return `${position}${suffix}`;
}

/** The first eight characters of a commit or an id, which is how the pages name them. */
export const short = (commitOrId: string) => commitOrId.slice(0, 8);

/**
 * A share from 0 to 1 as a percentage: `98.91%`, `0.12%`, `0.0035%`. It is cut, not rounded up,
 * so only a share of exactly 1 reads `100%`.
 */
export function shareLabel(share: number): string {
  if (share <= 0) return '0%';
  if (share >= 1) return '100%';
  const percent = share * 100;
  // The small sum added before the cut undoes the error of the multiplication: 0.29 is 28.999...
  return percent >= 0.1
    ? `${(Math.floor(percent * 100 + 1e-9) / 100).toFixed(2)}%`
    : `${Number(percent.toPrecision(2))}%`;
}
