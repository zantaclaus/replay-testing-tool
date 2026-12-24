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
