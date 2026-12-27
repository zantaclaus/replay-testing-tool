import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { startTransition, useState } from 'react';
import { SearchField } from './SearchField';

const field = () => screen.getByRole<HTMLInputElement>('searchbox', { name: 'Search' });

/** Keeps the search as the router keeps the URL: in a transition, so a moment after the key. */
function Page() {
  const [search, setSearch] = useState('abcd');
  return (
    <>
      <SearchField
        id="search"
        label="Search"
        value={search}
        onSearch={(text) => {
          startTransition(() => {
            setSearch(text);
          });
        }}
      />
      <button
        type="button"
        onClick={() => {
          setSearch('from a link');
        }}
      >
        Follow a link
      </button>
      <output aria-label="Search in force">{search}</output>
    </>
  );
}

it('keeps the caret where the reader types, also in the middle of the text', async () => {
  const user = userEvent.setup();
  render(<Page />);

  await user.type(field(), 'XY', { initialSelectionStart: 2, initialSelectionEnd: 2 });

  expect(field()).toHaveValue('abXYcd');
  expect(field().selectionStart).toBe(4);
  expect(screen.getByRole('status', { name: 'Search in force' })).toHaveTextContent('abXYcd');
});

it('shows a search that was changed elsewhere, also after the reader has typed', async () => {
  const user = userEvent.setup();
  render(<Page />);

  await user.type(field(), 'e');
  await user.click(screen.getByRole('button', { name: 'Follow a link' }));

  expect(field()).toHaveValue('from a link');
});
