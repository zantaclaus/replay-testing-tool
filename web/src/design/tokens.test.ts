import css from './tokens.css?raw';

/** The colours a block of tokens.css sets, by token. */
function coloursOf(selector: string): Map<string, string> {
  const block = css.split(`${selector} {`)[1]?.split('\n}')[0] ?? '';
  return new Map(
    [...block.matchAll(/(--[\w-]+): (#[0-9a-f]{6});/g)].map(([, token = '', hex = '']) => [
      token,
      hex,
    ]),
  );
}

const light = coloursOf(':root');
const themes = {
  light,
  dark: new Map([...light, ...coloursOf(":root[data-theme='dark']")]),
};

/** The relative luminance of WCAG 2. */
function luminance(hex: string): number {
  const [red = 0, green = 0, blue = 0] = [1, 3, 5]
    .map((at) => parseInt(hex.slice(at, at + 2), 16) / 255)
    .map((part) => (part <= 0.04045 ? part / 12.92 : ((part + 0.055) / 1.055) ** 2.4));
  return 0.2126 * red + 0.7152 * green + 0.0722 * blue;
}

function contrast(one: string, other: string): number {
  const [darker = 0, lighter = 0] = [luminance(one), luminance(other)].sort((a, b) => a - b);
  return (lighter + 0.05) / (darker + 0.05);
}

const TEXT_ON_BACKGROUND = [
  ['--color-text', '--color-surface'],
  ['--color-text-muted', '--color-surface'],
  ['--color-text-muted', '--color-page'],
  ['--color-text-faint', '--color-surface'],
  ['--color-on-inverse', '--color-inverse'],
  ['--color-on-fill', '--accent-fill'],
  ['--color-on-fill', '--hour-finished'],
  ['--color-on-fill', '--tone-red-mark'],
  ['--color-on-fill', '--tone-info-mark'],
] as const;

describe.each(Object.entries(themes))('in the %s theme', (_, colours) => {
  it.each(TEXT_ON_BACKGROUND)('%s can be read on %s', (text, background) => {
    const ratio = contrast(colours.get(text) ?? '', colours.get(background) ?? '');

    expect(ratio).toBeGreaterThanOrEqual(4.5);
  });
});
