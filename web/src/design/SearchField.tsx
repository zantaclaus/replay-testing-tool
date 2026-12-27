import { useState, type ComponentProps } from 'react';
import { SearchIcon } from './icons';
import { TextField } from './TextField';

type Props = Omit<ComponentProps<typeof TextField>, 'type' | 'leading' | 'value' | 'onChange'> & {
  /** The search in force, which may follow the typing a moment later. */
  value: string;
  onSearch: (text: string) => void;
};

/**
 * A search that is kept outside, in the URL for one. The router commits a new URL a moment after
 * the key was pressed, and a field that showed the old text meanwhile would lose the caret and the
 * next letter. So the field shows what was typed until `value` has caught up with it.
 */
export function SearchField({ value, onSearch, ...field }: Props) {
  const [typed, setTyped] = useState<string>();
  if (typed === value) setTyped(undefined);
  return (
    <TextField
      {...field}
      type="search"
      leading={<SearchIcon size={18} />}
      value={typed ?? value}
      onChange={(event) => {
        setTyped(event.target.value);
        onSearch(event.target.value);
      }}
    />
  );
}
