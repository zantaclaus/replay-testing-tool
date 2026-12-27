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
  /** Commits and tags read better in the mono face. */
  mono?: boolean;
  /** A quieter line after the label, such as a commit and when it was built. The search does not read it. */
  detail?: ReactNode;
  /** One word beside the option, such as `Kept`. */
  tag?: string;
};

export type TypedValue = {
  /** The words of the offer to pick the text: `Use commit 7d3c0e5a`. */
  offer: (text: string) => string;
  /** Whether the text is a whole value as it stands. Enter then takes it, not the first option whose label holds it. */
  isWhole: (text: string) => boolean;
};

type Props = {
  id: string;
  label: string;
  /** Names the search inside the list and stands in it while it is empty: `Search handlers`. */
  searchLabel: string;
  /** What stands in the empty search when it says more than its name: `Search 9 handlers`. */
  searchPlaceholder?: string;
  options: PickOption[];
  /** Lets what is typed in the search be picked though no option has it. */
  typed?: TypedValue;
  /** What the open list says while it has no option. */
  whenEmpty?: string;
  /** The value of the option picked; one that no option has shows the placeholder. */
  value: string;
  placeholder?: string;
  onChange: (value: string) => void;
  disabled?: boolean;
  /** The line under the field; with `invalid` it turns red and is announced at once. */
  hint?: ReactNode;
  invalid?: boolean;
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
  searchPlaceholder = searchLabel,
  options,
  typed,
  whenEmpty = 'There is nothing to pick from.',
  value,
  placeholder,
  onChange,
  disabled,
  hint,
  invalid,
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
    <Field label={label} htmlFor={id} hint={hint} invalid={invalid} className={className}>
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
        <span className={styles.name}>
          <span id={`${id}-value`} className={classNames(text.ellipsis, picked?.mono && text.mono)}>
            {picked?.label ?? placeholder}
          </span>
          {picked?.detail && (
            <span className={classNames(text.ellipsis, styles.detail)}>{picked.detail}</span>
          )}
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
          searchPlaceholder={searchPlaceholder}
          options={options}
          typed={typed}
          whenEmpty={whenEmpty}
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

type OptionsProps = Pick<Props, 'id' | 'label' | 'searchLabel' | 'options' | 'typed' | 'value'> & {
  ref: Ref<HTMLDivElement>;
  searchPlaceholder: string;
  whenEmpty: string;
  onPick: (value: string) => void;
  onClose: () => void;
};

/** The open list. It is made anew each time the field opens, so the search starts empty. */
function Options({
  ref,
  id,
  label,
  searchLabel,
  searchPlaceholder,
  options,
  typed,
  whenEmpty,
  value,
  onPick,
  onClose,
}: OptionsProps) {
  const [query, setQuery] = useState('');
  const [moved, setMoved] = useState<number>();
  const sought = query.trim();
  const matching = options.filter((option) =>
    option.label.toLowerCase().includes(sought.toLowerCase()),
  );
  const offered: PickOption | undefined =
    typed && sought !== '' && !options.some((option) => option.value === sought)
      ? { value: sought, label: typed.offer(sought) }
      : undefined;
  const shown = offered ? [...matching, offered] : matching;
  // Until the reader moves the highlight it stands on the option picked or, once they type, on the value typed:
  // the option that has it, or its offer when it is a whole value. Otherwise on the first option.
  const first = sought === '' ? value : offered && !typed?.isWhole(sought) ? undefined : sought;
  const highlighted =
    moved ??
    Math.max(
      0,
      shown.findIndex((option) => option.value === first),
    );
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
      setMoved((highlighted + step + shown.length) % shown.length);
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
          placeholder={searchPlaceholder}
          autoComplete="off"
          autoFocus
          className={styles.searchInput}
          value={query}
          onChange={(event) => {
            setQuery(event.target.value);
            setMoved(undefined);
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
                setMoved(index);
              }}
              onClick={() => {
                onPick(option.value);
              }}
            >
              <span className={styles.name}>
                <span className={classNames(text.ellipsis, option.mono && text.mono)}>
                  {option.label}
                </span>
                {option.detail && (
                  <span className={classNames(text.ellipsis, styles.detail)}>{option.detail}</span>
                )}
              </span>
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
          {sought === '' ? whenEmpty : 'Nothing matches the search.'}
        </p>
      )}
    </Pop>
  );
}
