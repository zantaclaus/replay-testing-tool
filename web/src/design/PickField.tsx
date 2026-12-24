import { useEffect, useRef, useState, type KeyboardEvent, type ReactNode, type Ref } from 'react';
import { classNames } from './classNames';
import { Field } from './Field';
import { CheckIcon, ChevronDownIcon, SearchIcon } from './icons';
import { Label } from './Label';
import { Pop } from './motion';
import styles from './PickField.module.css';
import text from './text.module.css';

export type PickOption = {
  value: string;
  label: string;
  /** One word beside the option, such as `Kept`. */
  tag?: string;
};

type Props = {
  id: string;
  label: string;
  /** Names the search inside the list and stands in it while it is empty: `Search handlers`. */
  searchLabel: string;
  options: PickOption[];
  /** The value of the option picked; one that no option has shows the placeholder. */
  value: string;
  placeholder?: string;
  onChange: (value: string) => void;
  disabled?: boolean;
  hint?: ReactNode;
  className?: string;
};

/**
 * A field that opens a list to pick one option from, with a search for a long list.
 * Arrow keys move the highlight, Enter picks it, Escape closes.
 */
export function PickField({
  id,
  label,
  searchLabel,
  options,
  value,
  placeholder,
  onChange,
  disabled,
  hint,
  className,
}: Props) {
  const [open, setOpen] = useState(false);
  const button = useRef<HTMLButtonElement>(null);
  const list = useRef<HTMLDivElement>(null);
  const picked = options.find((option) => option.value === value);

  useEffect(() => {
    if (!open) return;
    const closeWhenOutside = (event: MouseEvent) => {
      const target = event.target as Node;
      if (!list.current?.contains(target) && !button.current?.contains(target)) setOpen(false);
    };
    document.addEventListener('mousedown', closeWhenOutside);
    return () => {
      document.removeEventListener('mousedown', closeWhenOutside);
    };
  }, [open]);

  const close = () => {
    setOpen(false);
    button.current?.focus();
  };

  return (
    <Field label={label} htmlFor={id} hint={hint} className={className}>
      <button
        ref={button}
        id={id}
        type="button"
        className={styles.button}
        aria-haspopup="listbox"
        aria-expanded={open}
        aria-labelledby={`${id}-label ${id}-value`}
        aria-describedby={hint ? `${id}-hint` : undefined}
        disabled={disabled}
        onClick={() => {
          setOpen(!open);
        }}
      >
        <span id={`${id}-value`} className={classNames(text.ellipsis, styles.value)}>
          {picked?.label ?? placeholder}
        </span>
        {picked?.tag && <Label tone="accent">{picked.tag}</Label>}
        <ChevronDownIcon size={18} />
      </button>
      {open && (
        <Options
          ref={list}
          id={id}
          label={label}
          searchLabel={searchLabel}
          options={options}
          value={value}
          onPick={(next) => {
            onChange(next);
            close();
          }}
          onClose={close}
        />
      )}
    </Field>
  );
}

type OptionsProps = Pick<Props, 'id' | 'label' | 'searchLabel' | 'options' | 'value'> & {
  ref: Ref<HTMLDivElement>;
  onPick: (value: string) => void;
  onClose: () => void;
};

/** The open list. It is made anew each time the field opens, so the search starts empty. */
function Options({ ref, id, label, searchLabel, options, value, onPick, onClose }: OptionsProps) {
  const [query, setQuery] = useState('');
  const [highlighted, setHighlighted] = useState(() =>
    Math.max(
      0,
      options.findIndex((option) => option.value === value),
    ),
  );
  const sought = query.trim().toLowerCase();
  const shown = options.filter((option) => option.label.toLowerCase().includes(sought));
  const optionId = (index: number) => `${id}-option-${index}`;

  useEffect(() => {
    document.getElementById(`${id}-option-${highlighted}`)?.scrollIntoView({ block: 'nearest' });
  }, [id, highlighted]);

  const onKeyDown = (event: KeyboardEvent) => {
    if (event.key === 'Escape' || event.key === 'Tab') {
      onClose();
    } else if (event.key === 'Enter') {
      // Never the Enter of the form around the field.
      event.preventDefault();
      const option = shown[highlighted];
      if (option) onPick(option.value);
    } else if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
      event.preventDefault();
      if (shown.length === 0) return;
      const step = event.key === 'ArrowDown' ? 1 : -1;
      setHighlighted((highlighted + step + shown.length) % shown.length);
    }
  };

  return (
    <Pop
      ref={ref}
      className={styles.list}
      // The keys are read by the search, so a press on the list must not take the focus from it.
      onMouseDown={(event) => {
        if (!(event.target instanceof HTMLInputElement)) event.preventDefault();
      }}
    >
      <label className={styles.search}>
        <SearchIcon />
        <input
          role="combobox"
          aria-label={searchLabel}
          aria-expanded="true"
          aria-controls={`${id}-options`}
          aria-autocomplete="list"
          aria-activedescendant={shown.length > 0 ? optionId(highlighted) : undefined}
          placeholder={searchLabel}
          autoComplete="off"
          autoFocus
          className={styles.searchInput}
          value={query}
          onChange={(event) => {
            setQuery(event.target.value);
            setHighlighted(0);
          }}
          onKeyDown={onKeyDown}
        />
      </label>
      <ul id={`${id}-options`} role="listbox" aria-label={label} className={styles.options}>
        {shown.map((option, index) => {
          const isPicked = option.value === value;
          return (
            <li
              key={option.value}
              id={optionId(index)}
              role="option"
              aria-selected={isPicked}
              title={option.label}
              className={classNames(
                styles.option,
                isPicked && styles.picked,
                index === highlighted && styles.highlighted,
              )}
              onMouseEnter={() => {
                setHighlighted(index);
              }}
              onClick={() => {
                onPick(option.value);
              }}
            >
              <span className={text.ellipsis}>{option.label}</span>
              {option.tag && (
                <Label tone="accent" size="small">
                  {option.tag}
                </Label>
              )}
              {isPicked && <CheckIcon />}
            </li>
          );
        })}
      </ul>
      {shown.length === 0 && (
        <p role="status" className={styles.none}>
          Nothing matches the search.
        </p>
      )}
    </Pop>
  );
}
