import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { useState } from 'react';
import { PickField, type PickOption } from './PickField';

const HANDLERS: PickOption[] = [
  { value: 'allocate-order', label: 'allocate-order' },
  { value: 'price-order', label: 'price-order', tag: 'Kept' },
  { value: 'release-order', label: 'release-order' },
];

function Handler({ picked = '' }: { picked?: string }) {
  const [value, setValue] = useState(picked);
  return (
    <form
      onSubmit={() => {
        throw new Error('the form was sent');
      }}
    >
      <PickField
        id="handler"
        label="Handler"
        searchLabel="Search handlers"
        placeholder="Pick a handler"
        options={HANDLERS}
        value={value}
        onChange={setValue}
      />
      <button type="button">Elsewhere</button>
    </form>
  );
}

const field = () => screen.getByRole('button', { name: /^Handler/ });
const search = () => screen.getByRole('combobox', { name: 'Search handlers' });
const options = () =>
  within(screen.getByRole('listbox', { name: 'Handler' })).getAllByRole('option');
const highlighted = () =>
  document.getElementById(search().getAttribute('aria-activedescendant') ?? '');

function open(picked?: string) {
  render(<Handler picked={picked} />);
  return userEvent.setup();
}

it('is closed until it is pressed, and names what is picked', () => {
  open('price-order');

  expect(field()).toHaveAccessibleName('Handler price-order');
  expect(within(field()).getByText('Kept')).toBeVisible();
  expect(screen.queryByRole('listbox')).not.toBeInTheDocument();
});

it('opens on the search with every option, the picked one marked and highlighted', async () => {
  const user = open('price-order');

  await user.click(field());

  expect(search()).toHaveFocus();
  expect(options().map((option) => option.getAttribute('aria-selected'))).toEqual([
    'false',
    'true',
    'false',
  ]);
  expect(highlighted()).toHaveTextContent('price-order');
});

it('picks the option that is clicked, closes, and gives the focus back to the field', async () => {
  const user = open();

  await user.click(field());
  await user.click(screen.getByRole('option', { name: 'release-order' }));

  expect(field()).toHaveAccessibleName('Handler release-order');
  expect(screen.queryByRole('listbox')).not.toBeInTheDocument();
  expect(field()).toHaveFocus();
});

it('moves the highlight with the arrow keys, around the ends, and picks it on Enter', async () => {
  const user = open();

  await user.click(field());
  await user.keyboard('{ArrowUp}');
  expect(highlighted()).toHaveTextContent('release-order');
  await user.keyboard('{ArrowDown}{ArrowDown}{Enter}');

  expect(field()).toHaveAccessibleName('Handler price-order');
});

it('narrows the options as the search is typed, whatever the case', async () => {
  const user = open();

  await user.click(field());
  await user.type(search(), 'RELEASE');
  expect(options().map((option) => option.textContent)).toEqual(['release-order']);
  await user.keyboard('{Enter}');

  expect(field()).toHaveAccessibleName('Handler release-order');
});

it('says so when the search matches nothing, and Enter then picks nothing', async () => {
  const user = open('price-order');

  await user.click(field());
  await user.type(search(), 'refund{Enter}');

  expect(screen.getByText('Nothing matches the search.')).toBeVisible();
  expect(screen.queryByRole('option')).not.toBeInTheDocument();
  await user.keyboard('{Escape}');
  expect(field()).toHaveAccessibleName('Handler price-order');
});

it('closes on Escape without a change and gives the focus back to the field', async () => {
  const user = open('price-order');

  await user.click(field());
  await user.keyboard('{ArrowDown}{Escape}');

  expect(screen.queryByRole('listbox')).not.toBeInTheDocument();
  expect(field()).toHaveAccessibleName('Handler price-order');
  expect(field()).toHaveFocus();
});

it('keeps the focus on the search when the list is pressed where it has no option, so Escape still closes', async () => {
  const user = open();

  await user.click(field());
  await user.type(search(), 'refund');
  await user.click(screen.getByText('Nothing matches the search.'));
  expect(search()).toHaveFocus();
  await user.keyboard('{Escape}');

  expect(screen.queryByRole('listbox')).not.toBeInTheDocument();
  expect(field()).toHaveFocus();
});

it('closes when something else on the page is pressed', async () => {
  const user = open();

  await user.click(field());
  await user.click(screen.getByRole('button', { name: 'Elsewhere' }));

  expect(screen.queryByRole('listbox')).not.toBeInTheDocument();
});

it('starts the search empty each time it opens', async () => {
  const user = open();

  await user.click(field());
  await user.type(search(), 'release{Escape}');
  await user.click(field());

  expect(search()).toHaveValue('');
  expect(options()).toHaveLength(3);
});

it('says there is nothing to pick from when it has no option', async () => {
  render(
    <PickField
      id="handler"
      label="Handler"
      searchLabel="Search handlers"
      options={[]}
      value=""
      onChange={() => undefined}
    />,
  );

  await userEvent.setup().click(field());

  expect(screen.getByRole('status')).toHaveTextContent('There is nothing to pick from.');
});

const IMAGES: PickOption[] = [
  { value: 'PR-128', label: 'PR-128', mono: true, detail: 'built 11 Dec 2026' },
  { value: 'PR-121', label: 'PR-121', mono: true, detail: 'built 9 Dec 2026' },
  { value: 'PR-1', label: 'PR-1', mono: true, detail: 'built 2 Nov 2026' },
];
const isTagOrCommit = (text: string) => /^(PR-\d+|[0-9a-f]{8})$/.test(text);

type ImagePickerProps = {
  picked?: string;
  problem?: string;
  onPick?: (value: string) => void;
};

function ImagePicker({ picked = '', problem, onPick }: ImagePickerProps) {
  const [value, setValue] = useState(picked);
  return (
    <PickField
      id="image"
      label="Image"
      searchLabel="Search images"
      searchPlaceholder="Search 3 images or type a commit"
      placeholder="Pick an image"
      options={IMAGES}
      typed={{ offer: (text) => `Use commit ${text}`, isWhole: isTagOrCommit }}
      value={value}
      invalid={problem !== undefined}
      hint={problem}
      onChange={(next) => {
        setValue(next);
        onPick?.(next);
      }}
    />
  );
}

const imageField = () => screen.getByRole('button', { name: /^Image/ });
const imageSearch = () => screen.getByRole('combobox', { name: 'Search images' });

it('shows the detail of an option in the list and in the field, outside the name of what is picked', async () => {
  render(<ImagePicker picked="PR-128" />);

  expect(imageField()).toHaveAccessibleName('Image PR-128');
  expect(imageField()).toHaveTextContent('PR-128built 11 Dec 2026');
  await userEvent.setup().click(imageField());

  expect(screen.getByRole('option', { name: /PR-121/ })).toHaveTextContent(
    'PR-121built 9 Dec 2026',
  );
});

it('names the search by its label and fills it, while empty, with its own placeholder', async () => {
  render(<ImagePicker />);

  await userEvent.setup().click(imageField());

  expect(imageSearch()).toHaveAttribute('placeholder', 'Search 3 images or type a commit');
});

it('offers what is typed after the options that match, and hands it over when picked', async () => {
  const user = userEvent.setup();
  const picked = vi.fn();
  render(<ImagePicker onPick={picked} />);

  await user.click(imageField());
  await user.type(imageSearch(), ' 12 ');
  expect(screen.getAllByRole('option').map((option) => option.textContent)).toEqual([
    'PR-128built 11 Dec 2026',
    'PR-121built 9 Dec 2026',
    'Use commit 12',
  ]);
  await user.click(screen.getByRole('option', { name: 'Use commit 12' }));

  expect(picked).toHaveBeenCalledExactlyOnceWith('12');
});

it('picks on Enter the first option that holds what is typed, when that is no whole value', async () => {
  const user = userEvent.setup();
  const picked = vi.fn();
  render(<ImagePicker onPick={picked} />);

  await user.click(imageField());
  await user.type(imageSearch(), '12{Enter}');

  expect(picked).toHaveBeenCalledExactlyOnceWith('PR-128');
});

it('picks on Enter the option named exactly as typed, though an earlier one holds it too', async () => {
  const user = userEvent.setup();
  const picked = vi.fn();
  render(<ImagePicker onPick={picked} />);

  await user.click(imageField());
  await user.type(imageSearch(), 'PR-1{Enter}');

  expect(picked).toHaveBeenCalledExactlyOnceWith('PR-1');
});

it('picks on Enter a whole value that is typed, not an option that holds it', async () => {
  const user = userEvent.setup();
  const picked = vi.fn();
  render(<ImagePicker onPick={picked} />);

  await user.click(imageField());
  await user.type(imageSearch(), 'PR-12{Enter}');

  expect(picked).toHaveBeenCalledExactlyOnceWith('PR-12');
});

it('picks on Enter the option the highlight was moved to, whatever was typed', async () => {
  const user = userEvent.setup();
  const picked = vi.fn();
  render(<ImagePicker onPick={picked} />);

  await user.click(imageField());
  await user.type(imageSearch(), 'PR-12{ArrowDown}{Enter}');

  expect(picked).toHaveBeenCalledExactlyOnceWith('PR-128');
});

it('picks what is typed on Enter when no option matches it', async () => {
  const user = userEvent.setup();
  const picked = vi.fn();
  render(<ImagePicker onPick={picked} />);

  await user.click(imageField());
  await user.type(imageSearch(), '7d3c0e5a{Enter}');

  expect(picked).toHaveBeenCalledExactlyOnceWith('7d3c0e5a');
  expect(screen.queryByRole('listbox')).not.toBeInTheDocument();
  expect(imageField()).toHaveFocus();
});

it('does not offer what is typed when an option already has that value', async () => {
  const user = userEvent.setup();
  render(<ImagePicker />);

  await user.click(imageField());
  await user.type(imageSearch(), 'PR-128');

  expect(screen.getAllByRole('option').map((option) => option.textContent)).toEqual([
    'PR-128built 11 Dec 2026',
  ]);
});

it('describes the field by its hint when what is picked is wrong, and announces it', () => {
  render(<ImagePicker picked="PR-128" problem="Not an image." />);

  expect(imageField()).toHaveAccessibleDescription('Not an image.');
  expect(screen.getByRole('alert')).toHaveTextContent('Not an image.');
});

it('says what it was told to say while it has no option', async () => {
  render(
    <PickField
      id="image"
      label="Image"
      searchLabel="Search images"
      options={[]}
      whenEmpty="Listing the images…"
      value=""
      onChange={() => undefined}
    />,
  );

  await userEvent.setup().click(imageField());

  expect(screen.getByRole('status')).toHaveTextContent('Listing the images…');
});
